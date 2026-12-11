package io.github.blackmesacanteen.idcardocr.ppocr

/**
 * How long the stages of one [PpOcrEngine.recognize] call took, in milliseconds, and how much
 * work the recogniser did. Numbers only, so they are safe to log. Immutable.
 *
 * 一次 [PpOcrEngine.recognize] 调用各阶段的耗时（毫秒），以及识别器的工作量。只有数字，可以安全地
 * 写入日志。不可变。
 *
 * @property detMillis detection pre-processing and inference. / 检测预处理与推理。
 * @property postprocessMillis DB post-processing, box sorting and line crops. / DB 后处理、框排序与
 *   行裁剪。
 * @property recMillis recognition pre-processing, inference and CTC decoding of all lines. / 所有行的
 *   识别预处理、推理与 CTC 解码。
 * @property detectedLines text boxes passed to the recogniser. / 送入识别器的文本框数。
 * @property recognizedLines lines returned (non-empty text, confidence at least the drop score).
 *   / 返回的行数（文本非空且置信度不低于丢弃阈值）。
 * @property recBatches recognition batches run. / 运行的识别批次数。
 * @property recInputWidth total width the recogniser processed: the sum over the batches of the
 *   padded batch width times the lines in the batch, in pixels at height 48. / 识别器处理的总宽度：
 *   各批次填充后的宽度乘以批内行数之和，单位为高度 48 下的像素。
 */
public data class OcrStageTimings(
    val detMillis: Long,
    val postprocessMillis: Long,
    val recMillis: Long,
    val detectedLines: Int = 0,
    val recognizedLines: Int = 0,
    val recBatches: Int = 0,
    val recInputWidth: Int = 0,
)
