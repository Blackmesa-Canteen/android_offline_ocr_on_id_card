package io.github.blackmesacanteen.idcardocr.ocr

import android.content.Context
import io.github.blackmesacanteen.idcardocr.ppocr.PpOcrEngine
import io.github.blackmesacanteen.idcardocr.scanner.OcrEngine

/**
 * The single place where the app chooses its OCR engine (the adapter plugged into the scanner's
 * [OcrEngine] port): PP-OCRv5 on ONNX Runtime from :idcard-ppocr. Called on the analysis thread,
 * because loading the models takes a while.
 *
 * 应用选择 OCR 引擎（接入扫描器 [OcrEngine] 端口的适配器）的唯一位置：:idcard-ppocr 中基于 ONNX
 * Runtime 的 PP-OCRv5。在分析线程上调用，因为加载模型需要一些时间。
 */
fun createOcrEngine(context: Context): PpOcrEngine = PpOcrEngine(context)
