package io.github.blackmesacanteen.idcardocr.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTuningTest {
    @Test
    fun `a fixed 30 fps range is preferred`() {
        assertEquals(30 to 30, CameraTuning.chooseFpsRange(listOf(15 to 30, 30 to 30, 7 to 60, 60 to 60)))
    }

    @Test
    fun `otherwise the lowest fixed range above 30`() {
        assertEquals(60 to 60, CameraTuning.chooseFpsRange(listOf(15 to 30, 60 to 60, 120 to 120)))
    }

    @Test
    fun `otherwise the range with the highest lower bound up to 30`() {
        assertEquals(24 to 30, CameraTuning.chooseFpsRange(listOf(15 to 30, 24 to 30, 7 to 30, 24 to 60)))
        assertEquals(15 to 24, CameraTuning.chooseFpsRange(listOf(15 to 24)))
    }

    @Test
    fun `nothing is requested without ranges`() {
        assertNull(CameraTuning.chooseFpsRange(emptyList()))
    }

    @Test
    fun `optical stabilisation only when the camera lists it`() {
        assertTrue(CameraTuning.supportsOis(intArrayOf(0, 1)))
        assertFalse(CameraTuning.supportsOis(intArrayOf(0)))
        assertFalse(CameraTuning.supportsOis(null))
    }

    @Test
    fun `the metering point is the guide centre`() {
        val (x, y, size) = CameraTuning.guideMeteringPoint(PixelRect(100, 200, 500, 450), 1000, 500)
        assertEquals(0.3f, x, 1e-6f)
        assertEquals(0.65f, y, 1e-6f)
        assertEquals(0.4f, size, 1e-6f)
    }
}
