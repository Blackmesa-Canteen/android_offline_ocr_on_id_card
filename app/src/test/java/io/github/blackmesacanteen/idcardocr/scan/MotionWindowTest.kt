package io.github.blackmesacanteen.idcardocr.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The threshold and time window of [MotionWindow], with a fake clock and fake samples.
 *
 * 用假时钟和假样本测试 [MotionWindow] 的阈值和时间窗口。
 */
class MotionWindowTest {
    private var now = 10_000_000_000L
    private val window = MotionWindow(threshold = 0.35f, windowNanos = 150_000_000L, nowNanos = { now })

    @Test
    fun `steady without samples`() {
        assertTrue(window.isSteady())
        assertFalse(window.isSkipping())
    }

    @Test
    fun `samples at or below the threshold are steady`() {
        window.onSample(0.1f)
        window.onSample(0.35f)
        assertTrue(window.isSteady())
        assertEquals(0.35f, window.latest)
    }

    @Test
    fun `a fast sample makes the next 150 ms unsteady`() {
        window.onSample(0.6f)
        now += 20_000_000L
        window.onSample(0.05f)
        assertFalse(window.isSteady())
        assertTrue(window.isSkipping())
        now += 130_000_000L
        assertFalse(window.isSteady())
        now += 1
        assertTrue(window.isSteady())
    }

    @Test
    fun `the skip indicator fades after half a second`() {
        window.onSample(1f)
        assertFalse(window.isSteady())
        now += 500_000_000L
        assertTrue(window.isSkipping())
        now += 1
        assertFalse(window.isSkipping())
    }

    @Test
    fun `clear forgets the samples`() {
        window.onSample(1f)
        window.clear()
        assertTrue(window.isSteady())
        assertEquals(0f, window.latest)
    }
}
