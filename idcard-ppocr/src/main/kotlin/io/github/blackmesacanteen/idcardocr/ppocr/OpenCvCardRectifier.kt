package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.geometry.Point
import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.scanner.CardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.RectifiedCard
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point as CvPoint
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * A [CardRectifier] that finds the card's outline with classical computer vision and warps it to
 * an upright [outputWidth] × [outputHeight] image. No learned model.
 *
 * The method is the usual document-scanner pipeline (for example A. Rosebrock, "How to Build a
 * Kick-Ass Mobile Document Scanner in Just 5 Minutes", PyImageSearch, 2014): grey scale →
 * 5 × 5 Gaussian blur → Canny edges (50/150; Canny, IEEE TPAMI 1986) → one 3 × 3 dilation to
 * close small gaps → outer contours (Suzuki and Abe, CVGIP 1985, `findContours`) → their convex
 * hulls, largest first → polygon approximation of the hull (Douglas–Peucker, `approxPolyDP` with
 * ε = 2 % of the perimeter) → the first convex quadrilateral whose area is at least
 * [minAreaFraction] of the frame and whose long side over short side is within
 * [minAspect]..[maxAspect] (ISO/IEC 7810 ID-1 is 85.6 : 54 ≈ 1.59) → corners ordered with the
 * long side as the width → perspective warp (`warpPerspective`, bicubic). Edges are searched on a
 * copy whose longer side is at most 960 px.
 *
 * The convex hull matters on light backgrounds: a light card on a light table gives a broken
 * outline whose own contour area is tiny, so ranking by contour area picks something else, while
 * its hull is still the card. Ordering the corners by angle around their centre, long side
 * first, keeps in-plane rotation of any angle below 90° correct. These parameters come from a
 * local evaluation (`tools/eval`, limited evidence: one fictional card, synthetic capture
 * variants): hull ranking raised the share of frames where the card was found from 60 % to
 * 68 %; it is found on 83–91 % of dark backgrounds but only 34–39 % of light ones, so the app
 * falls back to the unrectified frame
 * ([io.github.blackmesacanteen.idcardocr.scanner.FallbackCardRectifier]).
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
 * Just 5 Minutes"，PyImageSearch，2014）：灰度 → 5 × 5 高斯模糊 → Canny 边缘（50/150；Canny，
 * IEEE TPAMI 1986）→ 一次 3 × 3 膨胀以闭合小缺口 → 外轮廓（Suzuki 与 Abe，CVGIP 1985，
 * `findContours`）→ 取其凸包，按面积从大到小 → 对凸包做多边形近似（Douglas–Peucker，`approxPolyDP`，
 * ε 为周长的 2%）→ 选出第一个凸四边形，要求其面积至少为画面的 [minAreaFraction]，且长边与短边之比在
 * [minAspect]..[maxAspect] 之内（ISO/IEC 7810 ID-1 为 85.6 : 54 ≈ 1.59）→ 以长边为宽排序角点 →
 * 透视变换（`warpPerspective`，双三次插值）。边缘在长边最多 960 px 的副本上查找。
 *
 * 凸包对浅色背景很重要：浅色卡片放在浅色桌面上时轮廓会断开，其自身的轮廓面积很小，按轮廓面积排序会
 * 选中别的东西，而它的凸包仍然是卡片。按角点绕中心的角度排序并以长边为宽，可以正确处理小于 90° 的
 * 任意平面内旋转。这些参数来自本地评估（`tools/eval`，证据有限：一张虚构卡片及合成的拍摄变体）：按
 * 凸包排序使找到卡片的帧比例从 60% 提高到 68%；深色背景上能找到 83–91%，浅色背景上只有 34–39%，
 * 因此应用在找不到时退回到未矫正的帧
 * （[io.github.blackmesacanteen.idcardocr.scanner.FallbackCardRectifier]）。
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
 * @param outputWidth width of the upright card in pixels; default 856. / 摆正后卡片的宽度（像素）；
 *   默认 856。
 * @param outputHeight height of the upright card in pixels; default 540. / 摆正后卡片的高度
 *   （像素）；默认 540。
 * @param minAreaFraction the smallest card area accepted, as a fraction of the frame; default
 *   0.05. / 可接受的最小卡片面积，占画面的比例；默认 0.05。
 * @param minAspect the smallest accepted long side over short side; default 1.25. / 可接受的长边
 *   与短边之比的最小值；默认 1.25。
 * @param maxAspect the largest accepted long side over short side; default 2.0. / 可接受的长边
 *   与短边之比的最大值；默认 2.0。
 * @throws IllegalArgumentException if a parameter is out of range. / 参数超出范围时抛出。
 * @throws IllegalStateException if OpenCV's native library cannot be loaded. / 无法加载 OpenCV
 *   原生库时抛出。
 */
public class OpenCvCardRectifier(
    private val outputWidth: Int = DEFAULT_OUTPUT_WIDTH,
    private val outputHeight: Int = DEFAULT_OUTPUT_HEIGHT,
    minAreaFraction: Double = DEFAULT_MIN_AREA_FRACTION,
    minAspect: Double = DEFAULT_MIN_ASPECT,
    maxAspect: Double = DEFAULT_MAX_ASPECT,
) : CardRectifier {
    private val finder = CardQuadFinder(minAreaFraction, minAspect, maxAspect)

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
     * Defaults. Internal: a public `const val` would be copied into the caller's bytecode, so a
     * later change of a default would not reach code compiled against this version.
     *
     * 默认值。设为 internal：公开的 `const val` 会被复制进调用方的字节码，以后修改默认值时，按本
     * 版本编译的代码将得不到新值。
     */
    internal companion object {
        /**
         * 10 px per millimetre of an ID-1 card (85.6 mm).
         *
         * ID-1 卡片每毫米 10 px（85.6 mm）。
         */
        internal const val DEFAULT_OUTPUT_WIDTH: Int = 856

        /**
         * 10 px per millimetre of an ID-1 card (54 mm).
         *
         * ID-1 卡片每毫米 10 px（54 mm）。
         */
        internal const val DEFAULT_OUTPUT_HEIGHT: Int = 540

        /**
         * The card must cover at least 5 % of the frame (local evaluation, `tools/eval`, limited
         * evidence; it keeps small or distant cards, which the quality gate then judges).
         *
         * 卡片至少要覆盖画面的 5%（本地评估，`tools/eval`，证据有限；保留较小或较远的卡片，再由质量门
         * 判断）。
         */
        internal const val DEFAULT_MIN_AREA_FRACTION: Double = 0.05

        /**
         * Smallest long side over short side; ID-1 is about 1.59 and perspective changes the
         * ratio (local evaluation, `tools/eval`, limited evidence).
         *
         * 长边与短边之比的最小值；ID-1 约为 1.59，透视会改变该比值（本地评估，`tools/eval`，证据
         * 有限）。
         */
        internal const val DEFAULT_MIN_ASPECT: Double = 1.25

        /**
         * Largest long side over short side (local evaluation, `tools/eval`, limited evidence).
         *
         * 长边与短边之比的最大值（本地评估，`tools/eval`，证据有限）。
         */
        internal const val DEFAULT_MAX_ASPECT: Double = 2.0

        /**
         * Edges are searched on a copy whose longer side is at most this.
         *
         * 在长边不超过此值的副本上查找边缘。
         */
        internal const val WORKING_LONG_SIDE: Int = 960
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
    private val minAspect: Double,
    private val maxAspect: Double,
) {
    init {
        require(minAreaFraction in 0.0..1.0) { "minAreaFraction must be in 0..1" }
        require(minAspect >= 1.0 && maxAspect >= minAspect) { "need 1 <= minAspect <= maxAspect" }
    }

    /**
     * The card's corners in [bgr] (top-left, top-right, bottom-right, bottom-left), or null.
     *
     * 卡片在 [bgr] 中的角点（左上、右上、右下、左下）；找不到时为 null。
     *
     * @param bgr the frame, `CV_8UC3`. / 帧，`CV_8UC3`。
     */
    fun find(bgr: Mat): List<Pt>? {
        val scale = minOf(1.0, OpenCvCardRectifier.WORKING_LONG_SIDE.toDouble() / maxOf(bgr.cols(), bgr.rows()))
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
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val minArea = minAreaFraction * small.rows() * small.cols()
            // Rank by convex-hull area: a broken outline (light card on a light background) has
            // a tiny contour area but a card-sized hull. Only the largest few are examined.
            // 按凸包面积排序：断开的轮廓（浅色背景上的浅色卡片）轮廓面积很小，但凸包与卡片一样大。
            // 只检查最大的几个。
            val hulls = contours.map { convexHull(it) }
            try {
                val candidates = hulls
                    .map { it to Imgproc.contourArea(it) }
                    .sortedByDescending { it.second }
                    .take(MAX_CANDIDATES)
                for ((hull, area) in candidates) {
                    if (area < minArea) break
                    val quad = quadrilateral(hull) ?: continue
                    val aspect = Geometry.longOverShortSide(quad)
                    if (aspect < minAspect || aspect > maxAspect) continue
                    return quad.map { Pt(it.x / scale, it.y / scale) }
                }
                return null
            } finally {
                hulls.forEach { it.release() }
            }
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
     * The convex hull of [contour], as a new [MatOfPoint] the caller releases.
     *
     * [contour] 的凸包，以新的 [MatOfPoint] 返回，由调用方释放。
     */
    private fun convexHull(contour: MatOfPoint): MatOfPoint {
        val indices = MatOfInt()
        try {
            Imgproc.convexHull(contour, indices)
            val points = contour.toArray()
            return MatOfPoint(*indices.toArray().map { points[it] }.toTypedArray())
        } finally {
            indices.release()
        }
    }

    /**
     * The polygon approximated by a convex quadrilateral, corners ordered long side first;
     * null otherwise.
     *
     * 用凸四边形近似的多边形，角点按长边优先排序；否则为 null。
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
            return Geometry.orderQuadLongSideFirst(points.map { Pt(it.x, it.y) })
        } finally {
            curve.release()
            approx.release()
        }
    }

    companion object {
        /**
         * How many of the largest hulls are examined (as in the evaluation).
         *
         * 检查最大的几个凸包（与评估相同）。
         */
        const val MAX_CANDIDATES: Int = 5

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
