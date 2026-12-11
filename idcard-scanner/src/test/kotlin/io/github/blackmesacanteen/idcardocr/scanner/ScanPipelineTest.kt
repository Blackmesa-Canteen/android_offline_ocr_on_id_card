package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter
import io.github.blackmesacanteen.idcardocr.core.idcard.Gender
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBackParser
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.core.idcard.VoteResult
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Tests the scanner's per-frame logic with fake ports and a fake image type (see [ScanPipeline]
 * for why it is generic). The fake engine returns hand-written, fictional lines; the ID number
 * uses the unassigned region code 990101, so it cannot belong to a real person.
 *
 * 用假端口和假图像类型测试扫描器的逐帧逻辑（为何泛型化见 [ScanPipeline]）。假引擎返回手写的虚构
 * 文本行；身份号码使用未分配的地区码 990101，不可能属于真实的人。
 */
class ScanPipelineTest {
    /**
     * An image that records whether it was released.
     *
     * 记录自身是否被释放的图像。
     */
    private class FakeImage(val name: String) {
        var released = 0
    }

    /**
     * A closeable that counts its close calls and can fail.
     *
     * 统计 close 调用次数且可以失败的 closeable。
     */
    private class FakeCloseable(private val failure: Exception? = null) : AutoCloseable {
        var closed = 0

        override fun close() {
            closed++
            failure?.let { throw it }
        }
    }

