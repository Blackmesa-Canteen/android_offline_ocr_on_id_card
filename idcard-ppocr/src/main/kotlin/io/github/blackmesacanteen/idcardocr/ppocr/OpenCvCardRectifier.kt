package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.geometry.Point
import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.scanner.CardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.RectifiedCard
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point as CvPoint
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

/**
 * A [CardRectifier] that finds the card's outline with classical computer vision and warps it to
 * an upright [outputWidth] × [outputHeight] image. No learned model.
 *
 * The method is the usual document-scanner pipeline (for example A. Rosebrock, "How to Build a
 * Kick-Ass Mobile Document Scanner in Just 5 Minutes", PyImageSearch, 2014): grey scale →
 * Gaussian blur → Canny edges (Canny, IEEE TPAMI 1986) → dilation to close small gaps →
 * contours (Suzuki and Abe, CVGIP 1985, `findContours`) → polygon approximation
 * (Douglas–Peucker, `approxPolyDP` with ε = 2 % of the perimeter) → the largest convex
 * quadrilateral whose area is at least [minAreaFraction] of the frame and whose side ratio is
 * within [aspectTolerance] of ISO/IEC 7810 ID-1 (85.6 : 54) → corners ordered → perspective
 * warp (`warpPerspective`, bicubic). Edges are searched on a copy scaled to at most
 * 640 px wide, which is enough for the card outline and keeps it fast.
 *
 * The default output, 856 × 540, is 10 px per millimetre of the card: the smallest print (about
 * 2.5–3 mm high) gets roughly 25–30 px, close to the recogniser's 48 px input height, and the
 * detector input stays small (864 × 544, see [PpOcrEngine]).
 *
 * Limitation: the card's four edges must be visible inside the frame. If the card fills the frame
 * edge to edge, no outline is found and [rectify] returns null. The thresholds are starting values
 * and need tuning on real devices.
 *
 * Contract: as for [CardRectifier]. Stateless apart from its parameters; holds no native
 * resources. Returns a new bitmap that the caller ([io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner])
 * owns. Memory only.
 *
 * 一个 [CardRectifier]：用经典计算机视觉方法找到卡片轮廓，并把它透视变换为正向的
 * [outputWidth] × [outputHeight] 图像。不使用学习模型。
 *
 * 方法是常见的文档扫描流程（例如 A. Rosebrock，"How to Build a Kick-Ass Mobile Document Scanner in
 * Just 5 Minutes"，PyImageSearch，2014）：灰度 → 高斯模糊 → Canny 边缘（Canny，IEEE TPAMI 1986）→
 * 膨胀以闭合小缺口 → 轮廓（Suzuki 与 Abe，CVGIP 1985，`findContours`）→ 多边形近似（Douglas–Peucker，
 * `approxPolyDP`，ε 为周长的 2%）→ 选出最大的凸四边形，要求其面积至少为画面的 [minAreaFraction]，且边长
 * 比与 ISO/IEC 7810 ID-1（85.6 : 54）的偏差在 [aspectTolerance] 以内 → 排序角点 → 透视变换
 * （`warpPerspective`，双三次插值）。边缘在缩放到最宽 640 px 的副本上查找，足以找到卡片
 * 轮廓且速度快。
 *
 * 默认输出 856 × 540，即卡片上每毫米 10 px：最小的字（约 2.5–3 mm 高）约有 25–30 px，接近识别器 48 px
 * 的输入高度，检测输入也保持较小（864 × 544，见 [PpOcrEngine]）。
 *
 * 局限：卡片的四条边必须在画面内可见。若卡片铺满整个画面，就找不到轮廓，[rectify] 返回 null。各阈值
 * 只是初始值，需要在真机上调整。
 *
 * 约定：与 [CardRectifier] 相同。除参数外无状态；不持有原生资源。返回新的 bitmap，由调用方
 * （[io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner]）拥有。只在内存中处理。
 *
 * @param outputWidth width of the upright card in pixels. / 摆正后卡片的宽度（像素）。
 * @param outputHeight height of the upright card in pixels. / 摆正后卡片的高度（像素）。
 * @param minAreaFraction the smallest card area accepted, as a fraction of the frame. / 可接受的
 *   最小卡片面积，占画面的比例。
 * @param aspectTolerance the largest accepted relative deviation of the side ratio from ID-1. /
 *   边长比相对 ID-1 的最大允许偏差（相对值）。
 * @throws IllegalArgumentException if a parameter is out of range. / 参数超出范围时抛出。
 * @throws IllegalStateException if OpenCV's native library cannot be loaded. / 无法加载 OpenCV
 *   原生库时抛出。
 */
