package io.github.blackmesacanteen.idcardocr.ppocr

import android.content.Context
import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import io.github.blackmesacanteen.idcardocr.scanner.OcrEngine
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * An [OcrEngine] that runs PP-OCRv5 mobile text detection and recognition with ONNX Runtime's CPU
 * execution provider (XNNPACK was measured and is not used, see docs/architecture.md), following PaddleOCR v3.8.0's inference pipeline (`tools/infer/predict_system.py`)
 * step by step; see docs/architecture.md for the parameters and the few deviations. The models
 * and the dictionary are read from this library's assets (`ppocr/`), which the build downloads
 * and checks by SHA-256.
 *
 * Contract: as for [OcrEngine]. Construct, call [recognize] and [close] on one background thread;
 * the constructor loads both models (tens of MB, takes noticeable time) and must not run on the
 * main thread. [recognize] reads the bitmap only during the call. Nothing is logged, stored or
 * sent; the image and the text live only in memory during the call.
 *
 * 一个 [OcrEngine]：用 ONNX Runtime 的 CPU 执行提供程序运行 PP-OCRv5 mobile 文字检测与识别（已测量
 * 过 XNNPACK，不使用，见 docs/architecture.md），逐步遵循
 * PaddleOCR v3.8.0 的推理流程（`tools/infer/predict_system.py`）；参数和少数差异见
 * docs/architecture.md。模型和字典从本库的 assets（`ppocr/`）读取，构建时下载并按 SHA-256 校验。
 *
 * 约定：与 [OcrEngine] 相同。请在同一个后台线程上构造、调用 [recognize] 和 [close]；构造函数会加载
 * 两个模型（几十 MB，耗时明显），不能在主线程上执行。[recognize] 只在调用期间读取 bitmap。不写日志、
 * 不存储、不发送任何内容；图像和文本只在调用期间存在于内存中。
 *
 * @param context any context; only its assets are read, no reference is kept. / 任意 context；
 *   只读取其 assets，不保留引用。
 * @param threads ONNX Runtime intra-op threads per model; default 4, the big cores of a typical
 *   phone SoC (more rarely helps a mobile model). / 每个模型的 ONNX Runtime 算子内线程数；默认 4，
 *   即常见手机 SoC 的大核数量（对 mobile 模型而言更多线程很少有帮助）。
 * @param dropScore lines whose confidence is lower are not returned; default 0.5, PaddleOCR's
 *   `drop_score` default. / 置信度更低的行不会返回；默认 0.5，即 PaddleOCR `drop_score` 的默认值。
 * @throws IllegalStateException if OpenCV's native library cannot be loaded. / 无法加载 OpenCV
 *   原生库时抛出。
 * @throws ai.onnxruntime.OrtException if a model cannot be loaded. / 无法加载模型时抛出。
 */
