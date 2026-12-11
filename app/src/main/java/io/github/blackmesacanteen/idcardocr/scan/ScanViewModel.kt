package io.github.blackmesacanteen.idcardocr.scan

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import io.github.blackmesacanteen.idcardocr.idcard.FrameVoter
import io.github.blackmesacanteen.idcardocr.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.idcard.IdCardFrontParser
import io.github.blackmesacanteen.idcardocr.idcard.VoteResult
import io.github.blackmesacanteen.idcardocr.ocr.OcrEngine
import io.github.blackmesacanteen.idcardocr.ocr.createOcrEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed interface ScanUiState {
    /** [stableFields] of the [requiredFields] needed for a result have been read consistently. */
    data class Scanning(val stableFields: Int, val requiredFields: Int) : ScanUiState

    data class Result(val card: IdCardFront) : ScanUiState
}

/**
 * Runs the scan: camera frames → crop to the guide → OCR → parse → vote, on one background
 * thread. The recognised data lives only in [state] (memory); it is never written to storage,
 * a saved-state bundle or the log, and [scanAgain] drops it.
 */
class ScanViewModel(application: Application) : AndroidViewModel(application) {
    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()

    /** Set in [onCleared]; from then on frames are only closed, not analysed. */
    private val cleared = AtomicBoolean(false)

    /**
     * The executor for [analyzer]. Once the ViewModel is cleared the analysis thread rejects work;
     * such a frame is then run on the caller's thread, where [analyze] only closes it, so CameraX
     * never waits for an ImageProxy that nobody will close.
     */
    val analysisExecutor = Executor { command ->
        try {
            analysisThread.execute(command)
        } catch (e: RejectedExecutionException) {
            command.run()
        }
    }

    private val parser = IdCardFrontParser()

    // Used on the analysis thread only.
    private val voter = FrameVoter()
    private var engine: OcrEngine? = null
    private var voterGeneration = 0

    /** Incremented by [scanAgain]; frames from an older generation are discarded. */
    private val generation = AtomicInteger(0)
    private val stateLock = Any()

    private val _state = MutableStateFlow<ScanUiState>(scanningFrom(null))
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    val analyzer = ImageAnalysis.Analyzer { image -> analyze(image) }

    /** Drops the result (and any partial one) and starts over. */
    fun scanAgain() {
        synchronized(stateLock) {
            generation.incrementAndGet()
            _state.value = scanningFrom(null)
        }
    }

    /** Never throws: a failed frame is skipped. The image is closed on every path. */
    private fun analyze(image: ImageProxy) {
        try {
            analyzeFrame(image)
        } catch (e: Exception) {
            // Only the exception type: a message could in theory contain recognised text.
            Log.w(TAG, "Frame skipped: ${e.javaClass.name}")
        }
    }

    private fun analyzeFrame(image: ImageProxy) {
        val frameGeneration = generation.get()
        val card = image.use { proxy ->
            if (cleared.get() || _state.value is ScanUiState.Result) null else cropToGuide(proxy)
        } ?: return

        if (voterGeneration != frameGeneration) {
            voter.reset()
            voterGeneration = frameGeneration
        }
        val lines = try {
            ocrEngine().recognize(card)
        } finally {
            card.recycle()
        }
        val vote = voter.add(parser.parse(lines))
        synchronized(stateLock) {
            if (generation.get() != frameGeneration || _state.value is ScanUiState.Result) return
            _state.value = if (vote.isComplete) ScanUiState.Result(vote.card) else scanningFrom(vote)
        }
        if (vote.isComplete) voter.reset()
    }

    /** The upright part of the frame inside the on-screen guide, or null if it is empty. */
    private fun cropToGuide(image: ImageProxy): Bitmap? {
        val crop = image.cropRect
        val rotation = image.imageInfo.rotationDegrees
        val region = CardGuide.regionInBuffer(
            PixelRect(crop.left, crop.top, crop.right, crop.bottom),
            rotation,
        )
        if (region.width <= 0 || region.height <= 0) return null
        val frame = image.toBitmap()
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        var card: Bitmap? = null
        try {
            card = Bitmap.createBitmap(
                frame, region.left, region.top, region.width, region.height, matrix, true,
            )
        } finally {
            // createBitmap may return the source itself; recycle it only if it is not the result.
            if (card !== frame) frame.recycle()
        }
        return card
    }

    private fun ocrEngine(): OcrEngine =
        engine ?: createOcrEngine(getApplication()).also { engine = it }

    override fun onCleared() {
        cleared.set(true)
        analysisThread.execute {
            try {
                engine?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Closing the OCR engine failed: ${e.javaClass.name}")
            }
            engine = null
            voter.reset()
        }
        analysisThread.shutdown()
    }

    private companion object {
        const val TAG = "ScanViewModel"

        fun scanningFrom(vote: VoteResult?) = ScanUiState.Scanning(
            stableFields = vote?.stableFields?.count { it in VoteResult.REQUIRED_FIELDS } ?: 0,
            requiredFields = VoteResult.REQUIRED_FIELDS.size,
        )
    }
}