public class OpenCvCardRectifier(
    private val outputWidth: Int = DEFAULT_OUTPUT_WIDTH,
    private val outputHeight: Int = DEFAULT_OUTPUT_HEIGHT,
    minAreaFraction: Double = DEFAULT_MIN_AREA_FRACTION,
    aspectTolerance: Double = DEFAULT_ASPECT_TOLERANCE,
) : CardRectifier {
    private val finder = CardQuadFinder(minAreaFraction, aspectTolerance)

    init {
        require(outputWidth > 0 && outputHeight > 0) { "output size must be positive" }
        OpenCvNative.ensureLoaded()
    }

    /**
     * Finds the card in [frame] and returns it upright as a new `ARGB_8888` bitmap, with the
     * corners where it was found; null if no plausible card outline is found.
     *
     * 在 [frame] 中查找卡片，以新的 `ARGB_8888` bitmap 返回摆正后的卡片及其在帧中的角点；若找不到
     * 可信的卡片轮廓则返回 null。
     *
     * @param frame the camera frame; owned by the caller, read-only for this call. / 相机帧；归
     *   调用方所有，本次调用中只读。
     */
    override fun rectify(frame: Bitmap): RectifiedCard? {
        val bgr = bitmapToBgr(frame)
        val warped = Mat()
        val rgba = Mat()
        try {
            val corners = finder.find(bgr) ?: return null
            warpCard(bgr, corners, outputWidth, outputHeight, warped)
            Imgproc.cvtColor(warped, rgba, Imgproc.COLOR_BGR2RGBA)
            val card = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(rgba, card)
            } catch (e: Throwable) {
                // Not handed out yet, so it is still ours to recycle.
                // 尚未交出，仍归我们 recycle。
                card.recycle()
                throw e
            }
            val quad = corners.map { Point(it.x.toFloat(), it.y.toFloat()) }
            return RectifiedCard(card, Quad(quad[0], quad[1], quad[2], quad[3]))
        } finally {
            bgr.release()
            warped.release()
            rgba.release()
        }
    }

    /**
     * Defaults.
     *
     * 默认值。
     */
    public companion object {
        /**
         * 10 px per millimetre of an ID-1 card (85.6 mm).
         *
         * ID-1 卡片每毫米 10 px（85.6 mm）。
         */
        public const val DEFAULT_OUTPUT_WIDTH: Int = 856

        /**
         * 10 px per millimetre of an ID-1 card (54 mm).
         *
         * ID-1 卡片每毫米 10 px（54 mm）。
         */
        public const val DEFAULT_OUTPUT_HEIGHT: Int = 540

        /**
         * The card must cover at least 30 % of the frame (the app crops the frame to a card-sized
         * guide first).
         *
         * 卡片至少要覆盖画面的 30%（应用会先把画面裁剪到卡片大小的取景框）。
         */
        public const val DEFAULT_MIN_AREA_FRACTION: Double = 0.3

        /**
         * The side ratio may deviate by 20 % from 85.6 : 54, to allow for perspective.
         *
         * 边长比可以与 85.6 : 54 相差 20%，以容许透视变形。
         */
        public const val DEFAULT_ASPECT_TOLERANCE: Double = 0.2

        /**
         * Edges are searched on a copy at most this wide.
         *
         * 在最宽为此值的副本上查找边缘。
         */
        internal const val WORKING_WIDTH: Int = 640
    }
}

/**
 * Warps the quadrilateral [corners] (top-left, top-right, bottom-right, bottom-left) of [src] to
 * an upright [width] × [height] image in [dst], bicubic with replicated borders.
 *
 * 把 [src] 中的四边形 [corners]（左上、右上、右下、左下）透视变换为 [dst] 中正向的
 * [width] × [height] 图像，双三次插值，边界复制。
 */
internal fun warpCard(src: Mat, corners: List<Pt>, width: Int, height: Int, dst: Mat) {
    val from = MatOfPoint2f(*corners.map { CvPoint(it.x, it.y) }.toTypedArray())
    val to = MatOfPoint2f(
        CvPoint(0.0, 0.0),
        CvPoint(width.toDouble(), 0.0),
        CvPoint(width.toDouble(), height.toDouble()),
        CvPoint(0.0, height.toDouble()),
    )
    val transform = Imgproc.getPerspectiveTransform(from, to)
    try {
        Imgproc.warpPerspective(
            src, dst, transform, Size(width.toDouble(), height.toDouble()),
            Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE,
        )
    } finally {
        from.release()
        to.release()
        transform.release()
    }
}

/**
 * The outline search of [OpenCvCardRectifier], on a [Mat] so that it runs in JVM unit tests.
 * Stateless; the caller must have loaded OpenCV's native library.
 *
 * [OpenCvCardRectifier] 的轮廓查找，作用于 [Mat]，以便在 JVM 单元测试中运行。无状态；调用方必须已
 * 加载 OpenCV 原生库。
 */
