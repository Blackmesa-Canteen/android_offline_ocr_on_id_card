package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.blackmesacanteen.idcardocr.core.idcard.BackWarning
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.Gender
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.core.idcard.ValidityEnd
import io.github.blackmesacanteen.idcardocr.scanner.FallbackCardRectifier
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.IdCardScanner
import io.github.blackmesacanteen.idcardocr.scanner.ScanMode
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.random.Random

/**
 * End-to-end tests of the scan pipeline the app uses (PP-OCRv5 engine, OpenCV rectifier with
 * fallback, OpenCV quality gate, [IdCardScanner]) on the fictional demo card in
 * `testdata/demo-card/`.
 *
 * Each frame is generated at test time like a crop around the on-screen guide: the card on a dark
 * background with a small random rotation and scale (fixed seed). Nothing generated is stored.
 * The demo card's ID number fails the checksum on purpose, so the front never completes; the back
 * completes with three warnings. Assertions compare with the ground truth in memory and never log
 * recognised text.
 *
 * 在 `testdata/demo-card/` 中的虚构演示证件上，对 app 所用的扫描流程（PP-OCRv5 引擎、带降级的
 * OpenCV 矫正器、OpenCV 质量门、[IdCardScanner]）做端到端测试。
 *
 * 每一帧在测试时生成，模拟屏幕取景框周围的裁剪：卡片放在深色背景上，带少量随机旋转和缩放（固定
 * 随机种子）。生成的内容一律不保存。演示证件的身份号码故意不通过校验，因此正面永远不会完成；背面会
 * 完成并带有三个警告。断言只在内存中与标准答案比较，从不记录识别出的文字。
 */
@RunWith(AndroidJUnit4::class)
class DemoCardEndToEndTest {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
    private var host: android.app.Activity? = null

