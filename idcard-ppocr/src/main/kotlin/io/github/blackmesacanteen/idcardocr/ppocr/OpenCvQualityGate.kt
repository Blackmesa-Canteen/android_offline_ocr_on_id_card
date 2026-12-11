package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.FrameQuality
import io.github.blackmesacanteen.idcardocr.scanner.FrameQualityGate
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.imgproc.Imgproc

/**
 * A [FrameQualityGate] with three classical image measures on the upright card. No learned model.
 *
 * Checked in this order; the first failure rejects the frame with its hint:
 * 1. Too dark: the mean grey level (0..255) is below [minMeanLuminance] → [FrameHint.TOO_DARK].
 * 2. Glare: the share of pixels whose red, green and blue are all at least [glareLevel] (blown-out
 *    specular highlights are white) exceeds [maxGlareFraction] → [FrameHint.GLARE]. Measured over
 *    the whole card.
 * 3. Blur: the variance of the Laplacian of the grey image (Pech-Pacheco et al., "Diatom
 *    autofocusing in brightfield microscopy: a comparative study", ICPR 2000; among the better
 *    focus measures in Pertuz et al., Pattern Recognition 46(5), 2013) is below
 *    [minLaplacianVariance] → [FrameHint.HOLD_STILL].
 *
 * The sharpness reported in [FrameQuality.sharpness] (the frame's vote weight) is the Laplacian
 * variance divided by [sharpLaplacianVariance], clamped to 0..1.
 *
 * The sharpness defaults (reject below 25, full weight from 150; weight = variance / 150 in
 * between, so an accepted frame weighs at least about 0.17) come from a local evaluation
 * (`tools/eval`, limited evidence) on 856 × 540 cards: frames the pipeline misread had a median
 * Laplacian variance of 14, frames it read correctly 34. The absolute values depend on the
 * camera, its processing and the source scale, so they must be recalibrated on a device. The
 * dark and glare defaults are untuned starting values.
 *
 * Contract: as for [FrameQualityGate]. Stateless apart from its parameters; holds no native
 * resources. Memory only.
 *
 * 一个 [FrameQualityGate]：在摆正后的卡片上计算三个经典图像指标。不使用学习模型。
 *
 * 按以下顺序检查；第一个不通过的检查会以相应提示拒绝该帧：
 * 1. 过暗：平均灰度（0..255）低于 [minMeanLuminance] → [FrameHint.TOO_DARK]。
 * 2. 反光：红、绿、蓝都不低于 [glareLevel] 的像素（过曝的镜面高光是白色）所占比例超过
 *    [maxGlareFraction] → [FrameHint.GLARE]。在整张卡片上统计。
 * 3. 模糊：灰度图拉普拉斯响应的方差（Pech-Pacheco 等，"Diatom autofocusing in brightfield
 *    microscopy: a comparative study"，ICPR 2000；在 Pertuz 等，Pattern Recognition 46(5)，2013 的
 *    比较中属于较好的对焦指标）低于 [minLaplacianVariance] → [FrameHint.HOLD_STILL]。
 *
 * [FrameQuality.sharpness]（该帧的投票权重）为拉普拉斯方差除以 [sharpLaplacianVariance]，并限制在
 * 0..1。
 *
 * 清晰度默认值（低于 25 拒绝，150 起为满权重；其间权重 = 方差 / 150，因此被接受的帧权重至少约为
 * 0.17）来自在 856 × 540 卡片上的本地评估（`tools/eval`，证据有限）：流水线读错的帧拉普拉斯方差
 * 中位数为 14，读对的为 34。绝对值取决于相机、其图像处理和源图尺度，因此必须在设备上重新标定。
 * 过暗和反光的默认值是尚未调整的初始值。
 *
 * 约定：与 [FrameQualityGate] 相同。除参数外无状态；不持有原生资源。只在内存中处理。
 *
 * @param minMeanLuminance minimum mean grey level, 0..255; default 50. / 最低平均灰度，0..255；
 *   默认 50。
 * @param glareLevel a pixel counts as glare if all its colour channels are at least this, 0..255;
 *   default 250. / 像素的所有颜色通道都不低于此值时计为反光，0..255；默认 250。
 * @param maxGlareFraction largest accepted share of glare pixels, 0..1; default 0.02 (2 % of an
 *   856 × 540 card is a patch of roughly 96 × 96 px, enough to hide several characters). / 可接受的
 *   反光像素最大比例，0..1；默认 0.02（856 × 540 卡片的 2% 约为 96 × 96 px 的一块区域，足以遮住
 *   几个字）。
 * @param minLaplacianVariance frames below this are rejected as blurred; default 25. / 低于此值的帧
 *   被判为模糊而拒绝；默认 25。
 * @param sharpLaplacianVariance frames at or above this count as a full vote; default 150. / 达到或
 *   超过此值的帧计为一整票；默认 150。
 * @throws IllegalArgumentException if a parameter is out of range. / 参数超出范围时抛出。
 * @throws IllegalStateException if OpenCV's native library cannot be loaded. / 无法加载 OpenCV
 *   原生库时抛出。
 */
