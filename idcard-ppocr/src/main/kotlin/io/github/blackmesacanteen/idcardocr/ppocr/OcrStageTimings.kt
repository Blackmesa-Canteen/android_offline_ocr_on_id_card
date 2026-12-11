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
public class OcrStageTimings(
    public val detMillis: Long,
    public val postprocessMillis: Long,
    public val recMillis: Long,
    public val detectedLines: Int = 0,
    public val recognizedLines: Int = 0,
    public val recBatches: Int = 0,
    public val recInputWidth: Int = 0,
) {
    /**
     * Equal when all properties are equal.
     *
     * 所有属性都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is OcrStageTimings && detMillis == other.detMillis &&
            postprocessMillis == other.postprocessMillis && recMillis == other.recMillis &&
            detectedLines == other.detectedLines && recognizedLines == other.recognizedLines &&
            recBatches == other.recBatches && recInputWidth == other.recInputWidth

    /**
     * Hash of all properties.
     *
     * 所有属性的哈希值。
     */
    override fun hashCode(): Int {
        var result = detMillis.hashCode()
        result = 31 * result + postprocessMillis.hashCode()
        result = 31 * result + recMillis.hashCode()
        result = 31 * result + detectedLines
        result = 31 * result + recognizedLines
        result = 31 * result + recBatches
        result = 31 * result + recInputWidth
        return result
    }

    /**
     * All numbers, for example in a debug log.
     *
     * 所有数字，例如用于调试日志。
     */
    override fun toString(): String =
        "OcrStageTimings(detMillis=$detMillis, postprocessMillis=$postprocessMillis, recMillis=$recMillis, " +
            "detectedLines=$detectedLines, recognizedLines=$recognizedLines, recBatches=$recBatches, " +
            "recInputWidth=$recInputWidth)"
}
