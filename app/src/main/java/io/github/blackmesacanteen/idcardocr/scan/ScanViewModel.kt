package io.github.blackmesacanteen.idcardocr.scan

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import io.github.blackmesacanteen.idcardocr.BuildConfig
import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.BackPartialResult
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBack
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult
import io.github.blackmesacanteen.idcardocr.core.idcard.VoteResult
import io.github.blackmesacanteen.idcardocr.ocr.createOcrEngine
import io.github.blackmesacanteen.idcardocr.ppocr.OpenCvCardRectifier
import io.github.blackmesacanteen.idcardocr.ppocr.OpenCvQualityGate
import io.github.blackmesacanteen.idcardocr.scanner.FallbackCardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner
import io.github.blackmesacanteen.idcardocr.scanner.ScanMode
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the scan screens show.
 *
 * 扫描界面显示的状态。
 */
sealed interface ScanUiState {
    /**
     * [stableFields] of the [requiredFields] needed for a result have been read consistently;
     * [hint] tells the user what to change when the last frame was rejected; [partial] holds what
     * has been read so far (personal data, memory only; null before the first read frame).
     *
     * 结果所需的 [requiredFields] 个字段中，已有 [stableFields] 个被稳定读出；上一帧被拒绝时，
     * [hint] 告诉用户应做什么调整；[partial] 保存目前已读出的内容（个人数据，只在内存中；第一帧被识别
     * 之前为 null）。
     */
    data class Scanning(
        val stableFields: Int,
        val requiredFields: Int,
        val hint: FrameHint = FrameHint.NONE,
        val partial: PartialResult? = null,
        val side: CardSide = CardSide.FRONT,
        val backPartial: BackPartialResult? = null,
        val frontDone: Boolean = false,
    ) : ScanUiState

    /**
     * The result; personal data kept in memory only. [incomplete] is set when the scan timed out:
     * [card] then holds the stable and the leading values, and [IncompleteScan] says how each was
     * voted and why the scan did not complete.
     *
     * 识别结果；属于个人数据，只保存在内存中。扫描超时时设置 [incomplete]：此时 [card] 包含稳定值和
     * 领先的值，[IncompleteScan] 说明每个值的投票情况以及扫描未完成的原因。
     */
    data class Result(
        val card: IdCardFront?,
        val incomplete: IncompleteScan? = null,
        val back: IdCardBack? = null,
    ) : ScanUiState

    /**
     * The OCR engine (models or native libraries) could not be loaded. Not retried by itself; the
     * user can try again ([ScanViewModel.retryEngine]).
     *
     * 无法加载 OCR 引擎（模型或原生库）。不会自动重试；用户可以再试一次（[ScanViewModel.retryEngine]）。
     */
    data object EngineUnavailable : ScanUiState
}

/**
 * Runs the scan on one background thread: camera frames → crop to the guide (camera and UI
 * geometry, so it stays here) → [IdCardScanner] (rectify, quality gate, OCR, parse, vote). The
 * recognised data lives only in [state] (memory); it is never written to storage, a saved-state
 * bundle or the log, and [scanAgain] drops it.
 *
 * 在一个后台线程上执行扫描：相机帧 → 按取景框裁剪（属于相机和界面几何，因此留在这里）→
 * [IdCardScanner]（矫正、质量检查、OCR、解析、投票）。识别出的数据只存在于 [state]（内存）中；
 * 从不写入存储、saved-state bundle 或日志，[scanAgain] 会将其丢弃。
 */
class ScanViewModel(application: Application) : AndroidViewModel(application) {
    private val analysisThread: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * Set in [onCleared]; from then on frames are only closed, not analysed.
     *
     * 在 [onCleared] 中设置；此后帧只会被关闭，不再分析。
     */
    private val cleared = AtomicBoolean(false)

    /**
     * The executor for [analyzer]. Once the ViewModel is cleared the analysis thread rejects work;
     * such a frame is then run on the caller's thread, where [analyze] only closes it, so CameraX
     * never waits for an ImageProxy that nobody will close.
     *
     * [analyzer] 使用的 executor。ViewModel 被清除后，分析线程会拒绝任务；这样的帧改在调用方线程上
     * 运行，[analyze] 只会关闭它，因此 CameraX 不会一直等待无人关闭的 ImageProxy。
     */
    val analysisExecutor = Executor { command ->
        try {
            analysisThread.execute(command)
        } catch (e: RejectedExecutionException) {
            command.run()
        }
    }

