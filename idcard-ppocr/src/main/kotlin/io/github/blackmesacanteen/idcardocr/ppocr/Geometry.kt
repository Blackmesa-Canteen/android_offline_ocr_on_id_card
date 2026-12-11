package io.github.blackmesacanteen.idcardocr.ppocr

import kotlin.math.hypot
import kotlin.math.round

/**
 * A point in pixel coordinates (x right, y down). Immutable.
 *
 * 像素坐标中的一个点（x 向右，y 向下）。不可变。
 */
internal data class Pt(val x: Double, val y: Double)

/**
 * Pure-Kotlin geometry steps of the PaddleOCR pipeline, kept free of OpenCV so they can be unit
 * tested on the JVM. Each function names the PaddleOCR v3.8.0 function it ports.
 *
 * PaddleOCR 流水线中的纯 Kotlin 几何步骤，不依赖 OpenCV，以便在 JVM 上做单元测试。每个函数都注明其
 * 移植自 PaddleOCR v3.8.0 的哪个函数。
 */
internal object Geometry {
    /**
     * The four corners in the order top-left, top-right, bottom-right, bottom-left, ported from
     * `TextDetector.order_points_clockwise` in PaddleOCR v3.8.0 `tools/infer/predict_det.py`:
     * top-left has the smallest x + y, bottom-right the largest; of the other two, top-right has
     * the smallest y − x. Ties go to the first point, as with `numpy.argmin`/`argmax`. (The card
     * corners in [OpenCvCardRectifier] use [orderQuadLongSideFirst] instead, which handles larger
     * rotations.)
     *
     * 按左上、右上、右下、左下的顺序返回四个角点，移植自 PaddleOCR v3.8.0 `tools/infer/predict_det.py`
     * 中的 `TextDetector.order_points_clockwise`：左上角 x + y 最小，右下角最大；其余两个点中 y − x
     * 较小的是右上角。并列时取第一个点，与 `numpy.argmin`/`argmax` 相同。（[OpenCvCardRectifier]
     * 中的卡片四角改用 [orderQuadLongSideFirst] 排序，它能处理更大的旋转。）
     *
     * @param points exactly four points. / 恰好四个点。
     */
    fun orderPointsClockwise(points: List<Pt>): List<Pt> {
        require(points.size == 4) { "need 4 points" }
        val sums = points.map { it.x + it.y }
        val topLeft = sums.indices.minBy { sums[it] }
        val bottomRight = sums.indices.maxBy { sums[it] }
        if (topLeft == bottomRight) return points
        val rest = points.indices.filter { it != topLeft && it != bottomRight }
        // numpy.diff(axis=1) of the remaining [x, y] rows: y - x.
        // 对剩余的 [x, y] 行做 numpy.diff(axis=1)：即 y - x。
        val topRight = rest.minBy { points[it].y - points[it].x }
        val bottomLeft = rest.maxBy { points[it].y - points[it].x }
        return listOf(points[topLeft], points[topRight], points[bottomRight], points[bottomLeft])
    }

    /**
     * Orders a card's four corners clockwise (in image coordinates) by their angle around the
     * centre, starting at the one with the smallest x + y, then moves the start by one corner if
     * needed so that the first edge is a long side: the result is top-left, top-right,
     * bottom-right, bottom-left of the card with its long side as the width. Unlike
     * [orderPointsClockwise] this stays correct for in-plane rotations near 45°. Same as
     * `order_quad` in `tools/eval/pipeline.py`.
     *
     * 按四个角点绕中心的角度对卡片角点做顺时针排序（图像坐标系），从 x + y 最小的点开始；必要时把起点
     * 后移一个角点，使第一条边为长边：结果为以长边为宽的卡片的左上、右上、右下、左下。与
     * [orderPointsClockwise] 不同，它在接近 45° 的平面内旋转下仍然正确。与 `tools/eval/pipeline.py`
     * 中的 `order_quad` 相同。
     *
     * @param points exactly four points of a convex quadrilateral. / 凸四边形的恰好四个点。
     */
    fun orderQuadLongSideFirst(points: List<Pt>): List<Pt> {
        require(points.size == 4) { "need 4 points" }
        val cx = points.sumOf { it.x } / 4
        val cy = points.sumOf { it.y } / 4
        var ordered = points.sortedBy { kotlin.math.atan2(it.y - cy, it.x - cx) }
        val start = ordered.indices.minBy { ordered[it].x + ordered[it].y }
        ordered = List(4) { ordered[(start + it) % 4] }
        val w = distance(ordered[0], ordered[1]) + distance(ordered[2], ordered[3])
        val h = distance(ordered[1], ordered[2]) + distance(ordered[3], ordered[0])
        if (h > w) ordered = List(4) { ordered[(1 + it) % 4] }
        return ordered
    }

