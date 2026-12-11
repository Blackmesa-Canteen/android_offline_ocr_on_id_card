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
public class Point(
    /**
     * Horizontal position in pixels.
     *
     * 水平位置，单位为像素。
     */
    public val x: Float,
    /**
     * Vertical position in pixels, growing downwards.
     *
     * 垂直位置，单位为像素，向下增大。
     */
    public val y: Float,
) {
    /**
     * Equal when [x] and [y] are equal (compared like [Float.equals]).
     *
     * [x] 和 [y] 都相等时即相等（按 [Float.equals] 的方式比较）。
     */
    override fun equals(other: Any?): Boolean =
        other is Point && x.equals(other.x) && y.equals(other.y)

    /**
     * Hash of [x] and [y].
     *
     * [x] 与 [y] 的哈希值。
     */
    override fun hashCode(): Int = 31 * x.hashCode() + y.hashCode()

    /**
     * For example `Point(x=1.0, y=2.0)`.
     *
     * 例如 `Point(x=1.0, y=2.0)`。
     */
    override fun toString(): String = "Point(x=$x, y=$y)"
}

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
public class Quad(
    /**
     * The top-left corner.
     *
     * 左上角。
     */
    public val topLeft: Point,
    /**
     * The top-right corner.
     *
     * 右上角。
     */
    public val topRight: Point,
    /**
     * The bottom-right corner.
     *
     * 右下角。
     */
    public val bottomRight: Point,
    /**
     * The bottom-left corner.
     *
     * 左下角。
     */
    public val bottomLeft: Point,
) {
    /**
     * The smallest x of the four corners.
     *
     * 四个角点中最小的 x。
     */
    public val minX: Float get() = minOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)

    /**
     * The largest x of the four corners.
     *
     * 四个角点中最大的 x。
     */
    public val maxX: Float get() = maxOf(topLeft.x, topRight.x, bottomRight.x, bottomLeft.x)

    /**
     * The smallest y of the four corners.
     *
     * 四个角点中最小的 y。
     */
    public val minY: Float get() = minOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)

    /**
     * The largest y of the four corners.
     *
     * 四个角点中最大的 y。
     */
    public val maxY: Float get() = maxOf(topLeft.y, topRight.y, bottomRight.y, bottomLeft.y)

    /**
     * The mean y of the four corners.
     *
     * 四个角点 y 的平均值。
     */
    public val centerY: Float get() = (topLeft.y + topRight.y + bottomRight.y + bottomLeft.y) / 4f

    /**
     * Mean length of the left and right edges: the text height for a roughly upright box.
     *
     * 左右两条边的平均长度：对于大致竖直的框，即为文字高度。
     */
    public val height: Float
        get() = (distance(topLeft, bottomLeft) + distance(topRight, bottomRight)) / 2f

    /**
     * Equal when all four corners are equal.
     *
     * 四个角点都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is Quad && topLeft == other.topLeft && topRight == other.topRight &&
            bottomRight == other.bottomRight && bottomLeft == other.bottomLeft

    /**
     * Hash of the four corners.
     *
     * 四个角点的哈希值。
     */
    override fun hashCode(): Int {
        var result = topLeft.hashCode()
        result = 31 * result + topRight.hashCode()
        result = 31 * result + bottomRight.hashCode()
        result = 31 * result + bottomLeft.hashCode()
        return result
    }

    /**
     * The four corners, clockwise from the top-left one.
     *
     * 四个角点，从左上角起顺时针排列。
     */
    override fun toString(): String =
        "Quad(topLeft=$topLeft, topRight=$topRight, bottomRight=$bottomRight, bottomLeft=$bottomLeft)"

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
