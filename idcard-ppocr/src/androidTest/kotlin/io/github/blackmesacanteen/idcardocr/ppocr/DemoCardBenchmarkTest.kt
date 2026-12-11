package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.blackmesacanteen.idcardocr.core.idcard.Gender
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.random.Random

/**
 * On-device benchmark of the whole engine (detection, post-processing, recognition) on the demo
 * card (`testdata/demo-card`, the single ID card image allowed in the repository), and a check
 * that the printed fields are read as in its hand-written ground truth.
 *
 * Compares ONNX Runtime settings: the CPU provider with 2, 4 and 6 threads, and the XNNPACK
 * provider for detection with 2, 4 and 6 threads (ONNX Runtime's own pool at 1 thread, as its
 * documentation recommends; recognition stays on the CPU provider because it crashes under
 * XNNPACK, see [PpOcrPipeline]). Each setting runs [RUNS] times after [WARM_UP] warm-up runs
 * on the card scaled to the rectifier's 856 × 540; per-stage median and 90th percentile go to
 * logcat (tag [TAG]). Only numbers are logged: never recognised text. Run with
 * `./gradlew :idcard-ppocr:connectedDebugAndroidTest` on an arm64 device.
 *
 * 在设备上对整个引擎（检测、后处理、识别）在演示证件（`testdata/demo-card`，仓库中唯一允许的身份证
 * 图片）上做基准测试，并检查卡面字段的识别结果与手工标注一致。
 *
 * 比较 ONNX Runtime 的不同设置：CPU 提供程序 2、4、6 线程，以及检测使用 XNNPACK 提供程序 2、4、6 线程
 * （ONNX Runtime 自身线程池为 1 个线程，按其文档建议；识别仍使用 CPU 提供程序，因为它在 XNNPACK 下
 * 会崩溃，见 [PpOcrPipeline]）。每种设置在缩放到矫正器输出
 * 尺寸 856 × 540 的卡片上先预热 [WARM_UP] 次，再运行 [RUNS] 次；各阶段的中位数和第 90 百分位数写入
 * logcat（标签 [TAG]）。日志只含数字，从不记录识别出的文本。在 arm64 设备上用
 * `./gradlew :idcard-ppocr:connectedDebugAndroidTest` 运行。
 */
@RunWith(AndroidJUnit4::class)
class DemoCardBenchmarkTest {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    private var host: android.app.Activity? = null