public class PpOcrEngine(
    context: Context,
    threads: Int = DEFAULT_THREADS,
    dropScore: Float = DEFAULT_DROP_SCORE,
) : OcrEngine {
    private val pipeline: PpOcrPipeline

    init {
        require(threads >= 1) { "threads must be at least 1" }
        require(dropScore in 0f..1f) { "dropScore must be in 0..1" }
        OpenCvNative.ensureLoaded()
        val assets = context.assets
        pipeline = PpOcrPipeline(
            detModel = assets.open(DET_MODEL_ASSET).use { it.readBytes() },
            recModel = assets.open(REC_MODEL_ASSET).use { it.readBytes() },
            dictionary = CtcDecoder.parseDictionary(
                assets.open(DICTIONARY_ASSET).use { it.readBytes().toString(Charsets.UTF_8) },
            ),
            threads = threads,
            dropScore = dropScore,
        )
    }

    private var closed = false

    /**
     * How long the stages of the last [recognize] call took. Numbers only; safe to log.
     *
     * 上一次 [recognize] 调用各阶段的耗时。只有数字；可以安全地写入日志。
     */
    public val lastTimings: OcrStageTimings get() = pipeline.lastTimings

    /**
     * Detects and recognises the text lines in [image], sorted top to bottom and left to right,
     * with boxes in [image]'s pixel coordinates, clockwise from the top-left corner.
     *
     * 检测并识别 [image] 中的文本行，从上到下、从左到右排序，框使用 [image] 的像素坐标，从左上角起
     * 顺时针排列。
     *
     * @param image any bitmap; a non-`ARGB_8888`/`RGB_565` one (for example a hardware bitmap) is
     *   copied first. Owned by the caller, read-only for this call. / 任意 bitmap；非
     *   `ARGB_8888`/`RGB_565` 的（例如硬件 bitmap）会先复制。归调用方所有，本次调用中只读。
     * @throws IllegalStateException after [close]. / 在 [close] 之后调用时抛出。
     */
    override fun recognize(image: Bitmap): List<TextLine> {
        check(!closed) { "engine is closed" }
        val bgr = bitmapToBgr(image)
        try {
            return pipeline.run(bgr)
        } finally {
            bgr.release()
        }
    }

    /**
     * Releases both ONNX Runtime sessions. Idempotent.
     *
     * 释放两个 ONNX Runtime 会话。可重复调用。
     */
    override fun close() {
        if (closed) return
        closed = true
        pipeline.close()
    }

    /**
     * Defaults and asset paths. Internal: a public `const val` would be copied into the caller's
     * bytecode, so a later change of a default would not reach code compiled against this version.
     *
     * 默认值和 asset 路径。设为 internal：公开的 `const val` 会被复制进调用方的字节码，以后修改默认值
     * 时，按本版本编译的代码将得不到新值。
     */
    internal companion object {
        /**
         * Four threads: the big cores of a typical phone SoC; more rarely helps a mobile model.
         *
         * 四个线程：常见手机 SoC 的大核数量；对 mobile 模型而言更多线程很少有帮助。
         */
        internal const val DEFAULT_THREADS: Int = 4

        /**
         * PaddleOCR's `drop_score` default (`tools/infer/utility.py`).
         *
         * PaddleOCR `drop_score` 的默认值（`tools/infer/utility.py`）。
         */
        internal const val DEFAULT_DROP_SCORE: Float = 0.5f

        internal const val DET_MODEL_ASSET = "ppocr/PP-OCRv5_mobile_det.onnx"
        internal const val REC_MODEL_ASSET = "ppocr/PP-OCRv5_mobile_rec.onnx"
        internal const val DICTIONARY_ASSET = "ppocr/ppocrv5_dict.txt"
    }
}

/**
 * Converts a bitmap to a new BGR `CV_8UC3` [Mat], the channel order PaddleOCR's models expect
 * (they are trained on images read with `cv2.imread`). The caller releases the result.
 *
 * 把 bitmap 转换为新的 BGR `CV_8UC3` [Mat]，即 PaddleOCR 模型所需的通道顺序（训练时用 `cv2.imread`
 * 读取图像）。调用方负责释放结果。
 */
internal fun bitmapToBgr(image: Bitmap): Mat {
    require(!image.isRecycled) { "bitmap is recycled" }
    val readable = if (image.config == Bitmap.Config.ARGB_8888 || image.config == Bitmap.Config.RGB_565) {
        image
    } else {
        image.copy(Bitmap.Config.ARGB_8888, false)
    }
    val rgba = Mat()
    try {
        Utils.bitmapToMat(readable, rgba)
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
        return bgr
    } finally {
        rgba.release()
        if (readable !== image) readable.recycle()
    }
}

/**
 * Loads OpenCV's native library once per process.
 *
 * 每个进程只加载一次 OpenCV 原生库。
 */
internal object OpenCvNative {
    @Volatile
    private var loaded = false

    /**
     * Loads `libopencv_java4.so` from the APK if not done yet.
     *
     * 若尚未加载，则从 APK 加载 `libopencv_java4.so`。
     *
     * @throws IllegalStateException if loading fails. / 加载失败时抛出。
     */
    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }
                loaded = true
            }
        }
    }
}