    /**
     * Mean of the two longer opposite sides over the mean of the two shorter ones, of a
     * quadrilateral ordered by [orderQuadLongSideFirst] (`quad_aspect` in `tools/eval`).
     *
     * 按 [orderQuadLongSideFirst] 排序的四边形中，两条较长对边的平均长度与两条较短对边平均长度之比
     * （`tools/eval` 中的 `quad_aspect`）。
     */
    fun longOverShortSide(quad: List<Pt>): Double {
        val w = distance(quad[0], quad[1]) + distance(quad[2], quad[3])
        val h = distance(quad[1], quad[2]) + distance(quad[3], quad[0])
        return w / maxOf(h, 1e-6)
    }

    /**
     * Orders the four corners of a `cv2.boxPoints` result like `DBPostProcess.get_mini_boxes` in
     * PaddleOCR v3.8.0 `ppocr/postprocess/db_postprocess.py`: stable sort by x, then of the two
     * left points the upper one first, of the two right points the upper one second.
     *
     * 按 PaddleOCR v3.8.0 `ppocr/postprocess/db_postprocess.py` 中 `DBPostProcess.get_mini_boxes`
     * 的方式对 `cv2.boxPoints` 结果的四个角点排序：先按 x 稳定排序，然后左侧两点中较上方的排第一，
     * 右侧两点中较上方的排第二。
     */
    fun miniBoxOrder(boxPoints: List<Pt>): List<Pt> {
        require(boxPoints.size == 4) { "need 4 points" }
        val p = boxPoints.sortedBy { it.x }
        val (i1, i4) = if (p[1].y > p[0].y) 0 to 1 else 1 to 0
        val (i2, i3) = if (p[3].y > p[2].y) 2 to 3 else 3 to 2
        return listOf(p[i1], p[i2], p[i3], p[i4])
    }

    /**
     * Sorts boxes top to bottom, then left to right within a line, ported from `sorted_boxes` in
     * PaddleOCR v3.8.0 `tools/infer/predict_system.py`: sort by the first corner's (y, x), then
     * bubble each box left past its predecessors while their first corners are less than 10 px
     * apart vertically and it is further left.
     *
     * 将框从上到下排序，同一行内从左到右，移植自 PaddleOCR v3.8.0 `tools/infer/predict_system.py` 的
     * `sorted_boxes`：先按第一个角点的 (y, x) 排序，然后只要相邻框第一个角点的垂直距离小于 10 px 且该框
     * 更靠左，就把它向前冒泡。
     */
    fun <T> sortedBoxes(boxes: List<T>, firstCorner: (T) -> Pt): List<T> {
        val sorted = boxes.sortedWith(compareBy<T>({ firstCorner(it).y }, { firstCorner(it).x })).toMutableList()
        for (i in 0 until sorted.size - 1) {
            for (j in i downTo 0) {
                val next = firstCorner(sorted[j + 1])
                val current = firstCorner(sorted[j])
                if (kotlin.math.abs(next.y - current.y) < 10 && next.x < current.x) {
                    val tmp = sorted[j]
                    sorted[j] = sorted[j + 1]
                    sorted[j + 1] = tmp
                } else {
                    break
                }
            }
        }
        return sorted
    }

    /**
     * The network input size for detection, ported from `DetResizeForTest.resize_image_type0` in
     * PaddleX v3.8.0 `paddlex/inference/models/text_detection/processors.py` (the same as PaddleOCR
     * v3.8.0 `ppocr/data/imaug/operators.py` plus the `max_side_limit` guard). Both sides are
     * rounded to a multiple of 32 with Python's `round`, which rounds halves to even; Kotlin's
     * [round] does the same.
     *
     * 检测网络的输入尺寸，移植自 PaddleX v3.8.0 `paddlex/inference/models/text_detection/processors.py`
     * 中的 `DetResizeForTest.resize_image_type0`（与 PaddleOCR v3.8.0 `ppocr/data/imaug/operators.py`
     * 相同，另加 `max_side_limit` 保护）。两边都用 Python 的 `round` 取整到 32 的倍数，它把 .5 舍入到
     * 偶数；Kotlin 的 [round] 行为相同。
     *
     * @return (height, width). / （高，宽）。
     */
    fun detInputSize(
        height: Int,
        width: Int,
        limitSideLen: Int,
        limitType: LimitType,
        maxSideLimit: Int = 4000,
    ): Pair<Int, Int> {
        val ratio = when (limitType) {
            LimitType.MAX -> if (maxOf(height, width) > limitSideLen) {
                limitSideLen.toDouble() / maxOf(height, width)
            } else {
                1.0
            }
            LimitType.MIN -> if (minOf(height, width) < limitSideLen) {
                limitSideLen.toDouble() / minOf(height, width)
            } else {
                1.0
            }
        }
        var resizeH = (height * ratio).toInt()
        var resizeW = (width * ratio).toInt()
        if (maxOf(resizeH, resizeW) > maxSideLimit) {
            val r = maxSideLimit.toDouble() / maxOf(resizeH, resizeW)
            resizeH = (resizeH * r).toInt()
            resizeW = (resizeW * r).toInt()
        }
        resizeH = maxOf((round(resizeH / 32.0) * 32).toInt(), 32)
        resizeW = maxOf((round(resizeW / 32.0) * 32).toInt(), 32)
        return resizeH to resizeW
    }