    // Used on the analysis thread only (the scanner is single-threaded by contract).
    // 只在分析线程上使用（按约定，扫描器只能单线程使用）。
    /**
     * Creates the scanner on first use and remembers a failure to load the engine, so it is not
     * retried on every frame (see [retryEngine]).
     *
     * 首次使用时创建扫描器，并记住引擎加载失败，避免每帧都重试（见 [retryEngine]）。
     */
    private val scanners = RememberedFactory { createScanner() }
    private var scanner: IdCardScanner? = null
    private var scannerGeneration = 0

    /**
     * Per-frame stage timings and, while the debug overlay is on, the raw lines; created with the
     * scanner. Analysis thread only.
     *
     * 每帧各阶段的耗时，以及调试浮层打开时的原始文本行；与扫描器一同创建。只在分析线程上使用。
     */
    private var probe: FrameProbe? = null

    /**
     * When the timing line was last logged (debug builds only), in [System.nanoTime].
     *
     * 上次写耗时日志的时间（仅 debug 构建），以 [System.nanoTime] 计。
     */
    private var lastTimingLog = 0L

    /**
     * Skips frames taken while the phone moves; registered by the scan screen while it is started.
     *
     * 跳过手机移动时拍到的帧；扫描界面处于 started 状态时由其注册。
     */
    val motion = MotionMonitor(application)

    private val settings = UiSettings(application)
    private val _debugOverlay = MutableStateFlow(settings.debugOverlay)

    /**
     * Whether the debug overlay is on (the only persisted setting).
     *
     * 调试信息浮层是否打开（唯一持久化的设置）。
     */
    val debugOverlay: StateFlow<Boolean> = _debugOverlay.asStateFlow()

    private val _diagnostics = MutableStateFlow<FrameDiagnostics?>(null)

    /**
     * The last frame's diagnostics while the debug overlay is on, otherwise null. Holds raw OCR
     * lines: shown on screen only, never logged or stored.
     *
     * 调试浮层打开时上一帧的诊断信息，否则为 null。包含原始 OCR 文本行：只显示在屏幕上，从不写入日志
     * 或存储。
     */
    val diagnostics: StateFlow<FrameDiagnostics?> = _diagnostics.asStateFlow()

    private val _motionSnapshot = MutableStateFlow<MotionSnapshot?>(null)

    /**
     * Motion values for the debug overlay (numbers only); null while the overlay is off.
     *
     * 供调试浮层使用的运动数值（只有数字）；浮层关闭时为 null。
     */
    val motionSnapshot: StateFlow<MotionSnapshot?> = _motionSnapshot.asStateFlow()

    /**
     * Incremented by [scanAgain]; frames from an older generation are discarded.
     *
     * 由 [scanAgain] 递增；旧一代的帧会被丢弃。
     */
    private val generation = AtomicInteger(0)
    private val stateLock = Any()

    private val _state = MutableStateFlow<ScanUiState>(initialState())
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    val analyzer = ImageAnalysis.Analyzer { image -> analyze(image) }

    /**
     * Drops the result (and any partial one) and starts over.
     *
     * 丢弃结果（包括部分结果）并重新开始。
     */
    fun scanAgain() {
        synchronized(stateLock) {
            generation.incrementAndGet()
            // An engine failure stays until the user retries; there is no scan data to drop.
            // 引擎失败状态会保持到用户重试；没有需要丢弃的扫描数据。
            if (_state.value !is ScanUiState.EngineUnavailable) _state.value = initialState()
            _diagnostics.value = null
        }
        // Drop the partial vote now, not at the next frame: after ON_STOP no frame may come.
        // 立即丢弃部分投票，而不是等到下一帧：ON_STOP 之后可能不会再有帧。
        try {
            analysisThread.execute {
                scanner?.reset()
                probe?.clear()
            }
        } catch (e: RejectedExecutionException) {
            // Cleared: onCleared already closes the scanner.
            // 已清除：onCleared 会关闭扫描器。
        }
    }

    /**
     * Turns the debug overlay on or off and stores the choice (the app's only stored setting).
     * Turning it off drops the overlay's data at once.
     *
     * 打开或关闭调试信息浮层并保存该选择（应用唯一存储的设置）。关闭时立即丢弃浮层的数据。
     */
    fun setDebugOverlay(on: Boolean) {
        settings.debugOverlay = on
        _debugOverlay.value = on
        if (!on) {
            _diagnostics.value = null
            _motionSnapshot.value = null
            try {
                analysisThread.execute { probe?.clear() }
            } catch (e: RejectedExecutionException) {
                // Cleared: nothing left to drop.
                // 已清除：没有需要丢弃的内容。
            }
        }
    }

