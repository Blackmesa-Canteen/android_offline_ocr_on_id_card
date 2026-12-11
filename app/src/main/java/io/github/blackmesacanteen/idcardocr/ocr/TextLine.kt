package io.github.blackmesacanteen.idcardocr.ocr

/** A point in image coordinates (pixels, origin at the top-left, y grows downwards). */
data class Point(val x: Float, val y: Float)

/**
 * A text box as four corners in image coordinates, clockwise from the top-left corner.
 * Plain Kotlin so that layout code can be unit-tested without Android.
 */
data class Quad(
    val topLeft: Point,
    val topRight: Point,
    val bottomRight: Point,
    val bottomLeft: Point,
) {
    val minX: Float get() = minOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)
    val maxX: Float get() = maxOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)
    val minY: Float get() = minOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)
    val maxY: Float get() = maxOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)
    val centerY: Float get() = (topLeft.y + topRight.y + bottomRight.y + bottomLeft.y) / 4f

    /** Mean length of the left and right edges: the text height for a roughly upright box. */
    val height: Float
        get() = (distance(topLeft, bottomLeft) + distance(topRight, bottomRight)) / 2f

    companion object {
        /** An axis-aligned box. */
        fun fromRect(left: Float, top: Float, right: Float, bottom: Float): Quad = Quad(
            topLeft = Point(left, top),
            topRight = Point(right, top),
            bottomRight = Point(right, bottom),
            bottomLeft = Point(left, bottom),
        )

        private fun distance(a: Point, b: Point): Float {
            val dx = a.x - b.x
            val dy = a.y - b.y
            return kotlin.math.sqrt(dx * dx + dy * dy)
        }
    }
}

/**
 * One recognised line of text. [confidence] is in 0..1.
 *
 * [toString] leaves out [text] (only its length is shown), so that recognised text cannot end up
 * in a log by accident.
 */
data class TextLine(val text: String, val confidence: Float, val box: Quad) {
    override fun toString(): String =
        "TextLine(textLength=${text.length}, confidence=$confidence, box=$box)"
}