    /**
     * Starts the blank activity of the test manifest, so the process runs in the foreground.
     *
     * 启动测试 manifest 中的空白 activity，使进程在前台运行。
     */
    @org.junit.Before
    fun startForegroundHost() {
        val intent = android.content.Intent(context, android.app.Activity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        host = InstrumentationRegistry.getInstrumentation().startActivitySync(intent)
    }

    @org.junit.After
    fun stopForegroundHost() {
        host?.finish()
        host = null
    }

    private class Setting(val label: String, val threads: Int, val xnnpackDetection: Boolean = false)

    private fun loadCard(): Bitmap =
        context.assets.open("demo-card/front.png").use { BitmapFactory.decodeStream(it) }
            ?: error("demo card not decodable")

    private fun groundTruth(): JSONObject =
        JSONObject(context.assets.open("demo-card/front.json").use { it.readBytes().toString(Charsets.UTF_8) })

    private fun pipeline(setting: Setting): PpOcrPipeline {
        OpenCvNative.ensureLoaded()
        val assets = targetContext.assets
        return PpOcrPipeline(
            detModel = assets.open(PpOcrEngine.DET_MODEL_ASSET).use { it.readBytes() },
            recModel = assets.open(PpOcrEngine.REC_MODEL_ASSET).use { it.readBytes() },
            dictionary = CtcDecoder.parseDictionary(
                assets.open(PpOcrEngine.DICTIONARY_ASSET).use { it.readBytes().toString(Charsets.UTF_8) },
            ),
            threads = setting.threads,
            dropScore = PpOcrEngine.DEFAULT_DROP_SCORE,
            xnnpackDetection = setting.xnnpackDetection,
        )
    }

    private fun run(pipeline: PpOcrPipeline, image: Bitmap): List<TextLine> {
        val bgr = bitmapToBgr(image)
        try {
            return pipeline.run(bgr)
        } finally {
            bgr.release()
        }
    }

    /**
     * Fields of [card] against the ground truth; the ID number must be kept as invalid text with a
     * checksum error. Failure messages name the field only.
     *
     * 将 [card] 的字段与标准答案比较；身份号码必须作为无效文本保留，且错误为校验位不符。失败信息只
     * 包含字段名。
     */
    private fun assertMatchesGroundTruth(card: IdCardFront, label: String) {
        val truth = groundTruth()
        fun check(field: String, ok: Boolean) {
            if (!ok) throw AssertionError("$label: field $field differs from the ground truth")
        }
        check("name", card.name == truth.getString("name"))
        val gender = when (truth.getString("gender")) {
            "男" -> Gender.MALE
            "女" -> Gender.FEMALE
            else -> null
        }
        check("gender", card.gender == gender)
        check("ethnicity", card.ethnicity == truth.getString("ethnicity"))
        check("birth", card.birthDate == LocalDate.of(1140, 5, 28))
        check("address", card.address == truth.getString("address"))
        check("idNumber", card.idNumber == null)
        check("invalidIdNumber.text", card.invalidIdNumber?.text == truth.getString("id_number"))
        check(
            "invalidIdNumber.error",
            card.invalidIdNumber?.error == IdNumberError.valueOf(truth.getString("id_number_error")),
        )
    }

    private fun parser() = IdCardFrontParser(clock = java.time.Clock.systemUTC())

    @Test
    fun readsThePrintedFieldsAtSourceAndRectifiedSize() {
        val card = loadCard()
        val rectified = Bitmap.createScaledBitmap(card, RECTIFIED_WIDTH, RECTIFIED_HEIGHT, true)
        PpOcrEngine(targetContext).use { engine ->
            assertMatchesGroundTruth(parser().parse(engine.recognize(card)), "source")
            assertMatchesGroundTruth(parser().parse(engine.recognize(rectified)), "rectified")
        }
        rectified.recycle()
        card.recycle()
    }

    @Test
    fun benchmarkBackendsAndThreads() {
        val card = loadCard()
        val input = Bitmap.createScaledBitmap(card, RECTIFIED_WIDTH, RECTIFIED_HEIGHT, true)
        val settings = listOf(
            Setting("cpu-4 (current)", 4),
            Setting("cpu-2", 2),
            Setting("cpu-6", 6),
            Setting("xnnpack-det-2", 2, xnnpackDetection = true),
            Setting("xnnpack-det-4", 4, xnnpackDetection = true),
            Setting("xnnpack-det-6", 6, xnnpackDetection = true),
        )
        var baseline: List<String>? = null
        for (setting in settings) {
            pipeline(setting).use { pipeline ->
                repeat(WARM_UP) { run(pipeline, input) }
                val timings = ArrayList<OcrStageTimings>(RUNS)
                val totals = ArrayList<Long>(RUNS)
                val inference = ArrayList<Long>(RUNS)
                val decode = ArrayList<Long>(RUNS)
                var lines: List<TextLine> = emptyList()
                repeat(RUNS) {
                    val start = System.nanoTime()
                    lines = run(pipeline, input)
                    totals += (System.nanoTime() - start) / 1_000_000
                    timings += pipeline.lastTimings
                    inference += pipeline.lastRecInferenceNanos / 1_000_000
                    decode += pipeline.lastRecDecodeNanos / 1_000_000
                }
                logStats(setting.label, timings, totals)
                Log.i(
                    TAG,
                    "setting=${setting.label} rec split ms median/p90: inference=${median(inference)}/" +
                        "${percentile(inference, 0.9)} copyAndDecode=${median(decode)}/${percentile(decode, 0.9)}",
                )
                assertMatchesGroundTruth(parser().parse(lines), setting.label)
                val texts = lines.map { it.text }
                // Same text as the current setting (compared in memory, never logged).
                // 与当前设置的文本相同（只在内存中比较，从不记录）。
                val reference = baseline ?: texts.also { baseline = it }
                Log.i(TAG, "setting=${setting.label} sameTextAsCurrent=${reference == texts}")
            }
        }
        input.recycle()
        card.recycle()
    }

    /**
     * Line counts and recogniser widths on capture-like variants generated here (never stored),
     * and the trend of the recognition time over many runs in a row on one input.
     *
     * 在此生成的类似拍摄条件的变体（从不保存）上的行数与识别宽度，以及同一输入连续多次运行时识别
     * 耗时的变化趋势。
     */
    @Test
    fun lineCountsAndRecTrend() {
        val card = loadCard()
        val variants = linkedMapOf(
            "source-432x275" to card.copy(Bitmap.Config.ARGB_8888, false),
            "rectified-856x540" to Bitmap.createScaledBitmap(card, RECTIFIED_WIDTH, RECTIFIED_HEIGHT, true),
            "rectified-noise" to noisy(Bitmap.createScaledBitmap(card, RECTIFIED_WIDTH, RECTIFIED_HEIGHT, true)),
            "guide-crop-on-grey" to onBackground(card, Color.rgb(120, 118, 112)),
            "guide-crop-on-texture" to onBackground(card, null),
        )
        pipeline(Setting("cpu-4", 4)).use { pipeline ->
            for ((label, image) in variants) {
                repeat(WARM_UP) { run(pipeline, image) }
                val lines = run(pipeline, image)
                val t = pipeline.lastTimings
                // Per-line recogniser width at height 48 (numbers only), sorted.
                // 每行在高度 48 下的识别宽度（只有数字），已排序。
                val widths = lines.map { kotlin.math.ceil(48.0 * (it.box.maxX - it.box.minX) / it.box.height).toInt() }.sorted()
                Log.i(
                    TAG,
                    "variant=$label size=${image.width}x${image.height} detected=${t.detectedLines} " +
                        "recognized=${t.recognizedLines} dropped=${t.detectedLines - t.recognizedLines} " +
                        "batches=${t.recBatches} recInputWidth=${t.recInputWidth} rec=${t.recMillis} " +
                        "lineWidths=$widths",
                )
                image.recycle()
            }
            val input = Bitmap.createScaledBitmap(card, RECTIFIED_WIDTH, RECTIFIED_HEIGHT, true)
            val rec = ArrayList<Long>()
            val det = ArrayList<Long>()
            repeat(TREND_RUNS) {
                run(pipeline, input)
                rec += pipeline.lastTimings.recMillis
                det += pipeline.lastTimings.detMillis
            }
            val chunks = rec.chunked(TREND_RUNS / 6).map { median(it) }
            val detChunks = det.chunked(TREND_RUNS / 6).map { median(it) }
            Log.i(TAG, "trend runs=$TREND_RUNS recMedianPerSixth=$chunks detMedianPerSixth=$detChunks")
            input.recycle()
        }
        card.recycle()
    }

    /**
     * [image] with Gaussian-like sensor noise (sigma about 8 grey levels) and a 3 × 3 box blur, in
     * place.
     *
     * 在 [image] 上原地加入类似高斯的传感器噪声（标准差约 8 个灰度级）和 3 × 3 均值模糊。
     */
    private fun noisy(image: Bitmap): Bitmap {
        val mutable = image.copy(Bitmap.Config.ARGB_8888, true)
        image.recycle()
        val w = mutable.width
        val h = mutable.height
        val px = IntArray(w * h)
        mutable.getPixels(px, 0, w, 0, 0, w, h)
        val random = Random(42)
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var r = 0; var g = 0; var b = 0; var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = (x + dx).coerceIn(0, w - 1)
                val yy = (y + dy).coerceIn(0, h - 1)
                val c = px[yy * w + xx]
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
            }
            val noise = ((random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5) * 16).toInt()
            out[y * w + x] = Color.rgb(
                (r / n + noise).coerceIn(0, 255),
                (g / n + noise).coerceIn(0, 255),
                (b / n + noise).coerceIn(0, 255),
            )
        }
        mutable.setPixels(out, 0, w, 0, 0, w, h)
        return mutable
    }

    /**
     * The card scaled to about 650 px wide (its size in the app's 1280 × 720 analysis frame)
     * inside a guide crop with an 8 % margin, on a flat grey ([colour]) or a generated fine
     * stripe texture (null), like the crop the app passes on when the rectifier finds no card.
     *
     * 把卡片缩放到约 650 px 宽（即在应用 1280 × 720 分析帧中的大小），放入带 8% 边距的取景框裁剪中，
     * 背景为纯灰色（[colour]）或生成的细条纹纹理（null），与矫正器找不到卡片时应用传入的裁剪类似。
     */
    private fun onBackground(card: Bitmap, colour: Int?): Bitmap {
        val cardWidth = 650f
        val cardHeight = cardWidth * card.height / card.width
        val margin = 0.08f
        val w = (cardWidth * (1 + 2 * margin)).toInt()
        val h = (cardHeight * (1 + 2 * margin)).toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (colour != null) {
            canvas.drawColor(colour)
        } else {
            canvas.drawColor(Color.rgb(150, 130, 105))
            val paint = Paint().apply { color = Color.rgb(110, 92, 70); strokeWidth = 2f }
            var x = -h.toFloat()
            while (x < w) {
                canvas.drawLine(x, 0f, x + h, h.toFloat(), paint)
                x += 7f
            }
        }
        val left = cardWidth * margin
        val top = cardHeight * margin
        canvas.drawBitmap(card, null, RectF(left, top, left + cardWidth, top + cardHeight), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun logStats(label: String, timings: List<OcrStageTimings>, totals: List<Long>) {
        fun stat(values: List<Long>) = "${median(values)}/${percentile(values, 0.9)}"
        val t = timings.last()
        Log.i(
            TAG,
            "setting=$label runs=${timings.size} ms median/p90: det=${stat(timings.map { it.detMillis })} " +
                "post=${stat(timings.map { it.postprocessMillis })} rec=${stat(timings.map { it.recMillis })} " +
                "total=${stat(totals)} detected=${t.detectedLines} recognized=${t.recognizedLines} " +
                "batches=${t.recBatches} recInputWidth=${t.recInputWidth}",
        )
    }

    private fun median(values: List<Long>): Long = percentile(values, 0.5)

    private fun percentile(values: List<Long>, p: Double): Long {
        val sorted = values.sorted()
        val index = kotlin.math.ceil(p * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }

    private companion object {
        const val TAG = "DemoCardBenchmark"
        const val RECTIFIED_WIDTH = 856
        const val RECTIFIED_HEIGHT = 540
        const val WARM_UP = 3
        const val RUNS = 20
        const val TREND_RUNS = 60
    }
}
