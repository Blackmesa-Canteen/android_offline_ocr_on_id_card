package io.github.blackmesacanteen.idcardocr.ppocr

/**
 * How long the stages of one [PpOcrEngine.recognize] call took, in milliseconds. Numbers only,
 * so they are safe to log. Immutable.
 *
 * 一次 [PpOcrEngine.recognize] 调用各阶段的耗时，单位毫秒。只有数字，可以安全地写入日志。不可变。
 *
 * @property detMillis detection pre-processing and inference. / 检测预处理与推理。
 * @property postprocessMillis DB post-processing, box sorting and line crops. / DB 后处理、框排序与
 *   行裁剪。
 * @property recMillis recognition pre-processing, inference and CTC decoding of all lines. / 所有行的
 *   识别预处理、推理与 CTC 解码。
 */
public data class OcrStageTimings(
    val detMillis: Long,
    val postprocessMillis: Long,
    val recMillis: Long,
)
