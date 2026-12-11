package io.github.blackmesacanteen.idcardocr.scan

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import io.github.blackmesacanteen.idcardocr.ppocr.PpOcrEngine
import io.github.blackmesacanteen.idcardocr.scanner.CardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.FrameQuality
import io.github.blackmesacanteen.idcardocr.scanner.FrameQualityGate
import io.github.blackmesacanteen.idcardocr.scanner.RectifiedCard
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress

/**
 * Debug builds only: measures the stages of each frame and logs them at most once per second,
 * as stage names and milliseconds, nothing else (no text, no fields, no image data).
 *
 * Stages: rectify and gate (measured by wrapping the ports), det, postprocess and rec (from
 * [PpOcrEngine.lastTimings]), and parse (the rest of [io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner.process]:
 * parsing and voting, plus the engine's bitmap conversion). Single-threaded: used on the analysis
 * thread only.
 *
 * 仅用于 debug 构建：测量每帧各阶段的耗时，最多每秒写一次日志，只包含阶段名和毫秒数（不含文本、
 * 字段或图像数据）。
 *
 * 阶段：rectify 和 gate（通过包装端口测量）、det、postprocess 和 rec（来自
 * [PpOcrEngine.lastTimings]），以及 parse（[io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner.process]
 * 的其余部分：解析和投票，以及引擎中的 bitmap 转换）。单线程：只在分析线程上使用。
 */
internal class StageTimingLog(private val engine: PpOcrEngine) {
    private var rectifyNanos = 0L
    private var gateNanos = 0L
    private var frameStart = 0L
    private var lastLog = 0L

    /**
     * [rectifier] with its time recorded.
     *
     * 记录耗时的 [rectifier]。
     */
    fun timed(rectifier: CardRectifier): CardRectifier = object : CardRectifier {
        override fun rectify(frame: Bitmap): RectifiedCard? {
            val start = System.nanoTime()
            try {
                return rectifier.rectify(frame)
            } finally {
                rectifyNanos = System.nanoTime() - start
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
            val start = System.nanoTime()
            try {
                return gate.check(card)
            } finally {
                gateNanos = System.nanoTime() - start
            }
        }
    }

    /**
     * Call right before `IdCardScanner.process`.
     *
     * 在调用 `IdCardScanner.process` 之前立即调用。
     */
    fun frameStarted() {
        rectifyNanos = 0
        gateNanos = 0
        frameStart = System.nanoTime()
    }

    /**
     * Call right after `IdCardScanner.process`; logs if a second has passed since the last log.
     * Only the type of [progress] is used, to tell whether OCR ran.
     *
     * 在 `IdCardScanner.process` 返回后立即调用；距上次日志已过一秒时写日志。只使用 [progress] 的
     * 类型来判断 OCR 是否运行过。
     */
    fun frameFinished(progress: ScanProgress) {
        val total = System.nanoTime() - frameStart
        val now = SystemClock.elapsedRealtime()
        if (now - lastLog < LOG_INTERVAL_MS) return
        lastLog = now
        val rectify = rectifyNanos / NANOS_PER_MS
        val gate = gateNanos / NANOS_PER_MS
        if (progress is ScanProgress.Rejected) {
            Log.d(TAG, "ms rectify=$rectify gate=$gate rejected total=${total / NANOS_PER_MS}")
            return
        }
        val ocr = engine.lastTimings
        val parse = (total / NANOS_PER_MS - rectify - gate - ocr.detMillis - ocr.postprocessMillis - ocr.recMillis)
            .coerceAtLeast(0)
        Log.d(
            TAG,
            "ms rectify=$rectify gate=$gate det=${ocr.detMillis} postprocess=${ocr.postprocessMillis} " +
                "rec=${ocr.recMillis} parse=$parse total=${total / NANOS_PER_MS}",
        )
    }

    private companion object {
        const val TAG = "ScanTimings"
        const val LOG_INTERVAL_MS = 1000L
        const val NANOS_PER_MS = 1_000_000L
    }
}
