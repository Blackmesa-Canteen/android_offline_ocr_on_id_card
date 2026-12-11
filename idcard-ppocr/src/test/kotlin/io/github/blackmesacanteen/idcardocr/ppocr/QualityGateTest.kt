package io.github.blackmesacanteen.idcardocr.ppocr

import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * The quality measures on generated images (bars on a grey background, blurred copies, a
 * saturated patch, a dark copy) and the decision rule.
 *
 * 在生成的图像（灰色背景上的条纹、模糊副本、饱和色块、变暗副本）上测试质量指标及判定规则。
 */
class QualityGateTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun loadOpenCv() = JvmOpenCv.load()
    }

    private val defaults = QualityThresholds(
        OpenCvQualityGate.DEFAULT_MIN_MEAN_LUMINANCE,
        OpenCvQualityGate.DEFAULT_GLARE_LEVEL,
        OpenCvQualityGate.DEFAULT_MAX_GLARE_FRACTION,
        OpenCvQualityGate.DEFAULT_MIN_LAPLACIAN_VARIANCE,
        OpenCvQualityGate.DEFAULT_SHARP_LAPLACIAN_VARIANCE,
    )

    /**
     * 856 × 540, light grey with rows of small dark bars (a stand-in for print).
     *
     * 856 × 540，浅灰底上有多行深色小条块（代替印刷文字）。
     */
    private fun pattern(): Mat {
        val image = Mat(540, 856, CvType.CV_8UC3, Scalar(200.0, 205.0, 210.0))
        for (row in 0 until 6) {
            for (col in 0 until 20) {
                val x = 60.0 + col * 30
                val y = 60.0 + row * 70
                Imgproc.rectangle(image, Point(x, y), Point(x + 18, y + 28), Scalar(30.0, 30.0, 30.0), -1)
                Imgproc.rectangle(image, Point(x + 6, y + 8), Point(x + 12, y + 20), Scalar(200.0, 205.0, 210.0), -1)
            }
        }
        return image
    }

    private fun measure(image: Mat) = QualityMeasures.of(image, defaults.glareLevel)

    @Test
    fun `sharp pattern is accepted at full weight`() {
        val image = pattern()
        val m = measure(image)
        val quality = defaults.judge(m)
        println("sharp: $m")
        assertTrue(quality.accepted)
        assertEquals(1.0, quality.sharpness, 0.0)
        image.release()
    }

    @Test
    fun `blur lowers the Laplacian variance and is rejected`() {
        val image = pattern()
        val sharp = measure(image).laplacianVariance
        val blurred = Mat()
        Imgproc.GaussianBlur(image, blurred, Size(0.0, 0.0), 6.0)
        val m = measure(blurred)
        println("blurred: $m")
        assertTrue(m.laplacianVariance < sharp / 10)
        val quality = defaults.judge(m)
        assertFalse(quality.accepted)
        assertEquals(FrameHint.HOLD_STILL, quality.hint)
        image.release()
        blurred.release()
    }

    @Test
    fun `saturated patch is glare`() {
        val image = pattern()
        // 120 x 120 = 14,400 px, 3.1 % of the card. / 120 x 120 = 14,400 px，占卡片的 3.1%。
        Imgproc.rectangle(image, Point(600.0, 300.0), Point(719.0, 419.0), Scalar(255.0, 253.0, 251.0), -1)
        val m = measure(image)
        assertEquals(14_400.0 / (856 * 540), m.glareFraction, 1e-9)
        assertEquals(FrameHint.GLARE, defaults.judge(m).hint)
        image.release()
    }

    @Test
    fun `dark image is too dark`() {
        val image = pattern()
        val dark = Mat()
        image.convertTo(dark, -1, 0.2, 0.0)
        val m = measure(dark)
        assertTrue(m.meanLuminance < 50)
        assertEquals(FrameHint.TOO_DARK, defaults.judge(m).hint)
        image.release()
        dark.release()
    }

    @Test
    fun `sharpness weight scales between the thresholds`() {
        val q = defaults.judge(QualityMeasures(meanLuminance = 150.0, glareFraction = 0.0, laplacianVariance = 125.0))
        assertTrue(q.accepted)
        assertEquals(0.5, q.sharpness, 1e-9)
    }

    @Test
    fun `dark wins over glare and blur`() {
        val q = defaults.judge(QualityMeasures(meanLuminance = 10.0, glareFraction = 0.5, laplacianVariance = 1.0))
        assertEquals(FrameHint.TOO_DARK, q.hint)
    }
}