    // A foreground activity keeps the CPU at app speed, as in DemoCardBenchmarkTest.
    // 前台 activity 使 CPU 保持 app 运行时的速度，与 DemoCardBenchmarkTest 相同。
    @Before
    fun startForegroundHost() {
        val intent = android.content.Intent(context, android.app.Activity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        host = InstrumentationRegistry.getInstrumentation().startActivitySync(intent)
    }

    @After
    fun stopForegroundHost() {
        host?.finish()
        host = null
    }

    private fun asset(name: String): Bitmap =
        context.assets.open("demo-card/$name").use { BitmapFactory.decodeStream(it) } ?: error("$name not decodable")

    private fun truth(name: String): JSONObject =
        JSONObject(context.assets.open("demo-card/$name").use { it.readBytes().toString(Charsets.UTF_8) })

    private fun scanner(mode: ScanMode) = IdCardScanner(
        engine = PpOcrEngine(targetContext),
        rectifier = FallbackCardRectifier(OpenCvCardRectifier()),
        qualityGate = OpenCvQualityGate(),
        mode = mode,
        timeoutMillis = Long.MAX_VALUE,
    )

    /**
     * Feeds [count] generated frames of [card] and returns every progress.
     *
     * 输入 [count] 帧由 [card] 生成的画面，返回每一帧的进度。
     */
    private fun feed(scanner: IdCardScanner, card: Bitmap, count: Int, random: Random): List<ScanProgress> =
        List(count) {
            val frame = frameOf(card, random)
            try {
                scanner.process(frame)
            } finally {
                frame.recycle()
            }
        }

    @Test
    fun frontShowsEveryPrintedFieldAndFlagsTheInvalidIdNumber() {
        val card = asset("front.png")
        val truth = truth("front.json")
        scanner(ScanMode.FRONT).use { scanner ->
            val progress = feed(scanner, card, FRAMES, Random(SEED))
            assertTrue("the front must not complete", progress.none { it is ScanProgress.Complete })
            val last = progress.filterIsInstance<ScanProgress.InProgress>().last()
            val read = last.partial.card
            assertTrue("name", read.name == truth.getString("name"))
            assertEquals(Gender.MALE, read.gender)
            assertTrue("ethnicity", read.ethnicity == truth.getString("ethnicity"))
            assertEquals(LocalDate.of(1140, 5, 28), read.birthDate)
            assertTrue("address", read.address == truth.getString("address"))
            assertNull(read.idNumber)
            assertTrue("invalid ID text", read.invalidIdNumber?.text == truth.getString("id_number"))
            assertEquals(IdNumberError.CHECKSUM, read.invalidIdNumber?.error)
        }
        card.recycle()
    }

    @Test
    fun backCompletesWithItsWarnings() {
        val card = asset("back.png")
        val truth = truth("back.json")
        scanner(ScanMode.BACK).use { scanner ->
            val done = feed(scanner, card, FRAMES, Random(SEED)).filterIsInstance<ScanProgress.Complete>().first()
            val back = done.back ?: error("no back in the result")
            assertTrue("authority", back.issuingAuthority == truth.getString("issuing_authority"))
            assertEquals(LocalDate.of(1140, 5, 28), back.validity?.start)
            assertEquals(ValidityEnd.OnDate(LocalDate.of(1207, 10, 3)), back.validity?.end)
            val expected = truth.getJSONArray("warnings").let { array ->
                (0 until array.length()).map { BackWarning.valueOf(array.getString(it)) }.toSet()
            }
            assertEquals(expected, back.warnings)
            assertNull(done.card)
        }
        card.recycle()
    }

    @Test
    fun bothModeAsksToTurnTheCardAfterTheBack() {
        val front = asset("front.png")
        val back = asset("back.png")
        val random = Random(SEED)
        scanner(ScanMode.BOTH).use { scanner ->
            val sideDone = feed(scanner, back, FRAMES, random).filterIsInstance<ScanProgress.SideComplete>().first()
            assertEquals(CardSide.BACK, sideDone.side)
            assertEquals(CardSide.FRONT, sideDone.next)
            // The back again is rejected: it is done.
            // 再次出示背面会被拒绝：背面已完成。
            assertTrue(feed(scanner, back, 2, random).all { it == ScanProgress.Rejected(FrameHint.TURN_CARD) })
            val onFront = feed(scanner, front, 2, random).filterIsInstance<ScanProgress.InProgress>().last()
            assertEquals(CardSide.FRONT, onFront.side)
            assertTrue("back kept", onFront.completed.back != null)
        }
        front.recycle()
        back.recycle()
    }

    @Test
    fun wrongSideAsksToTurnTheCard() {
        val front = asset("front.png")
        scanner(ScanMode.BACK).use { scanner ->
            assertTrue(feed(scanner, front, 2, Random(SEED)).all { it == ScanProgress.Rejected(FrameHint.TURN_CARD) })
        }
        front.recycle()
    }

    /**
     * The card at [CARD_WIDTH] px on a dark background with an 8% margin, as the app crops around
     * its guide, turned by up to ±[MAX_ROTATION] degrees and scaled by up to ±[MAX_SCALE].
     *
     * 卡片以 [CARD_WIDTH] 像素宽放在留有 8% 边距的深色背景上（与 app 在取景框周围的裁剪一致），
     * 旋转至多 ±[MAX_ROTATION] 度，缩放至多 ±[MAX_SCALE]。
     */
    private fun frameOf(card: Bitmap, random: Random): Bitmap {
        val cardHeight = CARD_WIDTH * card.height / card.width
        val width = (CARD_WIDTH * (1 + 2 * MARGIN)).toInt()
        val height = (cardHeight * (1 + 2 * MARGIN)).toInt()
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(40, 38, 36))
        val scale = CARD_WIDTH / card.width * (1 + (random.nextFloat() * 2 - 1) * MAX_SCALE)
        val matrix = Matrix().apply {
            postTranslate(-card.width / 2f, -card.height / 2f)
            postScale(scale, scale)
            postRotate((random.nextFloat() * 2 - 1) * MAX_ROTATION)
            postTranslate(width / 2f, height / 2f)
        }
        canvas.drawBitmap(card, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private companion object {
        const val SEED = 20261211
        const val FRAMES = 8
        const val CARD_WIDTH = 650f
        const val MARGIN = 0.08f
        const val MAX_ROTATION = 4f
        const val MAX_SCALE = 0.05f
    }
}
