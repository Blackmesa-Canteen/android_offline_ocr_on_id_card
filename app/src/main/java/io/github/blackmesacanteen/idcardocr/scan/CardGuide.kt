package io.github.blackmesacanteen.idcardocr.scan

/**
 * A rectangle; right and bottom are exclusive.
 *
 * 矩形；right 和 bottom 不包含在内。
 */
data class GuideRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * A rectangle in buffer pixels; right and bottom are exclusive.
 *
 * 以缓冲区像素为单位的矩形；right 和 bottom 不包含在内。
 */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * The card-shaped guide shown over the preview, and the matching region of the analysis frame.
 * The overlay and the crop use the same [rectIn], so what is inside the guide is what gets
 * recognised. Plain Kotlin so the geometry can be unit-tested.
 *
 * 显示在预览上方的卡片形取景框，以及分析帧中与之对应的区域。叠加层和裁剪使用同一个 [rectIn]，因此
 * 取景框内的内容就是被识别的内容。纯 Kotlin 实现，以便对几何计算进行单元测试。
 */
object CardGuide {
    /**
     * ISO/IEC 7810 ID-1, the size of the resident identity card: 85.6 mm × 54 mm.
     *
     * ISO/IEC 7810 ID-1，即居民身份证的尺寸：85.6 mm × 54 mm。
     */
    const val CARD_ASPECT = 85.6f / 54f
    private const val MAX_WIDTH_FRACTION = 0.9f
    private const val MAX_HEIGHT_FRACTION = 0.7f

    /**
     * The guide, centred in an upright area of [width] × [height].
     *
     * 在 [width] × [height] 的正向区域内居中放置的取景框。
     */
    fun rectIn(width: Float, height: Float): GuideRect {
        var guideWidth = width * MAX_WIDTH_FRACTION
        var guideHeight = guideWidth / CARD_ASPECT
        if (guideHeight > height * MAX_HEIGHT_FRACTION) {
            guideHeight = height * MAX_HEIGHT_FRACTION
            guideWidth = guideHeight * CARD_ASPECT
        }
        val left = (width - guideWidth) / 2f
        val top = (height - guideHeight) / 2f
        return GuideRect(left, top, left + guideWidth, top + guideHeight)
    }

    /**
     * The guide's region in the (unrotated) analysis buffer.
     *
     * [visible] is the part of the buffer that the preview shows (CameraX's crop rect when the
     * preview and the analysis share a ViewPort), and [rotationDegrees] is the clockwise rotation
     * that makes the buffer upright. The guide is placed in the upright visible area exactly as
     * on screen and then mapped back into buffer coordinates; rotating the returned region by
     * [rotationDegrees] gives the upright card.
     *
     * 取景框在（未旋转的）分析缓冲区中的区域。
     *
     * [visible] 是预览所显示的那部分缓冲区（预览和分析共用一个 ViewPort 时，即 CameraX 的裁剪矩形），
     * [rotationDegrees] 是使缓冲区转正所需的顺时针旋转角度。取景框先按屏幕上的方式放入转正后的可见区域，
     * 再映射回缓冲区坐标；将返回的区域旋转 [rotationDegrees] 即得到正向的卡片。
     */
    fun regionInBuffer(visible: PixelRect, rotationDegrees: Int): PixelRect {
        val w = visible.width.toFloat()
        val h = visible.height.toFloat()
        val sideways = rotationDegrees == 90 || rotationDegrees == 270
        val g = if (sideways) rectIn(h, w) else rectIn(w, h)
        // Inverse of the clockwise rotation, in coordinates local to the visible area.
        // 顺时针旋转的逆变换，使用相对于可见区域的局部坐标。
        val local = when (rotationDegrees) {
            0 -> GuideRect(g.left, g.top, g.right, g.bottom)
            90 -> GuideRect(g.top, h - g.right, g.bottom, h - g.left)
            180 -> GuideRect(w - g.right, h - g.bottom, w - g.left, h - g.top)
            270 -> GuideRect(w - g.bottom, g.left, w - g.top, g.right)
            else -> throw IllegalArgumentException("rotation must be 0, 90, 180 or 270")
        }
        return PixelRect(
            left = visible.left + kotlin.math.floor(local.left).toInt(),
            top = visible.top + kotlin.math.floor(local.top).toInt(),
            right = visible.left + kotlin.math.ceil(local.right).toInt().coerceAtMost(visible.width),
            bottom = visible.top + kotlin.math.ceil(local.bottom).toInt().coerceAtMost(visible.height),
        )
    }

    /**
     * Margin added on every side of the guide region before cropping, as a fraction of the
     * region's width (left and right) and height (top and bottom). The rectifier finds the card
     * by its outline, so the card's edges must lie inside the crop; without a margin a card that
     * fills the guide exactly has its edges on the crop border and is not found.
     *
     * 裁剪前在取景框区域每一边增加的边距，左右按区域宽度、上下按区域高度的比例计算。矫正器通过轮廓
     * 查找卡片，因此卡片边缘必须位于裁剪范围之内；若没有边距，正好填满取景框的卡片的边缘会落在裁剪
     * 边界上，从而找不到卡片。
     */
    const val CROP_MARGIN = 0.08f

    /**
     * [region] grown by [margin] of its width and height on every side, clamped to [bounds] (the
     * whole buffer). Rotation does not matter: the margin is symmetric.
     *
     * 将 [region] 每一边按其宽、高的 [margin] 比例扩大，并限制在 [bounds]（整个缓冲区）之内。与旋转
     * 无关：边距是对称的。
     */
    fun withMargin(region: PixelRect, bounds: PixelRect, margin: Float = CROP_MARGIN): PixelRect {
        val dx = kotlin.math.round(region.width * margin).toInt()
        val dy = kotlin.math.round(region.height * margin).toInt()
        return PixelRect(
            left = (region.left - dx).coerceAtLeast(bounds.left),
            top = (region.top - dy).coerceAtLeast(bounds.top),
            right = (region.right + dx).coerceAtMost(bounds.right),
            bottom = (region.bottom + dy).coerceAtMost(bounds.bottom),
        )
    }
}
