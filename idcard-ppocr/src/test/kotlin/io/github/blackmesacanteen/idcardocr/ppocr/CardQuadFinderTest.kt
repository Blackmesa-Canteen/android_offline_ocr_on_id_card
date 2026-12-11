package io.github.blackmesacanteen.idcardocr.ppocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * [CardQuadFinder] and [warpCard] on generated images: a light quadrilateral with dark bars on it
 * (a plain geometric shape, not a card image) in perspective on a noisy background.
 *
 * 在生成的图像上测试 [CardQuadFinder] 和 [warpCard]：噪声背景上一个带深色条纹、呈透视变形的浅色
 * 四边形（普通几何图形，不是卡片图像）。
 */
class CardQuadFinderTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun loadOpenCv() {
            JvmOpenCv.load()
            Core.setRNGSeed(7)
        }
    }

    private val finder = CardQuadFinder(
        OpenCvCardRectifier.DEFAULT_MIN_AREA_FRACTION,
        OpenCvCardRectifier.DEFAULT_MIN_ASPECT,
        OpenCvCardRectifier.DEFAULT_MAX_ASPECT,
    )

    private fun noisyBackground(width: Int = 1280, height: Int = 800): Mat {
        val mat = Mat(height, width, CvType.CV_8UC3)
        Core.randu(mat, 30.0, 90.0)
        return mat
    }

    private fun drawQuad(image: Mat, corners: List<Pt>) {
        val polygon = MatOfPoint(*corners.map { Point(it.x, it.y) }.toTypedArray())
        Imgproc.fillPoly(image, listOf(polygon), Scalar(205.0, 210.0, 215.0))
        polygon.release()
        // Dark bars well inside the shape, like lines of print.
        // 远离边缘的内部深色条纹，类似印刷文字行。
        val left = corners.maxOf { minOf(corners[0].x, corners[3].x) } + 0.15 * (corners[1].x - corners[0].x)
        val width = 0.45 * (corners[1].x - corners[0].x)
        val top = maxOf(corners[0].y, corners[1].y)
        val height = minOf(corners[2].y, corners[3].y) - top
        for (i in 1..4) {
            val y = top + i * height / 5.5
            Imgproc.rectangle(image, Point(left, y), Point(left + width, y + height / 20), Scalar(40.0, 40.0, 40.0), -1)
        }
    }

    @Test
    fun `finds a card-shaped quadrilateral in perspective`() {
        val image = noisyBackground()
        val truth = listOf(Pt(200.0, 150.0), Pt(1080.0, 180.0), Pt(1050.0, 700.0), Pt(230.0, 660.0))
        drawQuad(image, truth)
        val found = finder.find(image)
        assertNotNull(found)
        found!!.zip(truth).forEach { (f, t) ->
            assertTrue("corner $f too far from $t", Geometry.distance(f, t) <= 6.0)
        }
        val warped = Mat()
        warpCard(image, found, 856, 540, warped)
        assertEquals(856, warped.cols())
        assertEquals(540, warped.rows())
        image.release()
        warped.release()
    }

    @Test
    fun `no card in plain noise`() {
        val image = noisyBackground()
        assertNull(finder.find(image))
        image.release()
    }

    @Test
    fun `rejects a square`() {
        val image = noisyBackground()
        drawQuad(image, listOf(Pt(300.0, 50.0), Pt(1000.0, 50.0), Pt(1000.0, 750.0), Pt(300.0, 750.0)))
        assertNull(finder.find(image))
        image.release()
    }

    @Test
    fun `rejects a card that is too small`() {
        val image = noisyBackground()
        // 200 x 126, about 2.5 % of the frame (the minimum is 5 %).
        // 200 x 126，约占画面的 2.5%（最小为 5%）。
        drawQuad(image, listOf(Pt(500.0, 300.0), Pt(700.0, 300.0), Pt(700.0, 426.0), Pt(500.0, 426.0)))
        assertNull(finder.find(image))
        image.release()
    }

    @Test
    fun `finds a card rotated by 35 degrees with the long side as width`() {
        val image = noisyBackground()
        // A 600 x 378 card (ID-1 ratio) centred at (640, 400), rotated 35° clockwise.
        // 一张 600 x 378（ID-1 比例）的卡片，中心在 (640, 400)，顺时针旋转 35°。
        val angle = Math.toRadians(35.0)
        val (c, s) = kotlin.math.cos(angle) to kotlin.math.sin(angle)
        val truth = listOf(-300.0 to -189.0, 300.0 to -189.0, 300.0 to 189.0, -300.0 to 189.0).map { (x, y) ->
            Pt(640 + x * c - y * s, 400 + x * s + y * c)
        }
        val polygon = MatOfPoint(*truth.map { Point(it.x, it.y) }.toTypedArray())
        Imgproc.fillPoly(image, listOf(polygon), Scalar(205.0, 210.0, 215.0))
        polygon.release()
        val found = finder.find(image)
        assertNotNull(found)
        found!!.zip(truth).forEach { (f, t) ->
            assertTrue("corner $f too far from $t", Geometry.distance(f, t) <= 8.0)
        }
        image.release()
    }

    @Test
    fun `finds a card with notches in its outline through its convex hull`() {
        // Light background; two notches of background colour cut into the card's edge, so the
        // outline is not a quadrilateral but its convex hull is.
        // 浅色背景；两处背景色的缺口切入卡片边缘，因此轮廓不是四边形，但其凸包是。
        val image = Mat(800, 1280, CvType.CV_8UC3, Scalar(225.0, 225.0, 225.0))
        val truth = listOf(Pt(240.0, 150.0), Pt(1040.0, 150.0), Pt(1040.0, 654.0), Pt(240.0, 654.0))
        val polygon = MatOfPoint(*truth.map { Point(it.x, it.y) }.toTypedArray())
        Imgproc.fillPoly(image, listOf(polygon), Scalar(160.0, 160.0, 160.0))
        polygon.release()
        // Notches: background colour over parts of the top and right edges.
        // 缺口：用背景色覆盖上边和右边的一部分。
        Imgproc.rectangle(image, Point(500.0, 140.0), Point(700.0, 200.0), Scalar(225.0, 225.0, 225.0), -1)
        Imgproc.rectangle(image, Point(990.0, 300.0), Point(1050.0, 450.0), Scalar(225.0, 225.0, 225.0), -1)
        val found = finder.find(image)
        assertNotNull(found)
        found!!.zip(truth).forEach { (f, t) ->
            assertTrue("corner $f too far from $t", Geometry.distance(f, t) <= 8.0)
        }
        image.release()
    }
}
