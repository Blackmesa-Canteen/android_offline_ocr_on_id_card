package io.github.blackmesacanteen.idcardocr.ppocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.blackmesacanteen.idcardocr.core.geometry.Point
import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.nio.FloatBuffer
import java.util.logging.Logger

/**
 * Detection → DB post-processing → sorting → line crops → recognition → CTC decoding on a BGR
 * [Mat], following PaddleOCR v3.8.0 `tools/infer/predict_system.py` (`TextSystem.__call__`)
 * without the optional text-line orientation classifier. Independent of Android, so the whole
 * pipeline runs in JVM unit tests with the desktop builds of ONNX Runtime and OpenCV.
 *
 * Threading: one call at a time (the sessions are thread-safe, the timings are not). The caller
 * must have loaded OpenCV's native library. Keeps no image or text after [run] returns.
 *
 * 在 BGR [Mat] 上依次执行检测 → DB 后处理 → 排序 → 行裁剪 → 识别 → CTC 解码，遵循 PaddleOCR v3.8.0
 * `tools/infer/predict_system.py`（`TextSystem.__call__`），但不使用可选的文本行方向分类器。不依赖
 * Android，因此整条流水线可以在 JVM 单元测试中用 ONNX Runtime 和 OpenCV 的桌面版运行。
 *
 * 线程：每次只能有一个调用（会话本身线程安全，但计时不是）。调用方必须已加载 OpenCV 原生库。[run]
 * 返回后不保留任何图像或文本。
 *
 * @param detModel the detection model (ONNX bytes). / 检测模型（ONNX 字节）。
 * @param recModel the recognition model (ONNX bytes). / 识别模型（ONNX 字节）。
 * @param dictionary the recognition dictionary entries. / 识别字典条目。
 * @param threads ONNX Runtime intra-op threads per session. / 每个会话的 ONNX Runtime 算子内线程数。
 * @param dropScore lines with a lower confidence are dropped (PaddleOCR `drop_score`). / 置信度低于
 *   此值的行被丢弃（PaddleOCR 的 `drop_score`）。
 */
