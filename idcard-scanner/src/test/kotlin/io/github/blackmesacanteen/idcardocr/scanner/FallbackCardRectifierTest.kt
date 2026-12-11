package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class FallbackCardRectifierTest {
    /**
     * `Bitmap` has no usable constructor in the unit-test android.jar, so these placeholder
     * instances are allocated without one. They are only compared by identity, never used.
     *
     * 单元测试用的 android.jar 中 `Bitmap` 没有可用的构造函数，因此这些占位实例不经构造函数分配。
     * 它们只用于按引用比较，从不实际使用。
     */
    private fun placeholderBitmap(): Bitmap {
        val field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val allocate = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
        return allocate.invoke(unsafe, Bitmap::class.java) as Bitmap
    }

    private class FakeRectifier(private val result: RectifiedCard?) : CardRectifier, AutoCloseable {
        var calls = 0
        var closes = 0
        var failOnClose = false

        override fun rectify(frame: Bitmap): RectifiedCard? {
            calls++
            return result
        }

        override fun close() {
            closes++
            if (failOnClose) throw IllegalStateException("close failed")
        }
    }

    private val frame = placeholderBitmap()

    @Test
    fun `uses the primary result when there is one`() {
        val card = RectifiedCard(placeholderBitmap())
        val primary = FakeRectifier(card)
        val fallback = FakeRectifier(RectifiedCard(placeholderBitmap()))
        assertSame(card, FallbackCardRectifier(primary, fallback).rectify(frame))
        assertEquals(0, fallback.calls)
    }

    @Test
    fun `falls back when the primary finds no card`() {
        val card = RectifiedCard(placeholderBitmap())
        val fallback = FakeRectifier(card)
        assertSame(card, FallbackCardRectifier(FakeRectifier(null), fallback).rectify(frame))
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `default fallback returns the frame itself, so the scanner does not recycle it`() {
        val result = FallbackCardRectifier(FakeRectifier(null)).rectify(frame)
        assertSame(frame, result!!.bitmap)
        assertNull(result.corners)
    }

    @Test
    fun `null when neither finds a card`() {
        assertNull(FallbackCardRectifier(FakeRectifier(null), FakeRectifier(null)).rectify(frame))
    }

    @Test
    fun `close closes both, each once, and rethrows the first failure`() {
        val primary = FakeRectifier(null).apply { failOnClose = true }
        val fallback = FakeRectifier(null)
        try {
            FallbackCardRectifier(primary, fallback).close()
            fail("expected the primary's failure")
        } catch (e: IllegalStateException) {
            assertEquals("close failed", e.message)
        }
        assertEquals(1, primary.closes)
        assertEquals(1, fallback.closes)

        val same = FakeRectifier(null)
        FallbackCardRectifier(same, same).close()
        assertEquals(1, same.closes)
    }

    @Test
    fun `the scanner closes the rectifiers through the decorator`() {
        val primary = FakeRectifier(null)
        val pipeline = ScanPipeline<Any>(
            rectify = { CardImage(it, false, 1, 1) },
            checkQuality = { FrameQuality.ACCEPTED },
            recognize = { emptyList() },
            release = {},
            parser = io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFrontParser(),
            voter = io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter(),
            closeables = listOf(FallbackCardRectifier(primary)).filterIsInstance<AutoCloseable>(),
        )
        pipeline.close()
        assertEquals(1, primary.closes)
    }
}
