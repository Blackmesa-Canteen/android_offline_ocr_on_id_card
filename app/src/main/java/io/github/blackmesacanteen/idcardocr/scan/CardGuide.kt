package io.github.blackmesacanteen.idcardocr.scan

/** A rectangle; right and bottom are exclusive. */
data class GuideRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** A rectangle in buffer pixels; right and bottom are exclusive. */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * The card-shaped guide shown over the preview, and the matching region of the analysis frame.
 * The overlay and the crop use the same [rectIn], so what is inside the guide is what gets
 * recognised. Plain Kotlin so the geometry can be unit-tested.
 */
object CardGuide {
    /** ISO/IEC 7810 ID-1, the size of the resident identity card: 85.6 mm × 54 mm. */
    const val CARD_ASPECT = 85.6f / 54f
    private const val MAX_WIDTH_FRACTION = 0.9f
    private const val MAX_HEIGHT_FRACTION = 0.7f

    /** The guide, centred in an upright area of [width] × [height]. */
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
     */
    fun regionInBuffer(visible: PixelRect, rotationDegrees: Int): PixelRect {
        val w = visible.width.toFloat()
        val h = visible.height.toFloat()
        val sideways = rotationDegrees == 90 || rotationDegrees == 270
        val g = if (sideways) rectIn(h, w) else rectIn(w, h)
        // Inverse of the clockwise rotation, in coordinates local to the visible area.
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
}
