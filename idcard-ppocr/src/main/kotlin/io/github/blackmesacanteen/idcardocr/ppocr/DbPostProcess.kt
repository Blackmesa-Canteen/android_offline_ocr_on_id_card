package io.github.blackmesacanteen.idcardocr.ppocr

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.RotatedRect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * A detected text box: four corners in the source image's pixel coordinates (integers, as in
 * PaddleOCR) and the mean probability inside the unexpanded box.
 *
 * 检测到的文本框：源图像像素坐标中的四个角点（与 PaddleOCR 一样为整数），以及未扩张框内的平均概率。
 */
internal data class DetBox(val points: List<Pt>, val score: Double)

/**
 * The DB (Differentiable Binarization) post-processing that turns the detection model's
 * probability map into quadrilateral text boxes, ported call by call from `DBPostProcess` in
 * PaddleOCR v3.8.0 `ppocr/postprocess/db_postprocess.py` with `box_type="quad"`,
 * `score_mode="fast"` and no dilation (PaddleX v3.8.0
 * `paddlex/inference/models/text_detection/processors.py` has the same steps):
 *
 * 1. `__call__`: binarise `pred > thresh`.
 * 2. `boxes_from_bitmap`: `cv2.findContours(RETR_LIST, CHAIN_APPROX_SIMPLE)`, at most
 *    `max_candidates` contours, in OpenCV's order.
 * 3. `get_mini_boxes`: `cv2.minAreaRect` + `cv2.boxPoints`, corners ordered; skip if the short
 *    side < `min_size` (3).
 * 4. `box_score_fast`: mean of `pred` under the box, filled with `cv2.fillPoly` on the clipped
 *    bounding rectangle; skip if < `box_thresh`.
 * 5. `unclip`: grow the box by D = area × `unclip_ratio` / perimeter (DBNet, Liao et al., AAAI
 *    2020, eq. 10) with a round-join polygon offset on integer coordinates, as pyclipper does
 *    (see [unclip] and [ClipperRoundOffset]).
 * 6. `get_mini_boxes` again; skip if the short side < `min_size` + 2.
 * 7. Rescale to the source size: `clip(round(x / width × dest_width), 0, dest_width)` (NumPy
 *    rounds halves to even, as Kotlin's [round] does), then truncate to int.
 *
 * Not thread-safe only in the sense that the [Mat]s passed in must not be modified meanwhile; it
 * holds no state. The caller must have loaded OpenCV's native library.
 *
 * DB（可微分二值化）后处理：把检测模型的概率图转换为四边形文本框，逐个调用地移植自 PaddleOCR v3.8.0
 * `ppocr/postprocess/db_postprocess.py` 中的 `DBPostProcess`，参数为 `box_type="quad"`、
 * `score_mode="fast"`、不做膨胀（PaddleX v3.8.0 `paddlex/inference/models/text_detection/processors.py`
 * 的步骤相同）：
 *
 * 1. `__call__`：按 `pred > thresh` 二值化。
 * 2. `boxes_from_bitmap`：`cv2.findContours(RETR_LIST, CHAIN_APPROX_SIMPLE)`，最多 `max_candidates`
 *    个轮廓，按 OpenCV 返回的顺序。
 * 3. `get_mini_boxes`：`cv2.minAreaRect` + `cv2.boxPoints` 并排序角点；短边 < `min_size`（3）则跳过。
 * 4. `box_score_fast`：在裁剪后的外接矩形上用 `cv2.fillPoly` 填充框，取框内 `pred` 的平均值；
 *    < `box_thresh` 则跳过。
 * 5. `unclip`：像 pyclipper 一样在整数坐标上用圆角连接的多边形外扩，把框扩大
 *    D = 面积 × `unclip_ratio` / 周长（DBNet，Liao 等，AAAI 2020，式 10）（见 [unclip] 和
 *    [ClipperRoundOffset]）。
 * 6. 再次 `get_mini_boxes`；短边 < `min_size` + 2 则跳过。
 * 7. 缩放回源图尺寸：`clip(round(x / width × dest_width), 0, dest_width)`（NumPy 把 .5 舍入到偶数，
 *    Kotlin 的 [round] 相同），然后截断为整数。
 *
 * 本类不持有状态；只要求在调用期间不修改传入的 [Mat]。调用方必须已加载 OpenCV 的原生库。
 *
 * @param thresh binarisation threshold (PaddleOCR `det_db_thresh`). / 二值化阈值。
 * @param boxThresh minimum mean probability of a box (`det_db_box_thresh`). / 框的最小平均概率。
 * @param unclipRatio expansion ratio r′ (`det_db_unclip_ratio`). / 扩张系数 r′。
 * @param maxCandidates maximum number of contours examined. / 最多检查的轮廓数。
 */
