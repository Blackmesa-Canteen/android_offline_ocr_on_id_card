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
        OpenCvCardRectifier.DEFAULT_ASPECT_TOLERANCE,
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
        // 400 x 252, about 10 % of the frame. / 400 x 252，约占画面的 10%。
        drawQuad(image, listOf(Pt(400.0, 250.0), Pt(800.0, 250.0), Pt(800.0, 502.0), Pt(400.0, 502.0)))
        assertNull(finder.find(image))
        image.release()
    }
}
