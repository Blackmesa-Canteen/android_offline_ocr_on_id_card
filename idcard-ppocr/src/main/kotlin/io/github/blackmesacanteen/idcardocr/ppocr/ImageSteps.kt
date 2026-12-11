package io.github.blackmesacanteen.idcardocr.ppocr

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * The OpenCV image steps of the PaddleOCR pipeline (pre-processing and line crops). Stateless;
 * the caller must have loaded OpenCV's native library. Every returned [Mat] belongs to the caller.
 *
 * PaddleOCR 流水线中的 OpenCV 图像步骤（预处理和行裁剪）。无状态；调用方必须已加载 OpenCV 原生库。
 * 返回的每个 [Mat] 都归调用方所有。
 */
internal object ImageSteps {
    /**
     * ImageNet mean, applied to the channels in BGR order as PaddleOCR does.
     *
     * ImageNet 均值，与 PaddleOCR 一样按 BGR 通道顺序使用。
     */
    private val DET_MEAN = doubleArrayOf(0.485, 0.456, 0.406)

    /**
     * ImageNet standard deviation, BGR channel order as in PaddleOCR.
     *
     * ImageNet 标准差，与 PaddleOCR 一样按 BGR 通道顺序。
     */
    private val DET_STD = doubleArrayOf(0.229, 0.224, 0.225)

    /**
     * Detection pre-processing: `DetResizeForTest` then `NormalizeImage` and `ToCHWImage` from
     * PaddleOCR v3.8.0 `ppocr/data/imaug/operators.py`, as configured in
     * `tools/infer/predict_det.py` (`TextDetector.__init__`): resize with `cv2.resize` (bilinear)
     * to [Geometry.detInputSize], then `(x / 255 − mean) / std` per BGR channel, laid out as NCHW.
     * Images whose sides sum to less than 64 are first zero-padded to at least 32 × 32
     * (`image_padding`, PaddleX `DetResizeForTest.resize`).
     *
     * 检测预处理：依次执行 PaddleOCR v3.8.0 `ppocr/data/imaug/operators.py` 中的 `DetResizeForTest`、
     * `NormalizeImage` 和 `ToCHWImage`，配置与 `tools/infer/predict_det.py`（`TextDetector.__init__`）
     * 相同：用 `cv2.resize`（双线性）缩放到 [Geometry.detInputSize]，再对每个 BGR 通道计算
     * `(x / 255 − mean) / std`，按 NCHW 排列。两边之和小于 64 的图像先补零到至少 32 × 32
     * （`image_padding`，PaddleX `DetResizeForTest.resize`）。
     *
     * @param bgr the image, `CV_8UC3` BGR. / 图像，`CV_8UC3` BGR。
     * @return the NCHW tensor data and its height and width. / NCHW 张量数据及其高和宽。
     */
    fun detInput(
        bgr: Mat,
        limitSideLen: Int,
        limitType: Geometry.LimitType,
    ): Triple<FloatArray, Int, Int> {
        var source = bgr
        var padded: Mat? = null
        if (bgr.rows() + bgr.cols() < 64) {
            padded = Mat.zeros(maxOf(32, bgr.rows()), maxOf(32, bgr.cols()), CvType.CV_8UC3)
            val region = padded.submat(0, bgr.rows(), 0, bgr.cols())
            bgr.copyTo(region)
            region.release()
            source = padded
        }
        val (h, w) = Geometry.detInputSize(source.rows(), source.cols(), limitSideLen, limitType)
        val resized = Mat()
        val floats = Mat()
        try {
            if (h == source.rows() && w == source.cols()) {
                source.copyTo(resized)
            } else {
                Imgproc.resize(source, resized, Size(w.toDouble(), h.toDouble()))
            }
            // img.astype('float32') * scale, then (- mean) / std, in float32 as NumPy does.
            // img.astype('float32') * scale，再 (- mean) / std，与 NumPy 一样使用 float32。
            resized.convertTo(floats, CvType.CV_32FC3, 1.0 / 255.0)
            val hwc = FloatArray(h * w * 3)
            floats.get(0, 0, hwc)
            val chw = FloatArray(3 * h * w)
            val plane = h * w
            for (c in 0 until 3) {
                val mean = DET_MEAN[c].toFloat()
                val std = DET_STD[c].toFloat()
                val base = c * plane
                for (i in 0 until plane) {
                    chw[base + i] = (hwc[i * 3 + c] - mean) / std
                }
            }
            return Triple(chw, h, w)
        } finally {
            resized.release()
            floats.release()
            padded?.release()
        }
    }