internal class PpOcrPipeline(
    detModel: ByteArray,
    recModel: ByteArray,
    dictionary: List<String>,
    threads: Int,
    private val dropScore: Float,
) : AutoCloseable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment().also { disableTelemetry(it) }
    private val detSession: OrtSession
    private val recSession: OrtSession
    private val decoder = CtcDecoder(dictionary)
    private val postProcess = DbPostProcess(thresh = 0.3, boxThresh = 0.6, unclipRatio = 1.5, maxCandidates = 1000)

    /**
     * Stage durations of the last [run], in milliseconds.
     *
     * 上一次 [run] 各阶段的耗时，单位毫秒。
     */
    var lastTimings: OcrStageTimings = OcrStageTimings(0, 0, 0)
        private set

    init {
        val options = sessionOptions(threads)
        try {
            detSession = env.createSession(detModel, options)
            try {
                recSession = env.createSession(recModel, options)
            } catch (e: Exception) {
                detSession.close()
                throw e
            }
        } finally {
            options.close()
        }
    }

    /**
     * Recognises the text lines in [bgr] (`CV_8UC3`), sorted top to bottom, left to right, with
     * boxes in [bgr]'s pixel coordinates.
     *
     * 识别 [bgr]（`CV_8UC3`）中的文本行，从上到下、从左到右排序，框使用 [bgr] 的像素坐标。
     */
    fun run(bgr: Mat): List<TextLine> {
        require(bgr.type() == CvType.CV_8UC3) { "expected CV_8UC3" }
        val t0 = System.nanoTime()
        val pred = detect(bgr)
        val t1 = System.nanoTime()
        val boxes: List<List<Pt>>
        try {
            boxes = sortedBoxes(filterBoxes(postProcess.boxes(pred, bgr.cols(), bgr.rows()), bgr.rows(), bgr.cols()))
        } finally {
            pred.release()
        }
        val crops = ArrayList<Mat>(boxes.size)
        var t2 = 0L
        try {
            boxes.mapTo(crops) { ImageSteps.rotateCrop(bgr, it) ?: Mat() }
            t2 = System.nanoTime()
            val texts = recognize(crops)
            val lines = ArrayList<TextLine>(boxes.size)
            for (i in boxes.indices) {
                val (text, confidence) = texts[i]
                if (text.isEmpty() || confidence < dropScore) continue
                val b = boxes[i]
                lines.add(
                    TextLine(
                        text = text,
                        confidence = confidence.coerceIn(0f, 1f),
                        box = Quad(b[0].toPoint(), b[1].toPoint(), b[2].toPoint(), b[3].toPoint()),
                    ),
                )
            }
            return lines
        } finally {
            crops.forEach { it.release() }
            val t3 = System.nanoTime()
            if (t2 == 0L) t2 = t3
            lastTimings = OcrStageTimings(
                detMillis = (t1 - t0) / 1_000_000,
                postprocessMillis = (t2 - t1) / 1_000_000,
                recMillis = (t3 - t2) / 1_000_000,
            )
        }
    }

    /**
     * Runs the detection model; returns the probability map (`CV_32FC1`, network input size).
     *
     * 运行检测模型；返回概率图（`CV_32FC1`，网络输入尺寸）。
     */
    private fun detect(bgr: Mat): Mat {
        val (input, h, w) = ImageSteps.detInput(bgr, DET_LIMIT_SIDE_LEN, DET_LIMIT_TYPE)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, h.toLong(), w.toLong())).use { tensor ->
            detSession.run(mapOf(detSession.inputNames.first() to tensor)).use { result ->
                val output = result.get(0) as OnnxTensor
                val shape = output.info.shape
                check(shape.size == 4 && shape[2] == h.toLong() && shape[3] == w.toLong()) {
                    "unexpected detection output shape ${shape.contentToString()}"
                }
                val values = FloatArray(h * w)
                output.floatBuffer.get(values)
                val map = Mat(h, w, CvType.CV_32FC1)
                map.put(0, 0, values)
                return map
            }
        }
    }

    /**
     * `TextDetector.filter_tag_det_res` from PaddleOCR v3.8.0 `tools/infer/predict_det.py`: order
     * the corners clockwise, clip them to the image (`clip_det_res`, to width − 1 and
     * height − 1), and drop boxes whose top or left edge is at most 3 px long.
     *
     * PaddleOCR v3.8.0 `tools/infer/predict_det.py` 中的 `TextDetector.filter_tag_det_res`：按顺时针
     * 排序角点，裁剪到图像范围内（`clip_det_res`，到宽 − 1 和高 − 1），并丢弃上边或左边长度不超过
     * 3 px 的框。
     */
    private fun filterBoxes(boxes: List<DetBox>, height: Int, width: Int): List<List<Pt>> =
        boxes.mapNotNull { det ->
            val ordered = Geometry.orderPointsClockwise(det.points).map {
                Pt(
                    it.x.coerceIn(0.0, (width - 1).toDouble()).toInt().toDouble(),
                    it.y.coerceIn(0.0, (height - 1).toDouble()).toInt().toDouble(),
                )
            }
            val rectWidth = Geometry.distance(ordered[0], ordered[1]).toInt()
            val rectHeight = Geometry.distance(ordered[0], ordered[3]).toInt()
            if (rectWidth <= 3 || rectHeight <= 3) null else ordered
        }

    private fun sortedBoxes(boxes: List<List<Pt>>): List<List<Pt>> = Geometry.sortedBoxes(boxes) { it[0] }

    /**
     * `TextRecognizer.__call__` from PaddleOCR v3.8.0 `tools/infer/predict_rec.py`: sort the
     * lines by aspect ratio, run them in batches of [REC_BATCH_SIZE] padded to a common width
     * ([Geometry.recBatchWidths]), decode with [CtcDecoder], and return the results in the input
     * order. Empty crops give ("", 0).
     *
     * PaddleOCR v3.8.0 `tools/infer/predict_rec.py` 中的 `TextRecognizer.__call__`：按宽高比对行排序，
     * 以 [REC_BATCH_SIZE] 为一批、填充到相同宽度（[Geometry.recBatchWidths]）后运行，用 [CtcDecoder]
     * 解码，并按输入顺序返回结果。空裁剪返回 ("", 0)。
     */
    private fun recognize(crops: List<Mat>): List<Pair<String, Float>> {
        val results = MutableList(crops.size) { "" to 0f }
        // Stable sort by w/h (numpy.argsort is not stable; ties only change the batch grouping).
        // 按 w/h 稳定排序（numpy.argsort 不稳定；并列只影响分批方式）。
        val order = crops.indices.filter { !crops[it].empty() }
            .sortedBy { crops[it].cols().toDouble() / crops[it].rows() }
        for (start in order.indices step REC_BATCH_SIZE) {
            val batch = order.subList(start, minOf(start + REC_BATCH_SIZE, order.size))
            val (batchWidth, widths) = Geometry.recBatchWidths(batch.map { crops[it].cols() to crops[it].rows() })
            val height = Geometry.REC_HEIGHT
            val itemSize = 3 * height * batchWidth
            val input = FloatArray(batch.size * itemSize)
            batch.forEachIndexed { i, index ->
                ImageSteps.recInput(crops[index], widths[i], batchWidth, input, i * itemSize)
            }
            val shape = longArrayOf(batch.size.toLong(), 3, height.toLong(), batchWidth.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                recSession.run(mapOf(recSession.inputNames.first() to tensor)).use { result ->
                    val output = result.get(0) as OnnxTensor
                    val outShape = output.info.shape
                    check(outShape.size == 3 && outShape[0] == batch.size.toLong() && outShape[2] == decoder.classCount.toLong()) {
                        "unexpected recognition output shape ${outShape.contentToString()}, " +
                            "dictionary gives ${decoder.classCount} classes"
                    }
                    val steps = outShape[1].toInt()
                    val values = FloatArray(batch.size * steps * decoder.classCount)
                    output.floatBuffer.get(values)
                    batch.forEachIndexed { i, index ->
                        results[index] = decoder.decode(values, steps, i * steps * decoder.classCount)
                    }
                }
            }
        }
        return results
    }

    override fun close() {
        try {
            detSession.close()
        } finally {
            recSession.close()
        }
    }

    private fun Pt.toPoint() = Point(x.toFloat(), y.toFloat())

    companion object {
        /**
         * Detection resize limit. A rectified card is 856 × 540, so with `limit_type="max"` and
         * 960 (the defaults of PaddleOCR v3.8.0 `tools/infer/utility.py`, `--det_limit_side_len`
         * and `--det_limit_type`) it is not scaled, only rounded to 864 × 544; PaddleX's pipeline
         * default (`min`, 64) gives the same size for it. "max" also bounds the cost when a
         * larger image is passed directly.
         *
         * 检测缩放限制。矫正后的卡片为 856 × 540，因此使用 `limit_type="max"` 和 960（PaddleOCR v3.8.0
         * `tools/infer/utility.py` 中 `--det_limit_side_len` 和 `--det_limit_type` 的默认值）时不会
         * 缩放，只取整到 864 × 544；PaddleX 流水线的默认值（`min`，64）对它得出相同尺寸。"max" 还能在
         * 直接传入更大图像时限制计算量。
         */
        const val DET_LIMIT_SIDE_LEN: Int = 960

        /**
         * See [DET_LIMIT_SIDE_LEN].
         *
         * 见 [DET_LIMIT_SIDE_LEN]。
         */
        val DET_LIMIT_TYPE: Geometry.LimitType = Geometry.LimitType.MAX

        /**
         * Lines per recognition batch (PaddleOCR `--rec_batch_num`, PaddleX `batch_size`).
         *
         * 每个识别批次的行数（PaddleOCR 的 `--rec_batch_num`，PaddleX 的 `batch_size`）。
         */
        const val REC_BATCH_SIZE: Int = 6

        /**
         * Telemetry is blocked in three layers; this is the third:
         * 1. `:idcard-ppocr`'s manifest removes ONNX Runtime's `TelemetryInitializer` content
         *    provider, so its Java telemetry client is never started (and `:app` checks the merged
         *    manifest at build time).
         * 2. The app has no `INTERNET` permission, so the OS refuses any socket anyway.
         * 3. Here: `setTelemetry(false)` calls ONNX Runtime's `DisableTelemetryEvents`, so the
         *    native library does not produce telemetry events either.
         * If the call fails (for example a build without telemetry support), the failure is
         * ignored and only its class name logged: layers 1 and 2 still hold.
         *
         * 遥测分三层拦截；这里是第三层：
         * 1. `:idcard-ppocr` 的 manifest 移除了 ONNX Runtime 的 `TelemetryInitializer` content
         *    provider，因此其 Java 遥测客户端从不启动（`:app` 还会在构建时检查合并后的 manifest）。
         * 2. 应用没有 `INTERNET` 权限，操作系统无论如何都会拒绝建立 socket。
         * 3. 这里：`setTelemetry(false)` 调用 ONNX Runtime 的 `DisableTelemetryEvents`，原生库也不会
         *    产生遥测事件。
         * 若调用失败（例如不支持遥测的构建），则忽略失败，只记录异常类名：第 1、2 层仍然有效。
         */
        private fun disableTelemetry(env: OrtEnvironment) {
            try {
                env.setTelemetry(false)
            } catch (e: Exception) {
                Logger.getLogger(PpOcrPipeline::class.java.name)
                    .warning("setTelemetry(false) failed: ${e.javaClass.name}")
            }
        }

        private fun sessionOptions(threads: Int): OrtSession.SessionOptions =
            OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(threads)
                setInterOpNumThreads(1)
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
    }
}
