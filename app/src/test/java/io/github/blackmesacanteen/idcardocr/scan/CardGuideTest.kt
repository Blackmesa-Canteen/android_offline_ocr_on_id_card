package io.github.blackmesacanteen.idcardocr.scan

import org.junit.Assert.assertEquals
import org.junit.Test

class CardGuideTest {
    @Test
    fun `portrait area is limited by width`() {
        val rect = CardGuide.rectIn(1000f, 2000f)
        assertEquals(50f, rect.left, 0.01f)
        assertEquals(950f, rect.right, 0.01f)
        assertEquals(900f / CardGuide.CARD_ASPECT, rect.height, 0.01f)
        assertEquals(2000f, rect.top + rect.bottom, 0.01f)
    }

    @Test
    fun `landscape area is limited by height`() {
        val rect = CardGuide.rectIn(2000f, 1000f)
        assertEquals(700f, rect.height, 0.01f)
        assertEquals(700f * CardGuide.CARD_ASPECT, rect.width, 0.01f)
        assertEquals(2000f, rect.left + rect.right, 0.01f)
    }

    @Test
    fun `unrotated region equals the guide`() {
        val region = CardGuide.regionInBuffer(PixelRect(0, 0, 1000, 2000), 0)
        assertEquals(PixelRect(50, 716, 950, 1284), region)
    }

    @Test
    fun `rotated 90 degrees the guide is mapped back into the buffer`() {
        // A landscape buffer shown upright in portrait: the upright area is 1000 × 2000 and its
        // guide (50, 716.1)–(950, 1283.9) maps to buffer x = top..bottom, y = 1000 - right..1000 - left.
        // 横向缓冲区在竖屏中正向显示：正向区域为 1000 × 2000，其取景框 (50, 716.1)–(950, 1283.9)
        // 映射到缓冲区的 x = top..bottom，y = 1000 - right..1000 - left。
        val region = CardGuide.regionInBuffer(PixelRect(0, 0, 2000, 1000), 90)
        assertEquals(PixelRect(716, 50, 1284, 950), region)
    }

    @Test
    fun `every rotation keeps the guide size and centre`() {
        // A visible area offset inside the buffer: the region must have the guide's size
        // (swapped when sideways) and lie centred in the visible area.
        // 可见区域在缓冲区内有偏移：结果区域必须与取景框大小相同（横向时宽高互换），并在可见区域内居中。
        val visible = PixelRect(100, 40, 2100, 1040)
        for (rotation in listOf(0, 90, 180, 270)) {
            val region = CardGuide.regionInBuffer(visible, rotation)
            val sideways = rotation % 180 != 0
            val guide = if (sideways) CardGuide.rectIn(1000f, 2000f) else CardGuide.rectIn(2000f, 1000f)
            val (expectedWidth, expectedHeight) =
                if (sideways) guide.height to guide.width else guide.width to guide.height
            assertEquals("width at $rotation", expectedWidth, region.width.toFloat(), 1.5f)
            assertEquals("height at $rotation", expectedHeight, region.height.toFloat(), 1.5f)
            assertEquals("centre x at $rotation", 1100f, (region.left + region.right) / 2f, 1f)
            assertEquals("centre y at $rotation", 540f, (region.top + region.bottom) / 2f, 1f)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `other rotations are rejected`() {
        CardGuide.regionInBuffer(PixelRect(0, 0, 100, 100), 45)
    }

    @Test
    fun `margin grows the region on every side`() {
        val region = PixelRect(100, 200, 1100, 830)
        // 8 % of 1000 = 80, 8 % of 630 = 50.4 → 50.
        assertEquals(
            PixelRect(20, 150, 1180, 880),
            CardGuide.withMargin(region, PixelRect(0, 0, 1920, 1080)),
        )
    }

    @Test
    fun `margin is clamped to the buffer`() {
        val region = PixelRect(10, 5, 1900, 1075)
        assertEquals(
            PixelRect(0, 0, 1920, 1080),
            CardGuide.withMargin(region, PixelRect(0, 0, 1920, 1080)),
        )
    }
}
