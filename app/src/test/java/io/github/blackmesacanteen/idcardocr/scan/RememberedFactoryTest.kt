package io.github.blackmesacanteen.idcardocr.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RememberedFactoryTest {
    @Test
    fun `creates once and reuses the value`() {
        var calls = 0
        val factory = RememberedFactory { calls++; "value" }
        assertEquals(RememberedFactory.Outcome.Ready("value"), factory.get())
        assertEquals(RememberedFactory.Outcome.Ready("value"), factory.get())
        assertEquals(1, calls)
    }

    @Test
    fun `remembers a failure without calling create again`() {
        var calls = 0
        val error = IllegalStateException("no models")
        val factory = RememberedFactory<String> { calls++; throw error }
        val first = factory.get() as RememberedFactory.Outcome.Failed
        assertSame(error, first.error)
        assertTrue(first.isNew)
        repeat(3) {
            val again = factory.get() as RememberedFactory.Outcome.Failed
            assertSame(error, again.error)
            assertEquals(false, again.isNew)
        }
        assertEquals(1, calls)
    }

    @Test
    fun `catches a native library that cannot be loaded`() {
        val factory = RememberedFactory<String> { throw UnsatisfiedLinkError("libx") }
        assertTrue(factory.get() is RememberedFactory.Outcome.Failed)
    }

    @Test
    fun `retry tries again and can succeed`() {
        var fail = true
        var calls = 0
        val factory = RememberedFactory { calls++; if (fail) throw IllegalStateException() else "value" }
        assertTrue(factory.get() is RememberedFactory.Outcome.Failed)
        fail = false
        assertTrue(factory.get() is RememberedFactory.Outcome.Failed)
        factory.retry()
        assertEquals(RememberedFactory.Outcome.Ready("value"), factory.get())
        assertEquals(2, calls)
    }

    @Test
    fun `take removes the value`() {
        var calls = 0
        val factory = RememberedFactory { calls++; "value$calls" }
        factory.get()
        assertEquals("value1", factory.take())
        assertNull(factory.take())
        assertEquals(RememberedFactory.Outcome.Ready("value2"), factory.get())
    }
}
