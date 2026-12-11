package io.github.blackmesacanteen.idcardocr.ppocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device checks of the Android adapters (Bitmap conversion, native libraries, assets), which
 * the JVM tests cannot cover. Uses only drawn text and shapes. Run with
 * `./gradlew :idcard-ppocr:connectedDebugAndroidTest` on an arm64 device.
 *
 * 在设备上检查 Android 适配层（Bitmap 转换、原生库、assets），这些是 JVM 测试覆盖不到的。只使用
 * 绘制的文字和图形。在 arm64 设备上用 `./gradlew :idcard-ppocr:connectedDebugAndroidTest` 运行。
 */
@RunWith(AndroidJUnit4::class)
class PpOcrOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun recognizesDrawnText() {
        val bitmap = Bitmap.createBitmap(640, 160, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("Hello OCR 7890", 40f, 100f, Paint().apply { color = Color.BLACK; textSize = 48f; isAntiAlias = true })
        }
        PpOcrEngine(context).use { engine ->
            val lines = engine.recognize(bitmap)
            assertEquals(listOf("HelloOCR7890"), lines.map { it.text.replace(" ", "") })
            assertTrue(lines[0].box.minX in 20f..60f)
        }
        assertTrue(!bitmap.isRecycled)
        bitmap.recycle()
    }

    @Test
    fun rectifiesADrawnQuadrilateral() {
        val frame = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
        Canvas(frame).apply {
            drawColor(Color.rgb(50, 60, 70))
            val path = Path().apply {
                moveTo(200f, 150f)
                lineTo(1080f, 180f)
                lineTo(1050f, 700f)
                lineTo(230f, 660f)
                close()
            }
            drawPath(path, Paint().apply { color = Color.rgb(215, 210, 205); isAntiAlias = true })
        }
        val card = OpenCvCardRectifier().rectify(frame)
        assertNotNull(card)
        assertEquals(856, card!!.bitmap.width)
        assertEquals(540, card.bitmap.height)
        val corners = requireNotNull(card.corners)
        assertTrue(kotlin.math.abs(corners.topLeft.x - 200f) <= 6f && kotlin.math.abs(corners.topLeft.y - 150f) <= 6f)
        assertTrue(OpenCvQualityGate().check(card.bitmap).hint != io.github.blackmesacanteen.idcardocr.scanner.FrameHint.GLARE)
        card.bitmap.recycle()
        frame.recycle()
    }
}
