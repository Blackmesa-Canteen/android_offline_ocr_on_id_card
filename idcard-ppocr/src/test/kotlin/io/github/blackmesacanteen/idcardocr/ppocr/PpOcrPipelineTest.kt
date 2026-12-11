package io.github.blackmesacanteen.idcardocr.ppocr

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import java.io.File

/**
 * End-to-end smoke test of the whole pipeline with the real PP-OCRv5 models (desktop ONNX Runtime
 * and OpenCV on the JVM) on rendered plain text lines (tools/render_text_sample.py).
 *
 * 使用真实 PP-OCRv5 模型（JVM 上的桌面版 ONNX Runtime 和 OpenCV）对渲染出的普通文本行
 * （tools/render_text_sample.py）做整条流水线的端到端冒烟测试。
 */
class PpOcrPipelineTest {
    companion object {
        private lateinit var pipeline: PpOcrPipeline

        @JvmStatic
        @BeforeClass
        fun setUp() {
            JvmOpenCv.load()
            val dir = modelsDir()
            pipeline = PpOcrPipeline(
                detModel = File(dir, PpOcrEngine.DET_MODEL_ASSET).readBytes(),
                recModel = File(dir, PpOcrEngine.REC_MODEL_ASSET).readBytes(),
                dictionary = CtcDecoder.parseDictionary(File(dir, PpOcrEngine.DICTIONARY_ASSET).readText()),
                threads = 2,
                dropScore = PpOcrEngine.DEFAULT_DROP_SCORE,
            )
        }

        @JvmStatic
        @AfterClass
        fun tearDown() = pipeline.close()
    }

    @Test
    fun `reads rendered text lines in reading order`() {
        val image = readImage("text-lines.png")
        val lines = try {
            pipeline.run(image)
        } finally {
            image.release()
        }
        // The fixture is plain text, so printing it is fine here (never do this with real data).
        // 测试数据是普通文本，因此这里可以打印（真实数据切勿如此）。
        println("lines: " + lines.map { "${it.text} ${"%.3f".format(it.confidence)} ${it.box}" })
        println("timings: ${pipeline.lastTimings}")
        // Spaces between Chinese and Latin text are not reliably recognised (the model may or may
        // not emit them), so they are ignored here.
        // 中文与拉丁文字之间的空格不能被稳定识别（模型可能输出也可能不输出），因此这里忽略空格。
        assertEquals(
            listOf("测试文字ABC123", "离线识别2026", "HelloOCR7890"),
            lines.map { it.text.replace(" ", "") },
        )
        assertEquals("Hello OCR 7890", lines[2].text)
        lines.forEachIndexed { i, line ->
            assertTrue(line.confidence in 0.9f..1f)
            // Rows start at y = 30 + 75 i (top of the glyph box) and are 36 px fonts at x = 40.
            // 各行起点 y = 30 + 75 i（字形框顶部），字号 36 px，x = 40。
            val centerY = line.box.centerY
            assertTrue("line $i centre $centerY", centerY in (30f + 75 * i)..(30f + 75 * i + 50))
            assertTrue(line.box.minX in 20f..60f)
            assertTrue(line.box.topLeft.x < line.box.topRight.x && line.box.topLeft.y < line.box.bottomLeft.y)
        }
    }

    @Test
    fun `blank image gives no lines`() {
        val white = Mat(540, 856, CvType.CV_8UC3, Scalar(255.0, 255.0, 255.0))
        try {
            assertEquals(emptyList<Any>(), pipeline.run(white))
        } finally {
            white.release()
        }
    }

    @Test
    fun `recognition model matches the dictionary`() {
        // 18,383 entries + blank + space. / 18,383 个条目 + 空白 + 空格。
        val dictionary = CtcDecoder.parseDictionary(File(modelsDir(), PpOcrEngine.DICTIONARY_ASSET).readText())
        assertEquals(18_383, dictionary.size)
        assertEquals(18_385, CtcDecoder(dictionary).classCount)
    }
}
