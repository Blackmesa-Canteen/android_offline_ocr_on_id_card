package io.github.blackmesacanteen.idcardocr.core.geometry

import kotlin.math.sqrt

/**
 * A point in image coordinates: pixels, origin at the top-left corner, y grows downwards.
 *
 * Immutable and safe to share between threads.
 *
 * 图像坐标系中的一个点：单位为像素，原点在左上角，y 向下增大。
 *
 * 不可变，可安全地在线程间共享。
 */
public data class Point(
    /**
     * Horizontal position in pixels.
     *
     * 水平位置，单位为像素。
     */
    val x: Float,
    /**
     * Vertical position in pixels, growing downwards.
     *
     * 垂直位置，单位为像素，向下增大。
     */
    val y: Float,
)

/**
 * A quadrilateral in image coordinates, given as four corners clockwise from the top-left one.
 * Used for text boxes, which may be slightly rotated or skewed.
 *
 * Plain Kotlin, so layout code can be unit-tested without Android. Immutable and safe to share
 * between threads.
 *
 * 图像坐标系中的四边形，由从左上角起顺时针排列的四个角点表示。用于文本框，文本框可能略有旋转或倾斜。
 *
 * 纯 Kotlin 实现，因此版面代码无需 Android 即可进行单元测试。不可变，可安全地在线程间共享。
 */
public data class Quad(
    /**
     * The top-left corner.
     *
     * 左上角。
     */
    val topLeft: Point,
    /**
     * The top-right corner.
     *
     * 右上角。
     */
    val topRight: Point,
    /**
     * The bottom-right corner.
     *
     * 右下角。
     */
    val bottomRight: Point,
    /**
     * The bottom-left corner.
     *
     * 左下角。
     */
    val bottomLeft: Point,
) {
    /**
     * The smallest x of the four corners.
     *
     * 四个角点中最小的 x。
     */
    val minX: Float get() = minOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)

    /**
     * The largest x of the four corners.
     *
     * 四个角点中最大的 x。
     */
    val maxX: Float get() = maxOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)

    /**
     * The smallest y of the four corners.
     *
     * 四个角点中最小的 y。
     */
    val minY: Float get() = minOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)

    /**
     * The largest y of the four corners.
     *
     * 四个角点中最大的 y。
     */
    val maxY: Float get() = maxOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)

    /**
     * The mean y of the four corners.
     *
     * 四个角点 y 的平均值。
     */
    val centerY: Float get() = (topLeft.y + topRight.y + bottomRight.y + bottomLeft.y) / 4f

    /**
     * Mean length of the left and right edges: the text height for a roughly upright box.
     *
     * 左右两条边的平均长度：对于大致竖直的框，即为文字高度。
     */
    val height: Float
        get() = (distance(topLeft, bottomLeft) + distance(topRight, bottomRight)) / 2f

    /**
     * Factory functions.
     *
     * 工厂函数。
     */
    public companion object {
        /**
         * An axis-aligned box from its edges; [right] > [left] and [bottom] > [top].
         *
         * 由四条边构造与坐标轴对齐的框；要求 [right] > [left] 且 [bottom] > [top]。
         */
        public fun fromRect(left: Float, top: Float, right: Float, bottom: Float): Quad = Quad(
            topLeft = Point(left, top),
            topRight = Point(right, top),
            bottomRight = Point(right, bottom),
            bottomLeft = Point(left, bottom),
        )

        private fun distance(a: Point, b: Point): Float {
            val dx = a.x - b.x
            val dy = a.y - b.y
            return sqrt(dx * dx + dy * dy)
        }
    }
}
