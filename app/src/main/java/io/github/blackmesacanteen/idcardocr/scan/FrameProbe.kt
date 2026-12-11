package io.github.blackmesacanteen.idcardocr.scan

import android.graphics.Bitmap
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import io.github.blackmesacanteen.idcardocr.ppocr.OcrStageTimings
import io.github.blackmesacanteen.idcardocr.scanner.CardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.FrameQuality
import io.github.blackmesacanteen.idcardocr.scanner.FrameQualityGate
import io.github.blackmesacanteen.idcardocr.scanner.OcrEngine
import io.github.blackmesacanteen.idcardocr.scanner.RectifiedCard
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress

/**
 * The stage timings of one frame, in milliseconds, and the recogniser's work. Numbers only, so
 * [logLine] is safe to log. Immutable.
 *
 * 一帧各阶段的耗时（毫秒）以及识别器的工作量。只有数字，因此 [logLine] 可以安全地写入日志。不可变。
 *
 * @property ocr the engine's stages and counts; null if the frame was rejected before OCR. / 引擎
 *   各阶段耗时与计数；帧在 OCR 之前被拒绝时为 null。
 * @property parseMillis the rest of the frame after the ports: parsing and voting. / 端口之外该帧
 *   其余部分的耗时：解析和投票。
 * @property rejected the hint of a rejected frame, else null. / 被拒绝帧的提示，否则为 null。
 */
data class FrameTimings(
    val rectifyMillis: Long,
    val gateMillis: Long,
    val ocr: OcrStageTimings?,
    val parseMillis: Long,
    val totalMillis: Long,
    val rejected: FrameHint?,
) {
    /**
     * One log line with stage names, milliseconds and counts, nothing else.
     *
     * 一行日志，只包含阶段名、毫秒数和计数。
     */
    fun logLine(): String {
        val ocr = ocr
        if (ocr == null) {
            return "ms rectify=$rectifyMillis gate=$gateMillis rejected=$rejected total=$totalMillis"
        }
        return "ms rectify=$rectifyMillis gate=$gateMillis det=${ocr.detMillis} " +
            "postprocess=${ocr.postprocessMillis} rec=${ocr.recMillis} parse=$parseMillis total=$totalMillis " +
            "lines=${ocr.recognizedLines}/${ocr.detectedLines} batches=${ocr.recBatches} recWidth=${ocr.recInputWidth}"
    }
}

/**
 * What the debug overlay shows about the last frame: [timings] of the last frame and the raw
 * [lines] of the last frame that was read (with their confidence). The lines are personal data:
 * shown on screen only, never logged or stored; [toString] gives only their number. Immutable.
 *
 * 调试浮层显示的上一帧信息：上一帧的 [timings]，以及最近一次被识别帧的原始 [lines]（含置信度）。
 * 这些文本行属于个人数据：只显示在屏幕上，从不写入日志或存储；[toString] 只给出行数。不可变。
 */
data class FrameDiagnostics(
    val timings: FrameTimings,
    val lines: List<TextLine>,
    val lastOcr: OcrStageTimings?,
) {
    /**
     * Masked: the number of lines, never their text.
     *
     * 已脱敏：只给出行数，从不显示文本。
     */
    override fun toString(): String = "FrameDiagnostics(timings=$timings, lines=${lines.size}, lastOcr=$lastOcr)"
}

/**
 * Measures the stages of each frame by wrapping the scanner's ports: rectify, gate and the engine
 * call (whose own stages come from [ocrTimings]); parse is the rest of
 * `IdCardScanner.process`. When [captureLines] is true it also keeps the engine's raw lines of
 * the last read frame, in memory, for the debug overlay. Logs nothing itself. Single-threaded:
 * used on the analysis thread only.
 *
 * 通过包装扫描器的端口测量每帧各阶段的耗时：rectify、gate 以及引擎调用（其内部各阶段来自
 * [ocrTimings]）；parse 为 `IdCardScanner.process` 的其余部分。[captureLines] 为 true 时，还会在
 * 内存中保留最近一次被识别帧的引擎原始文本行，供调试浮层使用。本身不写日志。单线程：只在分析线程上
 * 使用。
 */
internal class FrameProbe(
    private val ocrTimings: () -> OcrStageTimings,
    private val captureLines: () -> Boolean,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private var rectifyNanos = 0L
    private var gateNanos = 0L
    private var engineNanos = 0L
    private var ocrRan = false
    private var frameStart = 0L
    private var lines: List<TextLine> = emptyList()
    private var lastOcr: OcrStageTimings? = null

    /**
     * [rectifier] with its time recorded.
     *
     * 记录耗时的 [rectifier]。
     */
    fun timed(rectifier: CardRectifier): CardRectifier = object : CardRectifier {
        override fun rectify(frame: Bitmap): RectifiedCard? {
            val start = nanoTime()
            try {
                return rectifier.rectify(frame)
            } finally {
                rectifyNanos = nanoTime() - start
            }
        }
    }

    /**
     * [gate] with its time recorded.
     *
     * 记录耗时的 [gate]。
     */
    fun timed(gate: FrameQualityGate): FrameQualityGate = object : FrameQualityGate {
        override fun check(card: Bitmap): FrameQuality {
            val start = nanoTime()
            try {
                return gate.check(card)
            } finally {
                gateNanos = nanoTime() - start
            }
        }
    }

    /**
     * [engine] with its time recorded and, while [captureLines] is true, its lines kept; closing
     * it closes [engine].
     *
     * 记录耗时的 [engine]；[captureLines] 为 true 时保留其文本行；关闭它会关闭 [engine]。
     */
    fun timed(engine: OcrEngine): OcrEngine = object : OcrEngine {
        override fun recognize(image: Bitmap): List<TextLine> {
            val start = nanoTime()
            try {
                return engine.recognize(image).also { lines = if (captureLines()) it else emptyList() }
            } finally {
                engineNanos = nanoTime() - start
                ocrRan = true
            }
        }

        override fun close() = engine.close()
    }

    /**
     * Call right before `IdCardScanner.process`.
     *
     * 在调用 `IdCardScanner.process` 之前立即调用。
     */
    fun frameStarted() {
        rectifyNanos = 0
        gateNanos = 0
        engineNanos = 0
        ocrRan = false
        frameStart = nanoTime()
    }

    /**
     * Call right after `IdCardScanner.process`. Only the type of [progress] and a rejection's
     * hint are used.
     *
     * 在 `IdCardScanner.process` 返回后立即调用。只使用 [progress] 的类型和拒绝时的提示。
     */
    fun frameFinished(progress: ScanProgress): FrameDiagnostics {
        val total = (nanoTime() - frameStart) / NANOS_PER_MS
        val rectify = rectifyNanos / NANOS_PER_MS
        val gate = gateNanos / NANOS_PER_MS
        val ocr = if (ocrRan) ocrTimings().also { lastOcr = it } else null
        val parse = if (ocr == null) 0L else (total - rectify - gate - engineNanos / NANOS_PER_MS).coerceAtLeast(0)
        val rejected = when (progress) {
            is ScanProgress.Rejected -> progress.hint
            is ScanProgress.TimedOut -> progress.lastHint.takeIf { it != FrameHint.NONE }
            else -> null
        }
        if (!captureLines()) lines = emptyList()
        return FrameDiagnostics(FrameTimings(rectify, gate, ocr, parse, total, rejected), lines, lastOcr)
    }

    /**
     * Forgets the kept lines (scan again, app in the background, overlay off).
     *
     * 清除保留的文本行（重新扫描、应用进入后台、关闭浮层时）。
     */
    fun clear() {
        lines = emptyList()
        lastOcr = null
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
