package io.github.blackmesacanteen.idcardocr.core.idcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Hand-written layouts in 0.1 mm on an 85.6 × 54 mm card, after the printed layout: labels at
 * x≈6.5 mm, values from x≈16.5 mm, the photo from x≈56 mm, the ID number row at the bottom.
 * All personal data is fictional; ID numbers use the unassigned region prefix 99.
 *
 * 手工编写的版面，以 0.1 mm 为单位，基于 85.6 × 54 mm 的卡片，参照实际印制版面：标签位于
 * x≈6.5 mm，值从 x≈16.5 mm 开始，照片从 x≈56 mm 开始，身份号码行在最下方。
 * 所有个人数据均为虚构；身份号码使用未分配的地区前缀 99。
 */
class IdCardFrontParserTest {
    private val parser = IdCardFrontParser(TEST_CLOCK)

    private val separateLabels = listOf(
        line("姓名", 65, 70, 125, 100),
        line("张三", 165, 65, 230, 105),
        line("性别", 65, 140, 125, 170),
        line("男", 165, 140, 185, 170),
        line("民族", 310, 140, 370, 170),
        line("汉", 410, 140, 430, 170),
        line("出生", 65, 210, 125, 240),
        line("1990", 165, 210, 215, 240),
        line("年", 225, 210, 245, 240),
        line("1", 265, 210, 275, 240),
        line("月", 285, 210, 305, 240),
        line("1", 325, 210, 335, 240),
        line("日", 345, 210, 365, 240),
        line("住址", 65, 280, 125, 310),
        line("北京市东城区某某街道", 165, 280, 500, 310),
        line("幸福路1号", 165, 325, 330, 355),
        line("公民身份号码", 65, 460, 245, 490),
        line(ID_MALE_1990, 300, 460, 770, 490),
    )

    private val mergedLabels = listOf(
        line("姓名张三", 65, 65, 230, 105),
        line("性别男 民族汉", 65, 140, 430, 170),
        line("出生1990年1月1日", 65, 210, 365, 240),
        line("住址北京市东城区某某街道", 65, 280, 500, 310),
        line("幸福路1号院2号楼", 165, 325, 450, 355),
        line("3单元401室", 165, 370, 320, 400),
        line("公民身份号码$ID_MALE_1990", 65, 460, 770, 490),
    )