    /**
     * Tries to load the OCR engine again after [ScanUiState.EngineUnavailable]: forgets the
     * failure on the analysis thread, then returns to scanning, so the next frame retries.
     *
     * 在 [ScanUiState.EngineUnavailable] 之后重新尝试加载 OCR 引擎：先在分析线程上忘记失败，再回到
     * 扫描状态，由下一帧重试。
     */
    fun retryEngine() {
        try {
            analysisThread.execute { scanners.retry() }
        } catch (e: RejectedExecutionException) {
            return
        }
        synchronized(stateLock) {
            if (_state.value is ScanUiState.EngineUnavailable) _state.value = initialState()
        }
    }

    /**
     * Never throws: a failed frame is skipped. The image is closed on every path.
     *
     * 从不抛出异常：失败的帧会被跳过。所有路径上都会关闭图像。
     */
    private fun analyze(image: ImageProxy) {
        try {
            analyzeFrame(image)
        } catch (e: Exception) {
            // Only the exception type: a message could in theory contain recognised text.
            // 只记录异常类型：异常消息理论上可能包含识别出的文本。
            Log.w(TAG, "Frame skipped: ${e.javaClass.name}")
        }
    }

    private fun analyzeFrame(image: ImageProxy) {
        val frameGeneration = generation.get()
        val card = image.use { proxy ->
            if (cleared.get() || _state.value is ScanUiState.Result) null else cropToGuide(proxy)
        } ?: return

        // The crop is ours: the scanner only reads it (see IdCardScanner), so recycle it here.
        // 裁剪结果归我们所有：扫描器只读取它（见 IdCardScanner），因此在这里 recycle。
        val progress = try {
            val scanner = when (val outcome = scanners.get()) {
                is RememberedFactory.Outcome.Ready -> outcome.value.also { scanner = it }
                is RememberedFactory.Outcome.Failed -> {
                    if (outcome.isNew) {
                        // The type only, as everywhere in this class.
                        // 与本类其他地方一样，只记录类型。
                        Log.w(TAG, "OCR engine unavailable: ${outcome.error.javaClass.name}")
                    }
                    synchronized(stateLock) {
                        if (generation.get() == frameGeneration && _state.value is ScanUiState.Scanning) {
                            _state.value = ScanUiState.EngineUnavailable
                        }
                    }
                    return
                }
            }
            if (scannerGeneration != frameGeneration) {
                scanner.reset()
                scannerGeneration = frameGeneration
            }
            probe?.frameStarted()
            scanner.process(card).also { publishDiagnostics(it) }
        } finally {
            card.recycle()
        }
        synchronized(stateLock) {
            val current = _state.value
            if (generation.get() != frameGeneration || current !is ScanUiState.Scanning) return
            _state.value = when (progress) {
                is ScanProgress.Complete -> ScanUiState.Result(progress.card, back = progress.back)
                is ScanProgress.InProgress -> if (progress.side == CardSide.FRONT) {
                    ScanUiState.Scanning(
                        stableFields = progress.stableFields.count { it in progress.required },
                        requiredFields = progress.required.size,
                        partial = progress.partial,
                        side = CardSide.FRONT,
                        frontDone = false,
                    )
                } else {
                    ScanUiState.Scanning(
                        stableFields = progress.backStableFields.size,
                        requiredFields = BackField.entries.size,
                        side = CardSide.BACK,
                        backPartial = progress.backPartial,
                        frontDone = progress.completed.front != null,
                    )
                }
                // One side is done: ask for the other one and start its progress from zero.
                // 一面已完成：提示翻面，并从零开始另一面的进度。
                is ScanProgress.SideComplete -> ScanUiState.Scanning(
                    stableFields = 0,
                    requiredFields = if (progress.next == CardSide.FRONT) VoteResult.REQUIRED_FIELDS.size else BackField.entries.size,
                    hint = FrameHint.TURN_CARD,
                    side = progress.next,
                    frontDone = progress.completed.front != null,
                )
                // Keep the progress so far; only the hint changes.
                // 保留目前的进度，只更新提示。
                is ScanProgress.Rejected -> current.copy(hint = progress.hint)
                is ScanProgress.TimedOut -> ScanUiState.Result(
                    card = progress.completed.front ?: progress.partial.card.takeIf { progress.side == CardSide.FRONT },
                    incomplete = IncompleteScan.from(progress),
                    back = progress.completed.back ?: progress.backPartial?.card,
                )
            }
        }
    }

