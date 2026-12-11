package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine

/**
 * The two sides of a resident identity card.
 *
 * 居民身份证的两面。
 */
public enum class CardSide {
    /**
     * The photo side: name, sex, ethnicity, birth date, address, ID number.
     *
     * 人像面：姓名、性别、民族、出生、住址、公民身份号码。
     */
    FRONT,

    /**
     * The national emblem side: issuing authority and validity period.
     *
     * 国徽面：签发机关、有效期限。
     */
    BACK,
}

/**
 * Tells which side of the card a frame shows by counting the printed labels of each side.
 *
 * A side wins when more of its labels appear than the other side's; with no labels, or a tie,
 * the side is unknown (null). Labels are matched on the text with whitespace removed, so a label
 * split into characters by OCR still counts.
 *
 * 通过统计两面各自印刷的标签数量，判断一帧显示的是卡片哪一面。
 *
 * 某一面的标签出现得比另一面多时判为该面；没有标签或数量相同时，结果未知（null）。标签在去除空白后的
 * 文本上匹配，因此被 OCR 拆成单字的标签仍然计数。
 */
public object CardSideDetector {
    private val FRONT_LABELS = listOf("姓名", "性别", "民族", "出生", "住址", "身份号码")
    private val BACK_LABELS = listOf("中华人民共和国", "居民身份证", "签发机关", "有效期限")

    /**
     * The side shown by [lines], or null if it cannot be told.
     *
     * [lines] 显示的那一面；无法判断时返回 null。
     */
    public fun detect(lines: List<TextLine>): CardSide? {
        val text = lines.joinToString("") { line -> line.text.filterNot { it.isWhitespace() } }
        val front = FRONT_LABELS.count { it in text }
        val back = BACK_LABELS.count { it in text }
        return when {
            front > back -> CardSide.FRONT
            back > front -> CardSide.BACK
            else -> null
        }
    }
}