    @Test
    fun `labels in their own boxes`() {
        val card = parser.parse(separateLabels)
        assertEquals("张三", card.name)
        assertEquals(Gender.MALE, card.gender)
        assertEquals("汉", card.ethnicity)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertEquals("北京市东城区某某街道幸福路1号", card.address)
        assertEquals(ID_MALE_1990, card.idNumber?.value)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `labels merged with values and a three-line address`() {
        val card = parser.parse(mergedLabels)
        assertEquals("张三", card.name)
        assertEquals(Gender.MALE, card.gender)
        assertEquals("汉", card.ethnicity)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertEquals("北京市东城区某某街道幸福路1号院2号楼3单元401室", card.address)
        assertEquals(ID_MALE_1990, card.idNumber?.value)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `input order does not matter`() {
        assertEquals(parser.parse(separateLabels), parser.parse(separateLabels.reversed()))
        assertEquals(parser.parse(mergedLabels), parser.parse(mergedLabels.shuffled(java.util.Random(7))))
    }

    @Test
    fun `slightly uneven boxes on one row are still one row`() {
        val card = parser.parse(
            listOf(
                line("姓名", 65, 72, 125, 100),
                line("李四", 165, 64, 230, 106),
                line("性别", 65, 141, 125, 169),
                line("女", 165, 138, 185, 172),
                line("民族", 310, 142, 370, 170),
                line("回", 410, 137, 430, 168),
                line("公民身份号码", 65, 462, 245, 490),
                line(ID_FEMALE_1990, 300, 458, 770, 492),
            ),
        )
        assertEquals("李四", card.name)
        assertEquals(Gender.FEMALE, card.gender)
        assertEquals("回", card.ethnicity)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `noise lines are ignored`() {
        val noisy = separateLabels + listOf(
            // Text found inside the photo, right of the address and of the name.
            // 在照片内（地址和姓名右侧）找到的文本。
            line("人像", 600, 280, 700, 310),
            line("图", 620, 70, 650, 100),
            // Low confidence and punctuation only.
            // 低置信度的文本，以及只有标点的文本。
            line("abc", 165, 420, 220, 440, confidence = 0.1f),
            line("—", 165, 370, 200, 400),
            line("|", 40, 140, 45, 170),
        )
        val card = parser.parse(noisy)
        assertEquals("张三", card.name)
        assertEquals("北京市东城区某某街道幸福路1号", card.address)
        assertEquals(ID_MALE_1990, card.idNumber?.value)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `missing fields stay null and gender and birth date come from the ID number`() {
        val card = parser.parse(
            listOf(
                line("姓名张三", 65, 65, 230, 105),
                line("公民身份号码$ID_FEMALE_1990", 65, 460, 770, 490),
            ),
        )
        assertEquals("张三", card.name)
        assertEquals(Gender.FEMALE, card.gender)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertNull(card.ethnicity)
        assertNull(card.address)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `no lines gives an empty result`() {
        assertEquals(IdCardFront(), parser.parse(emptyList()))
    }

    @Test
    fun `printed gender differing from the ID number is a warning`() {
        val lines = mergedLabels.map { if (it.text.startsWith("性别")) it.copy(text = "性别女 民族汉") else it }
        val card = parser.parse(lines)
        assertEquals(Gender.MALE, card.gender)
        assertEquals(setOf(ParseWarning.GENDER_MISMATCH), card.warnings)
    }

    @Test
    fun `printed birth date differing from the ID number is a warning`() {
        val lines = mergedLabels.map { if (it.text.startsWith("出生")) it.copy(text = "出生1990年1月2日") else it }
        val card = parser.parse(lines)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertEquals(setOf(ParseWarning.BIRTH_DATE_MISMATCH), card.warnings)
    }

    @Test
    fun `without an ID number the printed gender and birth date are used`() {
        val card = parser.parse(mergedLabels.dropLast(1))
        assertEquals(Gender.MALE, card.gender)
        assertEquals(LocalDate.of(1990, 1, 1), card.birthDate)
        assertNull(card.idNumber)
    }

    @Test
    fun `OCR confusions in the ID number are repaired with a warning`() {
        val lines = separateLabels.map { if (it.text == ID_MALE_1990) it.copy(text = "99O1O1199OO1O11230") else it }
        val card = parser.parse(lines)
        assertEquals(ID_MALE_1990, card.idNumber?.value)
        assertEquals(setOf(ParseWarning.ID_NUMBER_CORRECTED), card.warnings)
    }

    @Test
    fun `an ID number split into two boxes is joined`() {
        val lines = separateLabels.filterNot { it.text == ID_MALE_1990 } + listOf(
            line("990101199001", 300, 460, 610, 490),
            line("011230", 620, 460, 770, 490),
        )
        assertEquals(ID_MALE_1990, parser.parse(lines).idNumber?.value)
    }

    @Test
    fun `an invalid ID number is a warning and still bounds the address`() {
        val lines = mergedLabels.map {
            if (it.text.startsWith("公民")) it.copy(text = "公民身份号码990101199001011238") else it
        }
        val card = parser.parse(lines)
        assertNull(card.idNumber)
        assertEquals(setOf(ParseWarning.ID_NUMBER_INVALID), card.warnings)
        assertEquals("北京市东城区某某街道幸福路1号院2号楼3单元401室", card.address)
        assertEquals(Gender.MALE, card.gender)
        assertEquals(InvalidIdNumber("990101199001011238", IdNumberError.CHECKSUM), card.invalidIdNumber)
    }

    @Test
    fun `an invalid ID number keeps the first failing check as its error`() {
        fun invalid(number: String) = parser.parse(
            mergedLabels.map { if (it.text.startsWith("公民")) it.copy(text = "公民身份号码$number") else it },
        ).invalidIdNumber
        // Year 1140 with a correct check digit: the date check fails.
        // 年份 1140 且校验码正确：日期检查失败。
        assertEquals(IdNumberError.INVALID_DATE, invalid("990101114005281232")?.error)
        // 17 digits: neither 15 nor 18 characters.
        // 17 位：既不是 15 位也不是 18 位。
        assertEquals(IdNumberError.FORMAT, invalid("99010119900101123")?.error)
        assertNull(parser.parse(mergedLabels).invalidIdNumber)
    }

    @Test
    fun `ethnicity is matched tolerantly or flagged`() {
        fun withEthnicity(value: String) = parser.parse(
            mergedLabels.map { if (it.text.startsWith("性别")) it.copy(text = "性别男民族$value") else it },
        )
        assertEquals("维吾尔", withEthnicity("维吾").ethnicity)
        val unknown = withEthnicity("火")
        assertNull(unknown.ethnicity)
        assertEquals(setOf(ParseWarning.ETHNICITY_UNRECOGNIZED), unknown.warnings)
    }

    @Test
    fun `ethnicity label missing its first character`() {
        val card = parser.parse(
            mergedLabels.map { if (it.text.startsWith("性别")) it.copy(text = "性别男 族汉") else it },
        )
        assertEquals(Gender.MALE, card.gender)
        assertEquals("汉", card.ethnicity)
    }

    @Test
    fun `name with a middle dot look-alike is normalised`() {
        val card = parser.parse(
            mergedLabels.map { if (it.text.startsWith("姓名")) it.copy(text = "姓名李•四") else it },
        )
        assertEquals("李·四", card.name)
    }

    @Test
    fun `name without its label is taken from the row above the gender row`() {
        val card = parser.parse(separateLabels.filterNot { it.text == "姓名" })
        assertEquals("张三", card.name)
    }

    @Test
    fun `text that is not a name is rejected`() {
        val card = parser.parse(
            mergedLabels.map { if (it.text.startsWith("姓名")) it.copy(text = "姓名Zhang3") else it },
        )
        assertNull(card.name)
    }

    @Test
    fun `address without its label lies between the birth row and the ID number`() {
        val lines = separateLabels.filterNot { it.text == "住址" }
        assertEquals("北京市东城区某某街道幸福路1号", parser.parse(lines).address)
    }

    @Test
    fun `address lines that look like relaxed labels do not end the address`() {
        for (line2 in listOf("名都花园3栋2单元", "别墅区8号", "民族大道100号")) {
            val lines = mergedLabels.map { if (it.text.startsWith("幸福路")) it.copy(text = line2) else it }
            val card = parser.parse(lines)
            assertEquals(line2, "北京市东城区某某街道${line2}3单元401室", card.address)
            assertEquals(line2, "张三", card.name)
            assertEquals(line2, Gender.MALE, card.gender)
            assertEquals(line2, "汉", card.ethnicity)
            assertEquals(line2, emptySet<ParseWarning>(), card.warnings)
        }
    }

    @Test
    fun `an address line with 民族 is not read as the ethnicity when the gender row is missing`() {
        val lines = mergedLabels
            .filterNot { it.text.startsWith("性别") }
            .map { if (it.text.startsWith("幸福路")) it.copy(text = "民族大道100号") else it }
        val card = parser.parse(lines)
        assertNull(card.ethnicity)
        assertEquals("北京市东城区某某街道民族大道100号3单元401室", card.address)
        assertEquals(emptySet<ParseWarning>(), card.warnings)
    }

    @Test
    fun `a large gap ends the address`() {
        val lines = mergedLabels.filterNot { it.text == "3单元401室" } +
            line("某某", 165, 420, 220, 450)
        assertEquals("北京市东城区某某街道幸福路1号院2号楼", parser.parse(lines).address)
    }

    @Test
    fun `full-width digits in the birth date are read`() {
        val lines = mergedLabels.filterNot { it.text.startsWith("公民") }
            .map { if (it.text.startsWith("出生")) it.copy(text = "出生１９９０年１月１日") else it }
        assertEquals(LocalDate.of(1990, 1, 1), parser.parse(lines).birthDate)
    }

    @Test
    fun `TextLine toString does not contain the text`() {
        val text = line("姓名张三", 65, 65, 230, 105).toString()
        assertTrue("张三" !in text)
        assertTrue(text.contains("textLength=4"))
    }

    @Test
    fun `toString does not contain personal data`() {
        val text = parser.parse(mergedLabels).toString()
        assertTrue(text.contains("name"))
        listOf("张三", "北京", ID_MALE_1990, "1990").forEach { assertTrue(it !in text) }
    }
}