public class OpenCvQualityGate(
    minMeanLuminance: Double = DEFAULT_MIN_MEAN_LUMINANCE,
    glareLevel: Int = DEFAULT_GLARE_LEVEL,
    maxGlareFraction: Double = DEFAULT_MAX_GLARE_FRACTION,
    minLaplacianVariance: Double = DEFAULT_MIN_LAPLACIAN_VARIANCE,
    sharpLaplacianVariance: Double = DEFAULT_SHARP_LAPLACIAN_VARIANCE,
) : FrameQualityGate {
    private val thresholds = QualityThresholds(
        minMeanLuminance, glareLevel, maxGlareFraction, minLaplacianVariance, sharpLaplacianVariance,
    )

    init {
        OpenCvNative.ensureLoaded()
    }

    /**
     * Measures [card] and judges it as described in the class documentation.
     *
     * 按类说明测量并评判 [card]。
     *
     * @param card the upright card; read-only for this call. / 摆正后的卡片；本次调用中只读。
     */
    override fun check(card: Bitmap): FrameQuality {
        val bgr = bitmapToBgr(card)
        try {
            return thresholds.judge(QualityMeasures.of(bgr, thresholds.glareLevel))
        } finally {
            bgr.release()
        }
    }

    /**
     * Defaults; starting values that need tuning on real devices. Internal: a public `const val`
     * would be copied into the caller's bytecode, so a later change of a default would not reach
     * code compiled against this version.
     *
     * 默认值；只是初始值，需要在真机上调整。设为 internal：公开的 `const val` 会被复制进调用方的
     * 字节码，以后修改默认值时，按本版本编译的代码将得不到新值。
     */
    internal companion object {
        /**
         * Mean grey level below which the card is too dark to read.
         *
         * 平均灰度低于此值时，卡片太暗而无法识别。
         */
        internal const val DEFAULT_MIN_MEAN_LUMINANCE: Double = 50.0

        /**
         * All three channels at or above this count as blown out.
         *
         * 三个通道都达到或超过此值时视为过曝。
         */
        internal const val DEFAULT_GLARE_LEVEL: Int = 250

        /**
         * 2 % of an 856 × 540 card is about 9,200 px, a patch of roughly 96 × 96 px, enough to
         * hide several characters.
         *
         * 856 × 540 卡片的 2% 约为 9,200 px，约 96 × 96 px 的一块区域，足以遮住几个字。
         */
        internal const val DEFAULT_MAX_GLARE_FRACTION: Double = 0.02

        /**
         * Laplacian variance below which a frame is rejected as blurred. Local evaluation
         * (`tools/eval`, limited evidence): a cut near 30 kept 70 % of frames with 96 % of the
         * accepted ones read correctly; 25 is slightly more permissive. Recalibrate on a device.
         *
         * 拉普拉斯方差低于此值时，帧被判为模糊而拒绝。本地评估（`tools/eval`，证据有限）：阈值取 30
         * 左右时保留 70% 的帧，其中 96% 读对；25 略为宽松。需在设备上重新标定。
         */
        internal const val DEFAULT_MIN_LAPLACIAN_VARIANCE: Double = 25.0

        /**
         * Laplacian variance from which a frame counts as a full vote (local evaluation,
         * `tools/eval`, limited evidence; recalibrate on a device).
         *
         * 拉普拉斯方差达到此值时，该帧计为一整票（本地评估，`tools/eval`，证据有限；需在设备上重新
         * 标定）。
         */
        internal const val DEFAULT_SHARP_LAPLACIAN_VARIANCE: Double = 150.0
    }
}

