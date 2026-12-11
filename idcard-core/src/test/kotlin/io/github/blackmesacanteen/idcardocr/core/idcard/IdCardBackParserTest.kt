package io.github.blackmesacanteen.idcardocr.core.idcard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdCardBackParserTest {
    private val parser = IdCardBackParser(TEST_CLOCK)

    // A rectified 856x540 back with the labels and values in separate boxes, as OCR often returns them.
    // 矫正后的 856x540 背面，标签与内容分属不同的框，这是 OCR 常见的结果。
    private fun back(authority: String, validity: String) = listOf(
        line("中华人民共和国", 300, 60, 760, 110),
        line("居民身份证", 260, 150, 800, 230),
        line("签发机关", 200, 380, 320, 410),
        line(authority, 340, 378, 600, 412),
        line("有效期限", 200, 440, 320, 470),
        line(validity, 340, 438, 700, 472),
    )

    @Test
    fun readsSeparateLabelAndValueBoxes() {
        val card = parser.parse(back("示例市公安局", "2016.05.28-2036.05.28"))
        assertEquals("示例市公安局", card.issuingAuthority)
        assertEquals(
            ValidityPeriod(LocalDate.of(2016, 5, 28), ValidityEnd.OnDate(LocalDate.of(2036, 5, 28))),
            card.validity,
        )
        assertEquals(emptySet<BackWarning>(), card.warnings)
    }

    @Test
    fun readsLabelMergedWithValue() {
        val card = parser.parse(
            listOf(
                line("签发机关示例市公安局", 200, 380, 600, 410),
                line("有效期限2016.05.28-2036.05.28", 200, 440, 700, 470),
            ),
        )
        assertEquals("示例市公安局", card.issuingAuthority)
        assertEquals(LocalDate.of(2036, 5, 28), (card.validity?.end as ValidityEnd.OnDate).date)
    }

    @Test
    fun readsLongTerm() {
        val card = parser.parse(back("示例市公安局", "2006.03.01-长期"))
        assertEquals(ValidityEnd.LongTerm, card.validity?.end)
        assertEquals(emptySet<BackWarning>(), card.warnings)
    }

    @Test
    fun toleratesMisreadSeparators() {
        for (text in listOf("2016.05.28—2036.05.28", "2016·05·28-2036·05·28", "20160528-20360528", "2016.05.28至2036.05.28", "２０１６.05.28-2036.05.28")) {
            val card = parser.parse(back("示例市公安局", text))
            assertEquals(text, LocalDate.of(2016, 5, 28), card.validity?.start)
        }
    }

    @Test
    fun readsTenAndFiveYearPeriodsWithoutWarnings() {
        assertEquals(emptySet<BackWarning>(), parser.parse(back("示例县公安局", "2020.01.15-2030.01.15")).warnings)
        assertEquals(emptySet<BackWarning>(), parser.parse(back("示例县公安局", "2024.08.01-2029.08.01")).warnings)
    }

    @Test
    fun warnsAboutExpiredCard() {
        val card = parser.parse(back("示例市公安局", "2006.05.28-2016.05.28"))
        assertEquals(setOf(BackWarning.EXPIRED), card.warnings)
    }

    @Test
    fun warnsAboutUnusualPeriodAndImplausibleStart() {
        // Like the demo card: a historical start date and a period of 67 years.
        // 与演示证件相同：历史上的起始日期，以及 67 年的期限。
        val card = parser.parse(back("示例市公安局", "1140.05.28-1207.10.03"))
        assertEquals(
            setOf(BackWarning.IMPLAUSIBLE_START, BackWarning.UNUSUAL_PERIOD, BackWarning.EXPIRED),
            card.warnings,
        )
    }

    @Test
    fun warnsAboutStartInTheFuture() {
        val card = parser.parse(back("示例市公安局", "2027.01.01-2037.01.01"))
        assertTrue(BackWarning.IMPLAUSIBLE_START in card.warnings)
    }

    @Test
    fun dropsImpossibleDates() {
        assertNull(parser.parse(back("示例市公安局", "2016.02.30-2036.02.30")).validity)
    }

    @Test
    fun fallsBackWhenLabelsWereNotRead() {
        val card = parser.parse(
            listOf(
                line("居民身份证", 260, 150, 800, 230),
                line("示例市公安局示例分局", 340, 378, 700, 412),
                line("2016.05.28-2036.05.28", 340, 438, 700, 472),
            ),
        )
        assertEquals("示例市公安局示例分局", card.issuingAuthority)
        assertEquals(LocalDate.of(2016, 5, 28), card.validity?.start)
    }

    @Test
    fun ignoresLowConfidenceLines() {
        val lines = listOf(line("签发机关示例市公安局", 200, 380, 600, 410, confidence = 0.1f))
        assertNull(parser.parse(lines).issuingAuthority)
    }

    @Test
    fun toStringHidesValues() {
        val card = parser.parse(back("示例市公安局", "2016.05.28-2036.05.28"))
        assertTrue("示例" !in card.toString() && "2016" !in card.toString())
    }
}