    /**
     * How [detInputSize] limits the image side (PaddleOCR's `limit_type`).
     *
     * [detInputSize] 限制图像边长的方式（PaddleOCR 的 `limit_type`）。
     */
    enum class LimitType {
        /**
         * Shrink so the longer side is at most the limit.
         *
         * 缩小使长边不超过限制。
         */
        MAX,

        /**
         * Enlarge so the shorter side is at least the limit.
         *
         * 放大使短边不小于限制。
         */
        MIN,
    }

    /**
     * Euclidean distance.
     *
     * 欧氏距离。
     */
    fun distance(a: Pt, b: Pt): Double = hypot(a.x - b.x, a.y - b.y)

    /**
     * Area of a simple polygon (shoelace formula), as `shapely.geometry.Polygon.area`.
     *
     * 简单多边形的面积（鞋带公式），与 `shapely.geometry.Polygon.area` 相同。
     */
    fun polygonArea(points: List<Pt>): Double {
        var twice = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            twice += a.x * b.y - b.x * a.y
        }
        return kotlin.math.abs(twice) / 2.0
    }

    /**
     * Perimeter of a closed polygon, as `shapely.geometry.Polygon.length`.
     *
     * 闭合多边形的周长，与 `shapely.geometry.Polygon.length` 相同。
     */
    fun polygonPerimeter(points: List<Pt>): Double =
        points.indices.sumOf { distance(points[it], points[(it + 1) % points.size]) }

    /**
     * Width of each line image in a recognition batch, ported from `TextRecognizer.__call__` and
     * `resize_norm_img` in PaddleOCR v3.8.0 `tools/infer/predict_rec.py`, with the width cap of
     * `OCRReisizeNormImg` (`max_imgW = 3200`) in PaddleX v3.8.0
     * `paddlex/inference/models/text_recognition/processors.py`.
     *
     * The batch is padded to `int(48 × max(320 / 48, widest w/h in the batch))`, at most 3200.
     * Each image keeps its aspect ratio at height 48 (`ceil(48 × w / h)`), unless that is wider
     * than the batch width; then it is squeezed to the batch width.
     *
     * 识别批次中每张行图像的宽度，移植自 PaddleOCR v3.8.0 `tools/infer/predict_rec.py` 的
     * `TextRecognizer.__call__` 和 `resize_norm_img`，并采用 PaddleX v3.8.0
     * `paddlex/inference/models/text_recognition/processors.py` 中 `OCRReisizeNormImg` 的宽度上限
     * （`max_imgW = 3200`）。
     *
     * 批次填充到 `int(48 × max(320 / 48, 批内最大宽高比))`，最大 3200。每张图像在高度 48 下保持宽高比
     * （`ceil(48 × w / h)`），若超过批次宽度则压缩到批次宽度。
     *
     * @param sizes (width, height) of each line image in the batch. / 批内每张行图像的（宽，高）。
     * @return the padded batch width and the resized width of each image. / 填充后的批次宽度，以及每张
     *   图像缩放后的宽度。
     */
    fun recBatchWidths(sizes: List<Pair<Int, Int>>): Pair<Int, List<Int>> {
        var maxRatio = REC_WIDTH.toDouble() / REC_HEIGHT
        for ((w, h) in sizes) maxRatio = maxOf(maxRatio, w.toDouble() / h)
        val batchWidth = minOf((REC_HEIGHT * maxRatio).toInt(), REC_MAX_WIDTH)
        val widths = sizes.map { (w, h) ->
            val resized = kotlin.math.ceil(REC_HEIGHT * (w.toDouble() / h)).toInt()
            minOf(resized, batchWidth).coerceAtLeast(1)
        }
        return batchWidth to widths
    }

    /**
     * Recognition input height (`rec_image_shape` [3, 48, 320]).
     *
     * 识别输入高度（`rec_image_shape` [3, 48, 320]）。
     */
    const val REC_HEIGHT: Int = 48

    /**
     * Recognition base width; batches are at least this wide.
     *
     * 识别的基准宽度；批次宽度不小于此值。
     */
    const val REC_WIDTH: Int = 320

    /**
     * PaddleX's `max_imgW` for PP-OCRv5 recognition.
     *
     * PaddleX 中 PP-OCRv5 识别的 `max_imgW`。
     */
    const val REC_MAX_WIDTH: Int = 3200
}
