package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine

/**
 * The fixed layout of an upright, rectified card (ISO/IEC 7810 ID-1, 85.6 × 54 mm): which part of
 * the card holds which field. Lines whose box centre lies outside every field area of the side
 * (background pattern, photo, national emblem) are dropped before parsing.
 *
 * Use it only on an image that is exactly the card, upright, edge to edge, for example the output
 * of a rectifier that found the card's corners. On an unrectified frame the areas mean nothing.
 *
 * The areas were measured on the boxes PP-OCRv5 detects on both sides of the repository's
 * fictional demo card at 856 × 540 (`tools/eval/layout.py`), with margins for printing and
 * rectification tolerance (see [LayoutArea]). Stateless and thread-safe.
 *
 * 摆正并矫正后的卡片（ISO/IEC 7810 ID-1，85.6 × 54 mm）的固定版面：卡片哪一部分印着哪个字段。
 * 框中心落在该面所有字段区域之外的文本行（底纹、照片、国徽）在解析前被丢弃。
 *
 * 只能用于恰好是整张摆正卡片（边缘对齐图像边缘）的图像，例如找到了卡片四角的矫正器的输出。对未
 * 矫正的画面，这些区域没有意义。
 *
 * 这些区域是在仓库中虚构演示证件两面的 856 × 540 图像上，根据 PP-OCRv5 检测到的框测得的
 * （`tools/eval/layout.py`），并为印刷和矫正误差留有余量（见 [LayoutArea]）。无状态，线程安全。
 */
public object CardLayout {
    /**
     * The lines of [lines] whose box centre lies in a field area of [side], in their original
     * order.
     *
     * [lines] 中框中心落在 [side] 某个字段区域内的文本行，保持原有顺序。
     *
     * @param lines OCR lines in the pixel coordinates of the card image. / 使用卡片图像像素坐标的
     *   OCR 文本行。
     * @param side the side the card image shows. / 卡片图像显示的那一面。
     * @param imageWidth width of the card image in pixels. / 卡片图像的宽度（像素）。
     * @param imageHeight height of the card image in pixels. / 卡片图像的高度（像素）。
     * @throws IllegalArgumentException if [imageWidth] or [imageHeight] is not positive. /
     *   [imageWidth] 或 [imageHeight] 不为正数时抛出。
     */
    public fun filter(lines: List<TextLine>, side: CardSide, imageWidth: Int, imageHeight: Int): List<TextLine> {
        require(imageWidth > 0 && imageHeight > 0) { "image size must be positive" }
        return lines.filter { areaOf(it, side, imageWidth, imageHeight) != null }
    }

    /**
     * The field area of [side] that holds the centre of [line]'s box, or null if none does. Areas
     * of one side do not overlap.
     *
     * [side] 中包含 [line] 框中心的字段区域；没有则为 null。同一面的各区域互不重叠。
     */
    internal fun areaOf(line: TextLine, side: CardSide, imageWidth: Int, imageHeight: Int): LayoutArea? {
        val x = (line.box.minX + line.box.maxX) / 2f / imageWidth
        val y = (line.box.minY + line.box.maxY) / 2f / imageHeight
        return LayoutArea.entries.firstOrNull { it.side == side && it.contains(x, y) }
    }
}

/**
 * A field area of the upright card as fractions of its width and height (left ≤ x < right,
 * top ≤ y < bottom), for the centre of a line's box.
 *
 * Measured on the demo card at 856 × 540 (box centres, x / y): labels at x ≈ 0.13; name row
 * y ≈ 0.16, sex and ethnicity 0.28, birth 0.40, address 0.53 and 0.62 (a third address line
 * would be at about 0.71), ID number row 0.85 with the number's centre at x ≈ 0.62; value
 * centres up to x ≈ 0.40 left of the photo, whose left edge is at x ≈ 0.65 (it spans
 * y ≈ 0.13–0.71). Back: title centres at x ≈ 0.60, y 0.13 and 0.33, emblem at x ≈ 0.05–0.22;
 * authority row y ≈ 0.72, validity 0.85, label centres x ≈ 0.31, value centres 0.53 and 0.61.
 * Rows are split half-way between their centres, and the outer edges of each side's areas lie
 * at least 0.1 of the width and of the height beyond the outermost centres, more than the
 * rectifier's tolerated corner error (3 % of the diagonal, about 0.035 of the width or 0.056 of
 * the height).
 *
 * 摆正卡片上的一个字段区域，以卡片宽高的比例表示（left ≤ x < right，top ≤ y < bottom），用于判断
 * 文本框的中心。
 *
 * 在 856 × 540 的演示证件上测得（框中心 x / y）：标签位于 x ≈ 0.13；姓名行 y ≈ 0.16，性别民族
 * 0.28，出生 0.40，住址 0.53 和 0.62（第三行住址约在 0.71），身份号码行 0.85，号码中心 x ≈ 0.62；
 * 照片左侧各值的中心最远到 x ≈ 0.40，照片左边缘在 x ≈ 0.65（纵向约 0.13–0.71）。背面：标题中心
 * x ≈ 0.60，y 为 0.13 和 0.33，国徽位于 x ≈ 0.05–0.22；签发机关行 y ≈ 0.72，有效期限 0.85，标签中心
 * x ≈ 0.31，值中心 0.53 和 0.61。相邻行在两行中心的中点处分界；每一面各区域的外边缘距最外侧的中心
 * 至少为宽度和高度的 0.1，大于矫正器允许的角点误差（对角线的 3%，约为宽度的 0.035 或高度的
 * 0.056）。
 */
internal enum class LayoutArea(
    val side: CardSide,
    private val left: Float,
    private val top: Float,
    private val right: Float,
    private val bottom: Float,
) {
    /**
     * 姓名 and the name.
     *
     * 姓名 及其值。
     */
    NAME(CardSide.FRONT, 0.02f, 0.05f, 0.64f, 0.22f),

    /**
     * 性别 and 民族 with their values.
     *
     * 性别、民族 及其值。
     */
    SEX_ETHNICITY(CardSide.FRONT, 0.02f, 0.22f, 0.64f, 0.34f),

    /**
     * 出生 and the birth date.
     *
     * 出生 及出生日期。
     */
    BIRTH(CardSide.FRONT, 0.02f, 0.34f, 0.64f, 0.47f),

    /**
     * 住址 and up to three address lines, left of the photo.
     *
     * 住址 及至多三行地址，位于照片左侧。
     */
    ADDRESS(CardSide.FRONT, 0.02f, 0.47f, 0.64f, 0.77f),

    /**
     * 公民身份号码 and the number, across the whole width below the photo.
     *
     * 公民身份号码 及号码，在照片下方横跨整个宽度。
     */
    ID_NUMBER(CardSide.FRONT, 0.02f, 0.77f, 0.98f, 0.97f),

    /**
     * 中华人民共和国 and 居民身份证, right of the emblem.
     *
     * 中华人民共和国 和 居民身份证，位于国徽右侧。
     */
    TITLE(CardSide.BACK, 0.28f, 0.03f, 0.98f, 0.45f),

    /**
     * 签发机关 and the issuing authority.
     *
     * 签发机关 及签发机关名称。
     */
    AUTHORITY(CardSide.BACK, 0.18f, 0.62f, 0.98f, 0.785f),

    /**
     * 有效期限 and the validity period.
     *
     * 有效期限 及有效期。
     */
    VALIDITY(CardSide.BACK, 0.18f, 0.785f, 0.98f, 0.97f),
    ;

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}