    /**
     * `get_rotate_crop_image` from PaddleOCR v3.8.0 `tools/infer/utility.py` (identical in PaddleX
     * v3.8.0 `paddlex/inference/pipelines/components/common/crop_image_regions.py`): warp the
     * quadrilateral to an upright rectangle whose sides are the longer of each pair of opposite
     * edges (truncated to int), with `cv2.getPerspectiveTransform` and `cv2.warpPerspective`
     * (`INTER_CUBIC`, `BORDER_REPLICATE`); if the result is at least 1.5 times as tall as wide,
     * rotate it 90° counter-clockwise (`np.rot90`).
     *
     * PaddleOCR v3.8.0 `tools/infer/utility.py` 中的 `get_rotate_crop_image`（与 PaddleX v3.8.0
     * `paddlex/inference/pipelines/components/common/crop_image_regions.py` 中相同）：用
     * `cv2.getPerspectiveTransform` 和 `cv2.warpPerspective`（`INTER_CUBIC`、`BORDER_REPLICATE`）把
     * 四边形变换为正向矩形，矩形各边取每对对边中较长者（截断为整数）；若结果的高至少为宽的 1.5 倍，
     * 则逆时针旋转 90°（`np.rot90`）。
     *
     * @param box corners top-left, top-right, bottom-right, bottom-left. / 角点，依次为左上、右上、
     *   右下、左下。
     * @return the crop, or null if it would be empty. / 裁剪结果；若为空则返回 null。
     */
    fun rotateCrop(image: Mat, box: List<Pt>): Mat? {
        val cropWidth = maxOf(Geometry.distance(box[0], box[1]), Geometry.distance(box[2], box[3])).toInt()
        val cropHeight = maxOf(Geometry.distance(box[0], box[3]), Geometry.distance(box[1], box[2])).toInt()
        if (cropWidth <= 0 || cropHeight <= 0) return null
        val src = MatOfPoint2f(*box.map { Point(it.x, it.y) }.toTypedArray())
        val dst = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(cropWidth.toDouble(), 0.0),
            Point(cropWidth.toDouble(), cropHeight.toDouble()),
            Point(0.0, cropHeight.toDouble()),
        )
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val crop = Mat()
        try {
            Imgproc.warpPerspective(
                image,
                crop,
                transform,
                Size(cropWidth.toDouble(), cropHeight.toDouble()),
                Imgproc.INTER_CUBIC,
                Core.BORDER_REPLICATE,
            )
        } finally {
            src.release()
            dst.release()
            transform.release()
        }
        if (crop.rows().toDouble() / crop.cols() >= 1.5) {
            val rotated = Mat()
            Core.rotate(crop, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
            crop.release()
            return rotated
        }
        return crop
    }

    /**
     * Recognition pre-processing of one line, `resize_norm_img` from PaddleOCR v3.8.0
     * `tools/infer/predict_rec.py`: resize to [resizedWidth] × 48 with `cv2.resize` (bilinear),
     * scale to `(x / 255 − 0.5) / 0.5`, and write it as CHW into [out] at [offset], whose rows are
     * [batchWidth] wide; the padding to the right stays 0.
     *
     * 单行的识别预处理，即 PaddleOCR v3.8.0 `tools/infer/predict_rec.py` 中的 `resize_norm_img`：用
     * `cv2.resize`（双线性）缩放到 [resizedWidth] × 48，变换为 `(x / 255 − 0.5) / 0.5`，以 CHW 写入
     * [out] 的 [offset] 处，每行宽 [batchWidth]；右侧填充部分保持为 0。
     *
     * @param line the line image, `CV_8UC3` BGR. / 行图像，`CV_8UC3` BGR。
     */
    fun recInput(line: Mat, resizedWidth: Int, batchWidth: Int, out: FloatArray, offset: Int) {
        val height = Geometry.REC_HEIGHT
        val resized = Mat()
        val floats = Mat()
        try {
            Imgproc.resize(line, resized, Size(resizedWidth.toDouble(), height.toDouble()))
            resized.convertTo(floats, CvType.CV_32FC3)
            val hwc = FloatArray(height * resizedWidth * 3)
            floats.get(0, 0, hwc)
            val plane = height * batchWidth
            for (c in 0 until 3) {
                for (y in 0 until height) {
                    val rowOut = offset + c * plane + y * batchWidth
                    val rowIn = y * resizedWidth * 3
                    for (x in 0 until resizedWidth) {
                        // astype(float32) / 255, -= 0.5, /= 0.5, as in predict_rec.py.
                        // astype(float32) / 255，-= 0.5，/= 0.5，与 predict_rec.py 相同。
                        out[rowOut + x] = (hwc[rowIn + x * 3 + c] / 255f - 0.5f) / 0.5f
                    }
                }
            }
        } finally {
            resized.release()
            floats.release()
        }
    }
}

