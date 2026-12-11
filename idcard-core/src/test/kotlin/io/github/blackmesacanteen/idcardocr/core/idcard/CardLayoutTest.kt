package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

/**
 * Hand-written, fictional lines in 0.1 mm on an 85.6 × 54 mm card, i.e. pixels of an 856 × 540
 * rectified card, after the printed layout (see [IdCardFrontParserTest]). Noise lines stand for
 * what the detector finds in the photo, the emblem and the background pattern.
 *
 * 手写的虚构文本行，以 0.1 mm 为单位，基于 85.6 × 54 mm 的卡片，即 856 × 540 矫正卡片的像素，
 * 参照实际印制版面（见 [IdCardFrontParserTest]）。噪声行代表检测器在照片、国徽和底纹中找到的内容。
 */
class CardLayoutTest {
    private val front = listOf(
        line("姓名张三", 65, 65, 230, 105),
        line("性别男 民族汉", 65, 140, 430, 170),
        line("出生1990年1月1日", 65, 210, 365, 240),
        line("住址北京市东城区某某街道", 65, 280, 500, 310),
        line("幸福路1号院2号楼", 165, 325, 450, 355),
        line("3单元401室", 165, 370, 320, 400),
    )
    private val idRow = listOf(
        line("公民身份号码", 65, 460, 245, 490),
        line(ID_MALE_1990, 300, 460, 770, 490),
    )

    // Spurious detections in the photo (x from 56 mm), on the name and address rows.
    // 照片区域（x 从 56 mm 起）中、位于姓名行和地址行上的误检。
    private val photoNoise = listOf(
        line("口", 600, 70, 640, 100),
        line("川", 620, 330, 660, 350),
    )

    private val back = listOf(
        line("中华人民共和国", 300, 60, 760, 110),
        line("居民身份证", 260, 150, 800, 230),
        line("签发机关", 200, 370, 320, 410),
        line("示例市公安局", 350, 370, 560, 410),
        line("有效期限", 200, 440, 320, 475),
        line("2016.05.28-2036.05.28", 350, 440, 700, 475),
    )

    // The emblem (left of the title), the pattern between title and fields, the card's edge.
    // 国徽（标题左侧）、标题与字段之间的底纹、卡片边缘。
    private val backNoise = listOf(
        line("圆", 60, 100, 180, 200),
        line("山", 400, 280, 470, 310),
        line("1", 840, 500, 852, 530),
    )

    private val parser = IdCardFrontParser(TEST_CLOCK)

    @Test
    fun `every printed front line is kept and assigned to its field`() {
        val all = front + idRow
        assertEquals(all, CardLayout.filter(all, CardSide.FRONT, WIDTH, HEIGHT))
        assertEquals(
            listOf(
                LayoutArea.NAME, LayoutArea.SEX_ETHNICITY, LayoutArea.BIRTH, LayoutArea.ADDRESS,
                LayoutArea.ADDRESS, LayoutArea.ADDRESS, LayoutArea.ID_NUMBER, LayoutArea.ID_NUMBER,
            ),
            all.map { CardLayout.areaOf(it, CardSide.FRONT, WIDTH, HEIGHT) },
        )
    }

    @Test
    fun `lines in the photo are dropped`() {
        val kept = CardLayout.filter(front + photoNoise + idRow, CardSide.FRONT, WIDTH, HEIGHT)
        assertEquals(front + idRow, kept)
    }

    @Test
    fun `photo noise no longer corrupts the name and address when the ID number row is unreadable`() {
        // Without the ID row the parser cannot locate the photo by itself.
        // 没有身份号码行时，解析器自身无法定位照片。
        val lines = front + photoNoise
        val unfiltered = parser.parse(lines)
        assertEquals("张三口", unfiltered.name)
        assertEquals("北京市东城区某某街道幸福路1号院2号楼川3单元401室", unfiltered.address)

        val filtered = parser.parse(CardLayout.filter(lines, CardSide.FRONT, WIDTH, HEIGHT))
        assertEquals("张三", filtered.name)
        assertEquals(Gender.MALE, filtered.gender)
        assertEquals("汉", filtered.ethnicity)
        assertEquals(LocalDate.of(1990, 1, 1), filtered.birthDate)
        assertEquals("北京市东城区某某街道幸福路1号院2号楼3单元401室", filtered.address)
    }

    @Test
    fun `emblem, pattern and edge lines on the back are dropped`() {
        val kept = CardLayout.filter(back + backNoise, CardSide.BACK, WIDTH, HEIGHT)
        assertEquals(back, kept)
        assertEquals(
            listOf(LayoutArea.TITLE, LayoutArea.TITLE) + List(2) { LayoutArea.AUTHORITY } +
                List(2) { LayoutArea.VALIDITY },
            back.map { CardLayout.areaOf(it, CardSide.BACK, WIDTH, HEIGHT) },
        )
        val card = IdCardBackParser(TEST_CLOCK).parse(kept)
        assertEquals("示例市公安局", card.issuingAuthority)
        assertEquals(LocalDate.of(2016, 5, 28), card.validity?.start)
    }

    @Test
    fun `each side uses its own areas`() {
        // The back's title lies where the front has its photo; the front's labels where the back
        // has its emblem.
        // 背面标题所在位置是正面的照片；正面标签所在位置是背面的国徽。
        assertNull(CardLayout.areaOf(line("居民身份证", 560, 150, 800, 230), CardSide.FRONT, WIDTH, HEIGHT))
        assertNull(CardLayout.areaOf(line("性别男", 65, 140, 185, 170), CardSide.BACK, WIDTH, HEIGHT))
    }

    @Test
    fun `coordinates are relative to the image size`() {
        val scaled = (front + photoNoise + idRow).map { it.scaled(2f) }
        assertEquals((front + idRow).map { it.scaled(2f) }, CardLayout.filter(scaled, CardSide.FRONT, 2 * WIDTH, 2 * HEIGHT))
    }

    @Test
    fun `a box is placed by its centre`() {
        // Starts in the photo column but is centred left of it: kept.
        // 起点在照片一栏，但中心在其左侧：保留。
        assertEquals(LayoutArea.ADDRESS, CardLayout.areaOf(line("幸福路1号", 300, 325, 700, 355), CardSide.FRONT, WIDTH, HEIGHT))
        assertNull(CardLayout.areaOf(line("幸福", 500, 325, 640, 355), CardSide.FRONT, WIDTH, HEIGHT))
    }

    @Test
    fun `an empty image size is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { CardLayout.filter(front, CardSide.FRONT, 0, HEIGHT) }
        assertThrows(IllegalArgumentException::class.java) { CardLayout.filter(front, CardSide.FRONT, WIDTH, -1) }
    }

    private fun TextLine.scaled(factor: Float) = TextLine(
        text,
        confidence,
        Quad.fromRect(box.minX * factor, box.minY * factor, box.maxX * factor, box.maxY * factor),
    )

    private companion object {
        const val WIDTH = 856
        const val HEIGHT = 540
    }
}
