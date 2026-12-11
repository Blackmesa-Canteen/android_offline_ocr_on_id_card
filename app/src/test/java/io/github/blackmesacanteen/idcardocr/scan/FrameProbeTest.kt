package io.github.blackmesacanteen.idcardocr.scan

import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult
import io.github.blackmesacanteen.idcardocr.ppocr.OcrStageTimings
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameProbeTest {
    private var now = 0L
    private val probe = FrameProbe(
        ocrTimings = { OcrStageTimings(90, 5, 140, detectedLines = 12, recognizedLines = 11, recBatches = 2, recInputWidth = 4908) },
        captureLines = { true },
        nanoTime = { now },
    )

    @Test
    fun `the log line has stage names and numbers only`() {
        val timings = FrameTimings(
            rectifyMillis = 12,
            gateMillis = 5,
            ocr = OcrStageTimings(90, 5, 140, detectedLines = 12, recognizedLines = 11, recBatches = 2, recInputWidth = 4908),
            parseMillis = 7,
            totalMillis = 270,
            rejected = null,
        )
        assertEquals(
            "ms rectify=12 gate=5 det=90 postprocess=5 rec=140 parse=7 total=270 lines=11/12 batches=2 recWidth=4908",
            timings.logLine(),
        )
        assertEquals(
            "ms rectify=3 gate=0 rejected=HOLD_STILL total=3",
            FrameTimings(3, 0, null, 0, 3, FrameHint.HOLD_STILL).logLine(),
        )
    }

    @Test
    fun `a rejected frame has no OCR stages`() {
        probe.frameStarted()
        now += 4_000_000L
        val diagnostics = probe.frameFinished(ScanProgress.Rejected(FrameHint.GLARE))
        assertNull(diagnostics.timings.ocr)
        assertEquals(FrameHint.GLARE, diagnostics.timings.rejected)
        assertEquals(4L, diagnostics.timings.totalMillis)
        assertEquals(emptyList<Any>(), diagnostics.lines)
    }

    @Test
    fun `toString leaves out the lines`() {
        probe.frameStarted()
        val text = probe.frameFinished(ScanProgress.InProgress(CardSide.FRONT, emptySet(), emptySet(), PartialResult(IdCardFront(), emptyMap()))).toString()
        assertEquals(true, text.contains("lines=0"))
    }
}