/**
 * The thresholds of [OpenCvQualityGate] and the pure decision rule, separate from the OpenCV
 * measurement so that it can be unit tested. Immutable.
 *
 * [OpenCvQualityGate] 的阈值和纯判定规则，与 OpenCV 测量分开，以便单元测试。不可变。
 */
internal data class QualityThresholds(
    val minMeanLuminance: Double,
    val glareLevel: Int,
    val maxGlareFraction: Double,
    val minLaplacianVariance: Double,
    val sharpLaplacianVariance: Double,
) {
    init {
        require(minMeanLuminance in 0.0..255.0) { "minMeanLuminance must be in 0..255" }
        require(glareLevel in 0..255) { "glareLevel must be in 0..255" }
        require(maxGlareFraction in 0.0..1.0) { "maxGlareFraction must be in 0..1" }
        require(minLaplacianVariance >= 0.0) { "minLaplacianVariance must not be negative" }
        require(sharpLaplacianVariance > 0.0) { "sharpLaplacianVariance must be positive" }
    }

    /**
     * The verdict for [measures]: dark, then glare, then blur.
     *
     * 对 [measures] 的判定：依次检查过暗、反光、模糊。
     */
    fun judge(measures: QualityMeasures): FrameQuality {
        val sharpness = (measures.laplacianVariance / sharpLaplacianVariance).coerceIn(0.0, 1.0)
        val hint = when {
            measures.meanLuminance < minMeanLuminance -> FrameHint.TOO_DARK
            measures.glareFraction > maxGlareFraction -> FrameHint.GLARE
            measures.laplacianVariance < minLaplacianVariance -> FrameHint.HOLD_STILL
            else -> FrameHint.NONE
        }
        return FrameQuality(accepted = hint == FrameHint.NONE, sharpness = sharpness, hint = hint)
    }
}

/**
 * The raw measures of one card image. Immutable.
 *
 * 一张卡片图像的原始测量值。不可变。
 *
 * @property meanLuminance mean grey level, 0..255. / 平均灰度，0..255。
 * @property glareFraction share of pixels with every channel at or above the glare level. / 所有
 *   通道都不低于反光阈值的像素比例。
 * @property laplacianVariance variance of the 3 × 3 Laplacian of the grey image. / 灰度图 3 × 3
 *   拉普拉斯响应的方差。
 */
internal data class QualityMeasures(
    val meanLuminance: Double,
    val glareFraction: Double,
    val laplacianVariance: Double,
) {
    companion object {
        /**
         * Measures [bgr] (`CV_8UC3`). The caller must have loaded OpenCV's native library.
         *
         * 测量 [bgr]（`CV_8UC3`）。调用方必须已加载 OpenCV 原生库。
         */
        fun of(bgr: Mat, glareLevel: Int): QualityMeasures {
            val gray = Mat()
            val laplacian = Mat()
            val mean = MatOfDouble()
            val stddev = MatOfDouble()
            val channels = ArrayList<Mat>(3)
            val minChannel = Mat()
            val glare = Mat()
            try {
                Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)
                val meanLuminance = Core.mean(gray).`val`[0]

                // ksize 1: the 3 × 3 kernel [0 1 0; 1 −4 1; 0 1 0] of Pech-Pacheco et al.
                // ksize 1：即 Pech-Pacheco 等使用的 3 × 3 核 [0 1 0; 1 −4 1; 0 1 0]。
                Imgproc.Laplacian(gray, laplacian, CvType.CV_64F)
                Core.meanStdDev(laplacian, mean, stddev)
                val sigma = stddev.toArray()[0]

                Core.split(bgr, channels)
                Core.min(channels[0], channels[1], minChannel)
                Core.min(minChannel, channels[2], minChannel)
                Imgproc.threshold(minChannel, glare, glareLevel - 0.5, 255.0, Imgproc.THRESH_BINARY)
                val glareFraction = Core.countNonZero(glare).toDouble() / (bgr.rows().toDouble() * bgr.cols())

                return QualityMeasures(meanLuminance, glareFraction, sigma * sigma)
            } finally {
                gray.release()
                laplacian.release()
                mean.release()
                stddev.release()
                channels.forEach { it.release() }
                minChannel.release()
                glare.release()
            }
        }
    }
}
