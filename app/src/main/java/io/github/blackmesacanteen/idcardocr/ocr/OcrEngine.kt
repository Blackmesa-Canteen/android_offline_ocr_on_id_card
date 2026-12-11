package io.github.blackmesacanteen.idcardocr.ocr

import android.content.Context
import android.graphics.Bitmap

/**
 * Text detection and recognition on one camera frame.
 *
 * Implementations work in memory only: they must not write the frame or the recognised text to
 * storage and must not log the recognised text. [recognize] is called on a single background
 * thread, never on the main thread, and [close] is called on that same thread after the last
 * [recognize] call.
 *
 * [TextLine], [Quad] and [Point] live in TextLine.kt, which has no Android dependencies.
 */
interface OcrEngine : AutoCloseable {
    /** Returns the text lines found in [frame], with boxes in [frame]'s pixel coordinates. */
    fun recognize(frame: Bitmap): List<TextLine>
}

/** Placeholder engine that never finds any text. The scan screen runs but never completes. */
object NoOpOcrEngine : OcrEngine {
    override fun recognize(frame: Bitmap): List<TextLine> = emptyList()

    override fun close() = Unit
}

/**
 * The single place where the app chooses its OCR engine. Called on the analysis thread, so an
 * implementation may load models here.
 */
// The parameter is unused until the real engine loads its models from the app's assets.
fun createOcrEngine(@Suppress("UNUSED_PARAMETER") context: Context): OcrEngine = NoOpOcrEngine