internal class DbPostProcess(
    private val thresh: Double = 0.3,
    private val boxThresh: Double = 0.6,
    private val unclipRatio: Double = 1.5,
    private val maxCandidates: Int = 1000,
) {
    private val minSize = 3

    /**
     * Runs the post-processing.
     *
     * 执行后处理。
     *
     * @param pred the probability map, `CV_32FC1`, the size of the network input. / 概率图，
     *   `CV_32FC1`，大小与网络输入相同。
     * @param destWidth the source image width the boxes are scaled to. / 框要缩放到的源图宽度。
     * @param destHeight the source image height. / 源图高度。
     */
    fun boxes(pred: Mat, destWidth: Int, destHeight: Int): List<DetBox> {
        require(pred.type() == CvType.CV_32FC1) { "pred must be CV_32FC1" }
        val height = pred.rows()
        val width = pred.cols()
        val bitmap = Mat()
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        try {
            // (pred > thresh) * 255 as uint8. / (pred > thresh) * 255，类型 uint8。
            Core.compare(pred, Scalar(thresh), bitmap, Core.CMP_GT)
            Imgproc.findContours(bitmap, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val result = ArrayList<DetBox>()
            for (index in 0 until minOf(contours.size, maxCandidates)) {
                val (points, shortSide) = miniBox(contours[index])
                if (shortSide < minSize) continue
                val score = boxScoreFast(pred, points)
                if (boxThresh > score) continue
                val (box, expandedShortSide) = unclip(points) ?: continue
                if (expandedShortSide < minSize + 2) continue
                val scaled = box.map { p ->
                    Pt(
                        round(p.x / width * destWidth).coerceIn(0.0, destWidth.toDouble()).toInt().toDouble(),
                        round(p.y / height * destHeight).coerceIn(0.0, destHeight.toDouble()).toInt().toDouble(),
                    )
                }
                result.add(DetBox(scaled, score))
            }
            return result
        } finally {
            bitmap.release()
            hierarchy.release()
            contours.forEach { it.release() }
        }
    }

    /**
     * `get_mini_boxes` for a contour: ordered corners of its minimum-area rectangle and that
     * rectangle's short side.
     *
     * 轮廓的 `get_mini_boxes`：其最小面积矩形的有序角点，以及该矩形的短边长度。
     */
    private fun miniBox(contour: MatOfPoint): Pair<List<Pt>, Double> {
        val contour2f = MatOfPoint2f(*contour.toArray())
        try {
            return miniBox(Imgproc.minAreaRect(contour2f))
        } finally {
            contour2f.release()
        }
    }

    /**
     * `get_mini_boxes` for a rotated rectangle.
     *
     * 旋转矩形的 `get_mini_boxes`。
     */
    private fun miniBox(rect: RotatedRect): Pair<List<Pt>, Double> {
        val corners = Mat()
        try {
            Imgproc.boxPoints(rect, corners)
            val values = FloatArray(8)
            corners.get(0, 0, values)
            val points = List(4) { Pt(values[2 * it].toDouble(), values[2 * it + 1].toDouble()) }
            // cv2.minAreaRect returns float32 sizes. / cv2.minAreaRect 返回 float32 的尺寸。
            val shortSide = minOf(rect.size.width.toFloat(), rect.size.height.toFloat()).toDouble()
            return Geometry.miniBoxOrder(points) to shortSide
        } finally {
            corners.release()
        }
    }

    /**
     * `box_score_fast`: the mean of [pred] inside [box].
     *
     * `box_score_fast`：[box] 内 [pred] 的平均值。
     */
    private fun boxScoreFast(pred: Mat, box: List<Pt>): Double {
        val h = pred.rows()
        val w = pred.cols()
        val xmin = floor(box.minOf { it.x }).toInt().coerceIn(0, w - 1)
        val xmax = ceil(box.maxOf { it.x }).toInt().coerceIn(0, w - 1)
        val ymin = floor(box.minOf { it.y }).toInt().coerceIn(0, h - 1)
        val ymax = ceil(box.maxOf { it.y }).toInt().coerceIn(0, h - 1)
        val mask = Mat.zeros(ymax - ymin + 1, xmax - xmin + 1, CvType.CV_8UC1)
        // MatOfPoint truncates towards zero, like numpy's astype("int32").
        // MatOfPoint 向零截断，与 numpy 的 astype("int32") 相同。
        val polygon = MatOfPoint(*box.map { Point(it.x - xmin, it.y - ymin) }.toTypedArray())
        val region = pred.submat(Rect(xmin, ymin, xmax - xmin + 1, ymax - ymin + 1))
        try {
            Imgproc.fillPoly(mask, listOf(polygon), Scalar(1.0))
            return Core.mean(region, mask).`val`[0]
        } finally {
            mask.release()
            polygon.release()
            region.release()
        }
    }

    /**
     * `unclip` followed by the second `get_mini_boxes`, for the rectangle [box].
     *
     * PaddleOCR grows the box by D = area × `unclip_ratio` / perimeter with pyclipper (round
     * joins) and takes the minimum-area rectangle of the result. For an exact rectangle that would
     * simply be the rectangle grown by D on every side (the round-join offset is a rounded
     * rectangle whose straight edges lie on that rectangle). But pyclipper works on integers: it
     * truncates the float corners towards zero, so the polygon it offsets is no longer exactly a
     * rectangle, and it rounds the offset vertices. Growing the float rectangle analytically
     * missed PaddleOCR's box by up to IoU 0.947 on a rotated box in the equivalence test, so the
     * integer offset is reproduced instead with [ClipperRoundOffset] (a port of the Clipper code
     * pyclipper uses), and OpenCV's `minAreaRect` is taken of its vertices as in PaddleOCR.
     *
     * 对矩形 [box] 执行 `unclip`，然后再做一次 `get_mini_boxes`。
     *
     * PaddleOCR 用 pyclipper（圆角连接）把框扩大 D = 面积 × `unclip_ratio` / 周长，再取结果的最小面积
     * 矩形。对精确的矩形而言，这就是把矩形四边各扩大 D（圆角外扩得到的圆角矩形，其直边就落在该矩形
     * 上）。但 pyclipper 使用整数：它把浮点角点向零截断，因此被外扩的多边形不再严格是矩形，并且外扩后的
     * 顶点会被取整。在等价性测试中，对浮点矩形直接解析扩大的结果与 PaddleOCR 的框在一个旋转框上 IoU
     * 只有 0.947，因此这里改为用 [ClipperRoundOffset]（pyclipper 所用 Clipper 代码的移植）重现整数
     * 外扩，再像 PaddleOCR 一样对其顶点取 OpenCV 的 `minAreaRect`。
     *
     * @return the ordered corners of the grown rectangle and its short side, or null if the
     *   offset is empty. / 扩大后矩形的有序角点及其短边长度；若外扩结果为空则返回 null。
     */
    private fun unclip(box: List<Pt>): Pair<List<Pt>, Double>? {
        val area = Geometry.polygonArea(box)
        val length = Geometry.polygonPerimeter(box)
        val distance = area * unclipRatio / length
        // pyclipper's conversion of the float32 corners to Clipper's integers: truncation.
        // pyclipper 把 float32 角点转换为 Clipper 整数的方式：截断。
        val path = box.map { longArrayOf(it.x.toFloat().toLong(), it.y.toFloat().toLong()) }
        val expanded = ClipperRoundOffset.offset(path, distance)
        if (expanded.isEmpty()) return null
        val polygon = MatOfPoint2f(*expanded.map { Point(it[0].toDouble(), it[1].toDouble()) }.toTypedArray())
        try {
            return miniBox(Imgproc.minAreaRect(polygon))
        } finally {
            polygon.release()
        }
    }
}