    private val clock = Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC)

    /**
     * One readable frame of a fictional card, in 0.1 mm on an 85.6 × 54 mm card.
     *
     * 一张虚构卡片的一帧可读结果，坐标单位为 0.1 mm，卡片尺寸 85.6 × 54 mm。
     */
    private val cardLines = listOf(
        line("姓名张三", 65, 65, 230, 105),
        line("性别男 民族汉", 65, 140, 430, 170),
        line("出生1990年1月1日", 65, 210, 365, 240),
        line("住址北京市东城区某某街道", 65, 280, 500, 310),
        line("幸福路1号", 165, 325, 330, 355),
        line("公民身份号码$ID_NUMBER", 65, 460, 770, 490),
    )

    // A fictional back side; the authority does not exist.
    // 虚构的背面；该签发机关并不存在。
    private val backLines = listOf(
        line("中华人民共和国", 300, 60, 760, 110),
        line("居民身份证", 260, 150, 800, 230),
        line("签发机关示例市公安局", 200, 380, 600, 410),
        line("有效期限2016.05.28-2036.05.28", 200, 440, 700, 470),
    )

    private val frame = FakeImage("frame")
    private val rectified = FakeImage("rectified")
    private var recognizeCalls = 0
    private var engineLines: () -> List<TextLine> = { cardLines }
    private var rectifyResult: (FakeImage) -> FakeImage? = { it }
    private var quality = FrameQuality.ACCEPTED
    private var steady = true
    private var rectifyCalls = 0

    /**
     * Whether the fake rectifier reports that it found the card (enables the layout filter).
     *
     * 假矫正器是否报告找到了卡片（启用版面过滤）。
     */
    private var cardFound = false

    /**
     * Fake monotonic clock in nanoseconds; tests advance it by hand.
     *
     * 以纳秒为单位的假单调时钟；测试中手动推进。
     */
    private var now = 1_000_000_000L

    private fun pipeline(
        closeables: List<AutoCloseable> = emptyList(),
        timeoutNanos: Long = TIMEOUT_NANOS,
        mode: ScanMode = ScanMode.FRONT,
    ) = ScanPipeline<FakeImage>(
        isSteady = { steady },
        rectify = {
            rectifyCalls++
            rectifyResult(it)?.let { image -> CardImage(image, cardFound, CARD_WIDTH, CARD_HEIGHT) }
        },
        checkQuality = { quality },
        recognize = {
            recognizeCalls++
            engineLines()
        },
        release = { it.released++ },
        parser = IdCardFrontParser(clock),
        voter = FrameVoter(),
        closeables = closeables,
        timeoutNanos = timeoutNanos,
        nanoTime = { now },
        mode = mode,
        backParser = IdCardBackParser(clock),
    )

    /**
     * [cardLines] with the ID number replaced by [id].
     *
     * 把 [cardLines] 中的身份号码替换为 [id]。
     */
    private fun linesWithId(id: String) = cardLines.map {
        if (it.text.startsWith("公民身份号码")) TextLine("公民身份号码$id", it.confidence, it.box) else it
    }

    @Test
    fun `leading values are reported before they are stable`() {
        val scanner = pipeline()
        val progress = scanner.process(frame) as ScanProgress.InProgress
        val partial = progress.partial
        assertEquals("张三", partial.card.name)
        assertEquals("北京市东城区某某街道幸福路1号", partial.card.address)
        assertEquals(ID_NUMBER, partial.card.idNumber?.value)
        assertEquals(1.0, partial.votes.getValue(CardField.NAME).share, 1e-9)
        assertFalse(partial.votes.getValue(CardField.NAME).isStable)
    }

    @Test
    fun `an ID number failing the checksum is kept with its error`() {
        val scanner = pipeline()
        engineLines = { linesWithId(BAD_CHECKSUM_ID) }
        repeat(3) { scanner.process(frame) }
        val progress = scanner.process(frame) as ScanProgress.InProgress
        val invalid = progress.partial.card.invalidIdNumber
        assertEquals(BAD_CHECKSUM_ID, invalid?.text)
        assertEquals(IdNumberError.CHECKSUM, invalid?.error)
        assertFalse(progress.partial.toString().contains(BAD_CHECKSUM_ID))
        assertFalse(CardField.ID_NUMBER in progress.stableFields)
    }

    @Test
    fun `times out from the first accepted frame with what was read`() {
        val scanner = pipeline()
        engineLines = { linesWithId(BAD_CHECKSUM_ID) }
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
        now += TIMEOUT_NANOS - 1
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
        now += 1
        val timedOut = scanner.process(frame) as ScanProgress.TimedOut
        assertEquals(setOf(CardField.ID_NUMBER), timedOut.missing)
        assertEquals(FrameHint.NONE, timedOut.lastHint)
        assertEquals("张三", timedOut.partial.card.name)
        assertEquals(IdNumberError.CHECKSUM, timedOut.partial.card.invalidIdNumber?.error)
        // The vote and the clock start over.
        // 投票和计时重新开始。
        val next = scanner.process(frame) as ScanProgress.InProgress
        assertEquals(emptySet<CardField>(), next.stableFields)
        now += TIMEOUT_NANOS - 1
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
    }

    @Test
    fun `rejected frames do not start the clock`() {
        val scanner = pipeline()
        quality = FrameQuality(accepted = false, hint = FrameHint.GLARE)
        repeat(3) {
            assertEquals(ScanProgress.Rejected(FrameHint.GLARE), scanner.process(frame))
            now += TIMEOUT_NANOS
        }
    }

    @Test
    fun `a rejected frame after the start can time out and reports its hint`() {
        val scanner = pipeline()
        scanner.process(frame)
        rectifyResult = { null }
        now += TIMEOUT_NANOS
        val timedOut = scanner.process(frame) as ScanProgress.TimedOut
        assertEquals(FrameHint.NO_CARD, timedOut.lastHint)
        assertEquals(VoteResult.REQUIRED_FIELDS, timedOut.missing)
    }

    @Test
    fun `reset stops the clock`() {
        val scanner = pipeline()
        scanner.process(frame)
        scanner.reset()
        now += TIMEOUT_NANOS
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
    }

    @Test
    fun `a complete result wins over the time-out`() {
        val scanner = pipeline()
        repeat(2) { scanner.process(frame) }
        now += TIMEOUT_NANOS
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
    }

    @Test
    fun `a moving device skips the frame before the rectifier`() {
        val scanner = pipeline()
        steady = false
        assertEquals(ScanProgress.Rejected(FrameHint.HOLD_STILL), scanner.process(frame))
        assertEquals(0, rectifyCalls)
        assertEquals(0, recognizeCalls)
        steady = true
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a non-positive time-out is rejected`() {
        pipeline(timeoutNanos = 0)
    }

    @Test
    fun `three readable frames complete the scan`() {
        val scanner = pipeline()
        val first = scanner.process(frame) as ScanProgress.InProgress
        assertEquals(emptySet<CardField>(), first.stableFields)
        assertEquals(VoteResult.REQUIRED_FIELDS, first.required)
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)

        val card = (scanner.process(frame) as ScanProgress.Complete).card!!
        assertEquals("张三", card.name)
        assertEquals(Gender.MALE, card.gender)
        assertEquals("汉", card.ethnicity)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertEquals("北京市东城区某某街道幸福路1号", card.address)
        assertEquals(ID_NUMBER, card.idNumber?.value)
    }

    @Test
    fun `stable fields are reported while in progress`() {
        val scanner = pipeline()
        engineLines = { cardLines.filterNot { it.text.startsWith("住址") || it.text == "幸福路1号" } }
        repeat(2) { scanner.process(frame) }
        val progress = scanner.process(frame) as ScanProgress.InProgress
        assertTrue(CardField.NAME in progress.stableFields)
        assertTrue(CardField.ID_NUMBER in progress.stableFields)
        assertFalse(CardField.ADDRESS in progress.stableFields)
    }

    @Test
    fun `the vote starts over after a complete result`() {
        val scanner = pipeline()
        repeat(2) { scanner.process(frame) }
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
        val next = scanner.process(frame) as ScanProgress.InProgress
        assertEquals(emptySet<CardField>(), next.stableFields)
    }

    @Test
    fun `no card is rejected without OCR and without changing the vote`() {
        val scanner = pipeline()
        repeat(2) { scanner.process(frame) }
        rectifyResult = { null }
        assertEquals(ScanProgress.Rejected(FrameHint.NO_CARD), scanner.process(frame))
        assertEquals(2, recognizeCalls)
        rectifyResult = { it }
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
    }

    @Test
    fun `a rejected frame gives the gate's hint and skips OCR`() {
        val scanner = pipeline()
        rectifyResult = { rectified }
        quality = FrameQuality(accepted = false, sharpness = 0.1, hint = FrameHint.HOLD_STILL)
        assertEquals(ScanProgress.Rejected(FrameHint.HOLD_STILL), scanner.process(frame))
        assertEquals(0, recognizeCalls)
        assertEquals(1, rectified.released)
        assertEquals(0, frame.released)
    }

    @Test
    fun `a new rectified image is released and the frame never is`() {
        val scanner = pipeline()
        var seenByEngine: FakeImage? = null
        rectifyResult = { rectified }
        engineLines = { cardLines }
        val recordingScanner = ScanPipeline<FakeImage>(
            rectify = { CardImage(rectified, false, CARD_WIDTH, CARD_HEIGHT) },
            checkQuality = { FrameQuality.ACCEPTED },
            recognize = {
                seenByEngine = it
                assertEquals("released before OCR", 0, it.released)
                cardLines
            },
            release = { it.released++ },
            parser = IdCardFrontParser(clock),
            voter = FrameVoter(),
            closeables = emptyList(),
        )
        recordingScanner.process(frame)
        assertSame(rectified, seenByEngine)
        assertEquals(1, rectified.released)
        assertEquals(0, frame.released)

        repeat(3) { scanner.process(frame) }
        assertEquals(4, rectified.released)
        assertEquals(0, frame.released)
    }

    @Test
    fun `a pass-through rectifier releases nothing`() {
        val scanner = pipeline()
        repeat(3) { scanner.process(frame) }
        assertEquals(0, frame.released)
    }

    @Test
    fun `an engine failure propagates, releases the image and does not count the frame`() {
        val scanner = pipeline()
        rectifyResult = { rectified }
        scanner.process(frame)
        engineLines = { throw IllegalStateException("engine failed") }
        try {
            scanner.process(frame)
            fail("expected the engine's exception")
        } catch (e: IllegalStateException) {
            assertEquals("engine failed", e.message)
        }
        assertEquals(2, rectified.released)
        engineLines = { cardLines }
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
    }

    @Test
    fun `sharpness weights the vote`() {
        val scanner = pipeline()
        // 0.6 per frame: the three needed votes take five frames.
        // 每帧 0.6：需要五帧才能凑够三票。
        quality = FrameQuality(accepted = true, sharpness = 0.6)
        repeat(4) { assertTrue(scanner.process(frame) is ScanProgress.InProgress) }
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
    }

    @Test
    fun `consistently low sharpness never completes`() {
        val scanner = pipeline()
        quality = FrameQuality(accepted = true, sharpness = 0.5)
        repeat(10) { assertTrue(scanner.process(frame) is ScanProgress.InProgress) }
    }

    @Test
    fun `reset forgets the frames`() {
        val scanner = pipeline()
        repeat(2) { scanner.process(frame) }
        scanner.reset()
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
        assertTrue(scanner.process(frame) is ScanProgress.InProgress)
        assertTrue(scanner.process(frame) is ScanProgress.Complete)
    }

    @Test
    fun `close closes each port once and is idempotent`() {
        val engine = FakeCloseable()
        val shared = FakeCloseable()
        val scanner = pipeline(listOf(engine, shared, shared))
        scanner.close()
        scanner.close()
        assertEquals(1, engine.closed)
        assertEquals(1, shared.closed)
    }

    @Test(expected = IllegalStateException::class)
    fun `process after close is rejected`() {
        val scanner = pipeline()
        scanner.close()
        scanner.process(frame)
    }

    @Test
    fun `close closes the other ports when one fails`() {
        val first = IllegalStateException("first")
        val second = IllegalArgumentException("second")
        val failing = FakeCloseable(first)
        val alsoFailing = FakeCloseable(second)
        val fine = FakeCloseable()
        val scanner = pipeline(listOf(failing, alsoFailing, fine))
        try {
            scanner.close()
            fail("expected the first failure")
        } catch (e: IllegalStateException) {
            assertSame(first, e)
            assertSame(second, e.suppressed.single())
        }
        assertEquals(1, fine.closed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `sharpness above one is rejected`() {
        FrameQuality(accepted = true, sharpness = 1.5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `NaN sharpness is rejected`() {
        FrameQuality(accepted = true, sharpness = Double.NaN)
    }


    @Test
    fun `both mode reads the front then the back`() {
        val scanner = pipeline(mode = ScanMode.BOTH)
        repeat(2) { assertTrue(scanner.process(frame) is ScanProgress.InProgress) }
        val sideDone = scanner.process(frame) as ScanProgress.SideComplete
        assertEquals(CardSide.FRONT, sideDone.side)
        assertEquals(CardSide.BACK, sideDone.next)
        assertEquals("张三", sideDone.completed.front?.name)

        engineLines = { backLines }
        val backProgress = scanner.process(frame) as ScanProgress.InProgress
        assertEquals(CardSide.BACK, backProgress.side)
        assertEquals("示例市公安局", backProgress.backPartial?.card?.issuingAuthority)
        assertEquals("张三", backProgress.completed.front?.name)
        scanner.process(frame)
        val done = scanner.process(frame) as ScanProgress.Complete
        assertEquals("张三", done.card?.name)
        assertEquals("示例市公安局", done.back?.issuingAuthority)
    }

    @Test
    fun `both mode accepts the back first`() {
        val scanner = pipeline(mode = ScanMode.BOTH)
        engineLines = { backLines }
        repeat(2) { scanner.process(frame) }
        val sideDone = scanner.process(frame) as ScanProgress.SideComplete
        assertEquals(CardSide.BACK, sideDone.side)
        assertEquals(CardSide.FRONT, sideDone.next)
        engineLines = { cardLines }
        repeat(2) { scanner.process(frame) }
        val done = scanner.process(frame) as ScanProgress.Complete
        assertEquals(setOf(CardSide.FRONT, CardSide.BACK), done.result.sides)
    }

    @Test
    fun `a side that is done or not wanted asks to turn the card`() {
        val frontOnly = pipeline()
        engineLines = { backLines }
        assertEquals(ScanProgress.Rejected(FrameHint.TURN_CARD), frontOnly.process(frame))

        val both = pipeline(mode = ScanMode.BOTH)
        engineLines = { cardLines }
        repeat(3) { both.process(frame) }
        assertEquals(ScanProgress.Rejected(FrameHint.TURN_CARD), both.process(frame))
    }

    @Test
    fun `back only mode completes without a front`() {
        val scanner = pipeline(mode = ScanMode.BACK)
        engineLines = { backLines }
        repeat(2) { scanner.process(frame) }
        val done = scanner.process(frame) as ScanProgress.Complete
        assertEquals(null, done.card)
        assertEquals(LocalDate.of(2016, 5, 28), done.back?.validity?.start)
    }

    // Spurious detections in the photo (x from 56 mm) on the name and address rows, with the ID
    // number row unreadable (for example under glare), so the parser cannot locate the photo.
    // 照片区域（x 从 56 mm 起）中、位于姓名行和地址行上的误检；身份号码行无法读取（例如被反光
    // 遮住），因此解析器无法自行定位照片。
    private val linesWithPhotoNoise = cardLines.dropLast(1) + listOf(
        line("口", 600, 70, 640, 100),
        line("川", 620, 330, 660, 350),
    )

    @Test
    fun `a rectified card drops lines outside the field areas before parsing`() {
        cardFound = true
        rectifyResult = { rectified }
        engineLines = { linesWithPhotoNoise }
        val partial = (pipeline().process(frame) as ScanProgress.InProgress).partial.card
        assertEquals("张三", partial.name)
        assertEquals("北京市东城区某某街道幸福路1号", partial.address)
        assertEquals(1, rectified.released)
    }

    @Test
    fun `a frame passed on unrectified is parsed whole`() {
        engineLines = { linesWithPhotoNoise }
        val partial = (pipeline().process(frame) as ScanProgress.InProgress).partial.card
        assertEquals("张三口", partial.name)
        assertEquals("北京市东城区某某街道幸福路1号川", partial.address)
    }

    @Test
    fun `the back of a rectified card is filtered with the back's areas`() {
        cardFound = true
        rectifyResult = { rectified }
        // The emblem left of the title and the pattern between title and fields.
        // 标题左侧的国徽，以及标题与字段之间的底纹。
        engineLines = { backLines + line("圆", 60, 100, 180, 200) + line("山", 400, 280, 470, 310) }
        val scanner = pipeline(mode = ScanMode.BOTH)
        repeat(2) { scanner.process(frame) }
        val sideDone = scanner.process(frame) as ScanProgress.SideComplete
        assertEquals(CardSide.BACK, sideDone.side)
        assertEquals("示例市公安局", sideDone.completed.back?.issuingAuthority)
    }

    @Test
    fun `the time-out restarts for the second side and keeps the first`() {
        val scanner = pipeline(mode = ScanMode.BOTH)
        repeat(3) { scanner.process(frame) }
        engineLines = { backLines.take(3) }
        repeat(2) { scanner.process(frame) }
        now += TIMEOUT_NANOS
        val timedOut = scanner.process(frame) as ScanProgress.TimedOut
        assertEquals(CardSide.BACK, timedOut.side)
        assertEquals("张三", timedOut.completed.front?.name)
        assertEquals(emptySet<CardField>(), timedOut.missing)
        assertEquals(setOf(BackField.VALIDITY), timedOut.missingBack)
    }

    private companion object {
        /**
         * Fictional: unassigned region 990101, check digit computed for this test.
         *
         * 虚构号码：未分配的地区码 990101，校验位为本测试计算所得。
         */
        const val ID_NUMBER = "990101199001011230"

        /**
         * The rectified card size of the fakes: 10 px per mm, so the lines' 0.1 mm are pixels.
         *
         * 假对象中矫正卡片的尺寸：每毫米 10 像素，因此文本行的 0.1 mm 即为像素。
         */
        const val CARD_WIDTH = 856
        const val CARD_HEIGHT = 540

        /**
         * [ID_NUMBER] with the check digit 1 instead of 0, so it fails the checksum.
         *
         * 把 [ID_NUMBER] 的校验位 0 改为 1，因此无法通过校验。
         */
        const val BAD_CHECKSUM_ID = "990101199001011231"

        const val TIMEOUT_NANOS = 15_000_000_000L

        fun line(text: String, left: Int, top: Int, right: Int, bottom: Int) = TextLine(
            text,
            0.95f,
            Quad.fromRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
        )
    }
}
