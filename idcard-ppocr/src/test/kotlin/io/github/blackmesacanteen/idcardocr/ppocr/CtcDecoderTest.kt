package io.github.blackmesacanteen.idcardocr.ppocr

import org.junit.Assert.assertEquals
import org.junit.Test

class CtcDecoderTest {
    // Classes: 0 blank, 1 "甲", 2 "乙", 3 "🇨🇳" (two code points), 4 space.
    // 类别：0 空白，1 "甲"，2 "乙"，3 "🇨🇳"（两个码点），4 空格。
    private val decoder = CtcDecoder(listOf("甲", "乙", "🇨🇳"))

    /**
     * One-hot-ish rows: the given class gets [p], the rest share the remainder.
     *
     * 近似独热的行：指定类别概率为 [p]，其余类别平分剩余概率。
     */
    private fun steps(vararg classAndP: Pair<Int, Float>): FloatArray {
        val n = decoder.classCount
        val out = FloatArray(classAndP.size * n)
        classAndP.forEachIndexed { t, (c, p) ->
            for (k in 0 until n) out[t * n + k] = (1f - p) / (n - 1)
            out[t * n + c] = p
        }
        return out
    }

    @Test
    fun `class count is blank plus dictionary plus space`() {
        assertEquals(5, decoder.classCount)
    }

    @Test
    fun `collapses repeats and drops blanks`() {
        val probs = steps(1 to 0.9f, 1 to 0.8f, 0 to 0.99f, 1 to 0.7f, 2 to 0.6f, 2 to 0.5f)
        val (text, confidence) = decoder.decode(probs, 6)
        assertEquals("甲甲乙", text)
        // Mean of the first step of each kept run: 0.9, 0.7, 0.6.
        // 每段保留的第一步的平均值：0.9、0.7、0.6。
        assertEquals((0.9 + 0.7 + 0.6) / 3, confidence.toDouble(), 1e-6)
    }

    @Test
    fun `last class is a space and entries may be several code points`() {
        val (text, _) = decoder.decode(steps(3 to 0.9f, 4 to 0.9f, 2 to 0.9f), 3)
        assertEquals("🇨🇳 乙", text)
    }

    @Test
    fun `all blank gives empty text and zero confidence`() {
        val (text, confidence) = decoder.decode(steps(0 to 0.9f, 0 to 0.9f), 2)
        assertEquals("", text)
        assertEquals(0f, confidence)
    }

    @Test
    fun `ties go to the lowest index like numpy argmax`() {
        val n = decoder.classCount
        val probs = FloatArray(n) { 0f }.also { it[1] = 0.5f; it[2] = 0.5f }
        assertEquals("甲", decoder.decode(probs, 1).first)
    }

    @Test
    fun `decodes at an offset`() {
        val probs = steps(2 to 0.9f, 1 to 0.9f)
        assertEquals("甲", decoder.decode(probs, 1, offset = decoder.classCount).first)
    }

    @Test
    fun `parses a dictionary like PaddleOCR`() {
        assertEquals(listOf("a", "b", " "), CtcDecoder.parseDictionary("a\nb\n \n"))
        assertEquals(listOf("a", "b"), CtcDecoder.parseDictionary("a\r\nb"))
        assertEquals(listOf("🇨🇳", "x"), CtcDecoder.parseDictionary("🇨🇳\nx\n"))
    }
}
