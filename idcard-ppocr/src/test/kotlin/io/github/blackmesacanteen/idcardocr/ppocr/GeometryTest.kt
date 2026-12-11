package io.github.blackmesacanteen.idcardocr.ppocr

import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    @Test
    fun `orders corners clockwise from top-left`() {
        val tl = Pt(10.0, 10.0)
        val tr = Pt(100.0, 12.0)
        val br = Pt(98.0, 40.0)
        val bl = Pt(9.0, 38.0)
        assertEquals(listOf(tl, tr, br, bl), Geometry.orderPointsClockwise(listOf(br, tl, bl, tr)))
    }

    @Test
    fun `mini box order matches get_mini_boxes`() {
        // boxPoints of a slightly rotated rectangle, in OpenCV's order (bottom-left first).
        // 略微旋转的矩形的 boxPoints，按 OpenCV 的顺序（左下角在前）。
        val bl = Pt(0.0, 20.0)
        val tl = Pt(1.0, 0.0)
        val tr = Pt(101.0, 5.0)
        val br = Pt(100.0, 25.0)
        assertEquals(listOf(tl, tr, br, bl), Geometry.miniBoxOrder(listOf(bl, tl, tr, br)))
    }

    @Test
    fun `sorts boxes top to bottom and left to right within 10 px`() {
        val a = Pt(200.0, 50.0) // same line as b, further right / 与 b 同一行，更靠右
        val b = Pt(10.0, 55.0)
        val c = Pt(10.0, 100.0)
        val d = Pt(300.0, 10.0)
        assertEquals(listOf(d, b, a, c), Geometry.sortedBoxes(listOf(c, a, b, d)) { it })
    }

    @Test
    fun `det input size for a rectified card is the card rounded to 32`() {
        assertEquals(544 to 864, Geometry.detInputSize(540, 856, 960, Geometry.LimitType.MAX))
        // PaddleX's pipeline default gives the same size. / PaddleX 流水线的默认值得出相同尺寸。
        assertEquals(544 to 864, Geometry.detInputSize(540, 856, 64, Geometry.LimitType.MIN))
    }

    @Test
    fun `det input size limits the longer side`() {
        // 1080 x 1920 → ratio 0.5 → 540 x 960 → 544 x 960.
        assertEquals(544 to 960, Geometry.detInputSize(1080, 1920, 960, Geometry.LimitType.MAX))
    }

    @Test
    fun `det input size rounds halves to even like Python`() {
        // 560 / 32 = 17.5 → 18; 528 / 32 = 16.5 → 16.
        assertEquals(576 to 512, Geometry.detInputSize(560, 528, 960, Geometry.LimitType.MAX))
        // Tiny images get at least 32. / 很小的图像至少为 32。
        assertEquals(32 to 32, Geometry.detInputSize(10, 12, 960, Geometry.LimitType.MAX))
    }

    @Test
    fun `rec batch width covers the widest line and keeps aspect ratios`() {
        // Ratios 2, 10 → batch width int(48 * 10) = 480; widths ceil(48 * ratio).
        val (batch, widths) = Geometry.recBatchWidths(listOf(60 to 30, 300 to 30))
        assertEquals(480, batch)
        assertEquals(listOf(96, 480), widths)
    }

    @Test
    fun `rec batch width is at least 320 and at most 3200`() {
        assertEquals(320, Geometry.recBatchWidths(listOf(30 to 30)).first)
        val (batch, widths) = Geometry.recBatchWidths(listOf(10000 to 48))
        assertEquals(3200, batch)
        assertEquals(listOf(3200), widths)
    }

    @Test
    fun `polygon area and perimeter`() {
        val square = listOf(Pt(0.0, 0.0), Pt(4.0, 0.0), Pt(4.0, 3.0), Pt(0.0, 3.0))
        assertEquals(12.0, Geometry.polygonArea(square), 1e-9)
        assertEquals(14.0, Geometry.polygonPerimeter(square), 1e-9)
    }

    @Test
    fun `orders a rotated quad long side first`() {
        // A 4 x 2 rectangle rotated by about 45°: the sum/diff rule would mislabel it.
        // 约旋转 45° 的 4 x 2 矩形：和/差规则会标错。
        val a = Pt(0.0, 0.0)
        val b = Pt(2.83, 2.83)
        val c = Pt(1.41, 4.24)
        val d = Pt(-1.41, 1.41)
        val ordered = Geometry.orderQuadLongSideFirst(listOf(c, a, d, b))
        assertEquals(listOf(a, b, c, d), ordered)
        assertEquals(2.0, Geometry.longOverShortSide(ordered), 0.01)
    }

    @Test
    fun `portrait quad is turned so the long side is the width`() {
        val tl = Pt(0.0, 0.0)
        val tr = Pt(50.0, 0.0)
        val br = Pt(50.0, 80.0)
        val bl = Pt(0.0, 80.0)
        val ordered = Geometry.orderQuadLongSideFirst(listOf(tl, tr, br, bl))
        assertEquals(listOf(tr, br, bl, tl), ordered)
        assertEquals(1.6, Geometry.longOverShortSide(ordered), 1e-9)
    }
}