internal class CardQuadFinder(
    private val minAreaFraction: Double,
    private val aspectTolerance: Double,
) {
    init {
        require(minAreaFraction in 0.0..1.0) { "minAreaFraction must be in 0..1" }
        require(aspectTolerance in 0.0..1.0) { "aspectTolerance must be in 0..1" }
    }

    /**
     * The card's corners in [bgr] (top-left, top-right, bottom-right, bottom-left), or null.
     *
     * 卡片在 [bgr] 中的角点（左上、右上、右下、左下）；找不到时为 null。
     *
     * @param bgr the frame, `CV_8UC3`. / 帧，`CV_8UC3`。
     */
    fun find(bgr: Mat): List<Pt>? {
        val scale = minOf(1.0, OpenCvCardRectifier.WORKING_WIDTH.toDouble() / bgr.cols())
        val small = Mat()
        val gray = Mat()
        val edges = Mat()
        val hierarchy = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val contours = ArrayList<MatOfPoint>()
        try {
            if (scale < 1.0) {
                Imgproc.resize(bgr, small, Size(), scale, scale, Imgproc.INTER_AREA)
            } else {
                bgr.copyTo(small)
            }
            Imgproc.cvtColor(small, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, edges, CANNY_LOW, CANNY_HIGH)
            Imgproc.dilate(edges, edges, kernel)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val minArea = minAreaFraction * small.rows() * small.cols()
            val candidates = contours
                .map { it to Imgproc.contourArea(it) }
                .filter { it.second >= minArea }
                .sortedByDescending { it.second }
            for ((contour, _) in candidates) {
                val quad = quadrilateral(contour) ?: continue
                if (Geometry.polygonArea(quad) < minArea) continue
                if (!hasCardAspect(quad)) continue
                return quad.map { Pt(it.x / scale, it.y / scale) }
            }
            return null
        } finally {
            small.release()
            gray.release()
            edges.release()
            hierarchy.release()
            kernel.release()
            contours.forEach { it.release() }
        }
    }

    /**
     * The contour approximated by a convex quadrilateral, corners ordered; null otherwise.
     *
     * 用凸四边形近似的轮廓，角点已排序；否则为 null。
     */
    private fun quadrilateral(contour: MatOfPoint): List<Pt>? {
        val curve = MatOfPoint2f(*contour.toArray())
        val approx = MatOfPoint2f()
        try {
            val perimeter = Imgproc.arcLength(curve, true)
            Imgproc.approxPolyDP(curve, approx, APPROX_EPSILON * perimeter, true)
            if (approx.rows() != 4) return null
            val points = approx.toArray()
            val asInt = MatOfPoint(*points)
            try {
                if (!Imgproc.isContourConvex(asInt)) return null
            } finally {
                asInt.release()
            }
            return Geometry.orderPointsClockwise(points.map { Pt(it.x, it.y) })
        } finally {
            curve.release()
            approx.release()
        }
    }

    /**
     * Whether the mean width over the mean height of [quad] is within the tolerance of ID-1.
     *
     * [quad] 的平均宽度与平均高度之比是否在 ID-1 的容差范围内。
     */
    private fun hasCardAspect(quad: List<Pt>): Boolean {
        val width = (Geometry.distance(quad[0], quad[1]) + Geometry.distance(quad[3], quad[2])) / 2
        val height = (Geometry.distance(quad[0], quad[3]) + Geometry.distance(quad[1], quad[2])) / 2
        if (height <= 0.0) return false
        return abs(width / height / ID1_ASPECT - 1.0) <= aspectTolerance
    }

    companion object {
        /**
         * ISO/IEC 7810 ID-1: 85.6 mm × 54 mm.
         *
         * ISO/IEC 7810 ID-1：85.6 mm × 54 mm。
         */
        const val ID1_ASPECT: Double = 85.6 / 54.0

        /**
         * Canny hysteresis thresholds on the blurred 8-bit grey image (common document-scanner
         * values; tune on real devices).
         *
         * 模糊后 8 位灰度图上的 Canny 滞后阈值（文档扫描中的常用值；需在真机上调整）。
         */
        const val CANNY_LOW: Double = 50.0

        /**
         * See [CANNY_LOW].
         *
         * 见 [CANNY_LOW]。
         */
        const val CANNY_HIGH: Double = 150.0

        /**
         * Douglas–Peucker tolerance as a fraction of the contour perimeter.
         *
         * Douglas–Peucker 容差，占轮廓周长的比例。
         */
        const val APPROX_EPSILON: Double = 0.02
    }
}
