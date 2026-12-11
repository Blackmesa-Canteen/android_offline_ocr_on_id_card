package io.github.blackmesacanteen.idcardocr.ocr

import android.content.Context
import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import io.github.blackmesacanteen.idcardocr.scanner.OcrEngine

/**
 * Placeholder engine that never finds any text. The scan screen runs but never completes.
 *
 * 占位引擎，从不识别出任何文字。扫描界面可以运行，但永远不会完成。
 */
object NoOpOcrEngine : OcrEngine {
    override fun recognize(image: Bitmap): List<TextLine> = emptyList()

    override fun close() = Unit
}

/**
 * The single place where the app chooses its OCR engine (the adapter plugged into the scanner's
 * [OcrEngine] port). Called on the analysis thread, so an implementation may load models here.
 *
 * 应用选择 OCR 引擎（接入扫描器 [OcrEngine] 端口的适配器）的唯一位置。在分析线程上调用，因此实现
 * 可以在这里加载模型。
 */
// The parameter is unused until the real engine loads its models from the app's assets.
// 在真正的引擎从应用 assets 加载模型之前，该参数暂未使用。
fun createOcrEngine(@Suppress("UNUSED_PARAMETER") context: Context): OcrEngine = NoOpOcrEngine
