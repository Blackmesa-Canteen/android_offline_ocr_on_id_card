package io.github.blackmesacanteen.idcardocr.core.ocr

import io.github.blackmesacanteen.idcardocr.core.geometry.Quad

/**
 * One recognised line of text, as an OCR engine returns it.
 *
 * [toString] leaves out [text] (only its length is shown), so that recognised text cannot end up
 * in a log by accident. Immutable and safe to share between threads.
 *
 * OCR 引擎返回的一行识别文本。
 *
 * [toString] 不输出 [text]（只显示其长度），以免识别出的文本意外进入日志。不可变，可安全地在线程间
 * 共享。
 */
public class TextLine(
    /**
     * The recognised text. Personal data: never log or store it.
     *
     * 识别出的文本。属于个人数据：切勿记录日志或存储。
     */
    public val text: String,
    /**
     * The engine's confidence for the whole line, in 0..1.
     *
     * 引擎对整行的置信度，取值范围 0..1。
     */
    public val confidence: Float,
    /**
     * Where the line is, in the pixel coordinates of the image that was recognised.
     *
     * 该行所在位置，使用被识别图像的像素坐标。
     */
    public val box: Quad,
) {
    /**
     * Equal when [text], [confidence] (compared like [Float.equals]) and [box] are equal.
     *
     * [text]、[confidence]（按 [Float.equals] 的方式比较）和 [box] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is TextLine && text == other.text && confidence.equals(other.confidence) && box == other.box

    /**
     * Hash of [text], [confidence] and [box].
     *
     * [text]、[confidence] 与 [box] 的哈希值。
     */
    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + confidence.hashCode()
        result = 31 * result + box.hashCode()
        return result
    }

    /**
     * Masked: shows the text length, the confidence and the box, never the text.
     *
     * 已脱敏：只显示文本长度、置信度和框，从不显示文本本身。
     */
    override fun toString(): String =
        "TextLine(textLength=${text.length}, confidence=$confidence, box=$box)"
}