    /**
     * Debug builds: logs the stage timings at most once per second (numbers only). While the
     * overlay is on: publishes the frame's diagnostics and the motion values to the screen.
     * Analysis thread.
     *
     * debug 构建：最多每秒记录一次各阶段耗时（只有数字）。浮层打开时：把该帧的诊断信息和运动数值
     * 发布到界面。分析线程。
     */
    private fun publishDiagnostics(progress: ScanProgress) {
        val diagnostics = probe?.frameFinished(progress) ?: return
        if (BuildConfig.DEBUG) {
            val now = System.nanoTime()
            if (now - lastTimingLog >= TIMING_LOG_INTERVAL_NANOS) {
                lastTimingLog = now
                Log.d(TIMING_TAG, diagnostics.timings.logLine())
            }
        }
        if (_debugOverlay.value) {
            _diagnostics.value = diagnostics
            _motionSnapshot.value = motion.snapshot()
        }
    }

    /**
     * The upright part of the frame inside the on-screen guide plus a margin
     * ([CardGuide.CROP_MARGIN]), or null if it is empty.
     *
     * 帧中位于屏幕取景框（加上边距 [CardGuide.CROP_MARGIN]）内并已摆正的部分；若为空则返回 null。
     */
    private fun cropToGuide(image: ImageProxy): Bitmap? {
        val crop = image.cropRect
        val rotation = image.imageInfo.rotationDegrees
        // The guide region plus a margin, so that the card's edges are inside the crop even when
        // the card fills the guide (the rectifier finds the card by its outline).
        // 取景框区域加上边距，使卡片填满取景框时其边缘仍在裁剪范围内（矫正器通过轮廓查找卡片）。
        val region = CardGuide.withMargin(
            CardGuide.regionInBuffer(PixelRect(crop.left, crop.top, crop.right, crop.bottom), rotation),
            PixelRect(0, 0, image.width, image.height),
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
            // createBitmap 可能直接返回源图；只有当它不是结果时才 recycle。
            if (card !== frame) frame.recycle()
        }
        return card
    }

    /**
     * Called by [scanners] on first use on the analysis thread, because the engine loads its
     * models; a failure is remembered there. The
     * frame is still cropped to the on-screen guide first (see [cropToGuide]); the OpenCV
     * rectifier then finds the card's corners inside that crop and the quality gate checks the
     * upright card.
     *
     * 首次使用时在分析线程上创建，因为引擎需要加载模型。帧仍先按屏幕取景框裁剪（见 [cropToGuide]）；
     * 随后 OpenCV 矫正器在裁剪结果中找到卡片四角，质量门检查摆正后的卡片。
     */
    private fun createScanner(): IdCardScanner {
        val engine = createOcrEngine(getApplication())
        try {
            // Rectify when the card's outline is found, otherwise read the guide crop as it is:
            // rectification helps with rotated cards but often fails on light backgrounds (see
            // FallbackCardRectifier).
            // 找到卡片轮廓时进行矫正，否则直接识别取景框裁剪结果：矫正对旋转的卡片有帮助，但在浅色
            // 背景上常常失败（见 FallbackCardRectifier）。
            val rectifier = FallbackCardRectifier(OpenCvCardRectifier())
            val gate = OpenCvQualityGate()
            val frameProbe = FrameProbe(
                ocrTimings = { engine.lastTimings },
                captureLines = { _debugOverlay.value },
            )
            probe = frameProbe
            return IdCardScanner(
                engine = frameProbe.timed(engine),
                rectifier = frameProbe.timed(rectifier),
                qualityGate = frameProbe.timed(gate),
                timeoutMillis = SCAN_TIMEOUT_MILLIS,
                motionGate = motion,
                mode = ScanMode.BOTH,
            )
        } catch (e: Throwable) {
            // The engine holds the loaded models; do not leak it.
            // 引擎持有已加载的模型；不要泄漏它。
            engine.close()
            throw e
        }
    }

    override fun onCleared() {
        cleared.set(true)
        motion.stop()
        analysisThread.execute {
            try {
                scanners.take()?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Closing the scanner failed: ${e.javaClass.name}")
            }
            scanner = null
            probe = null
        }
        analysisThread.shutdown()
    }

    companion object {
        private const val TAG = "ScanViewModel"
        private const val TIMING_TAG = "ScanTimings"
        private const val TIMING_LOG_INTERVAL_NANOS = 1_000_000_000L

        /**
         * How long a scan may take from its first accepted frame before the result screen shows
         * what was read and why the scan did not complete.
         *
         * 一次扫描从第一帧被接受起可用的时长；超时后结果界面显示已读出的内容以及扫描未完成的原因。
         */
        const val SCAN_TIMEOUT_MILLIS: Long = IdCardScanner.DEFAULT_TIMEOUT_MILLIS

        /**
         * The state before any field has been read.
         *
         * 尚未读出任何字段时的状态。
         */
        private fun initialState() = ScanUiState.Scanning(
            stableFields = 0,
            requiredFields = VoteResult.REQUIRED_FIELDS.size,
        )
    }
}
