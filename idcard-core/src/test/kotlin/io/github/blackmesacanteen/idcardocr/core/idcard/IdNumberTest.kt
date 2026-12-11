package io.github.blackmesacanteen.idcardocr.core.idcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * All numbers use the unassigned region prefix 99 (see TestSupport.kt).
 *
 * 所有号码都使用未分配的地区前缀 99（见 TestSupport.kt）。
 */
class IdNumberTest {
    private fun parse(text: String) = IdNumber.parse(text, TEST_CLOCK)
    private fun error(text: String) = (parse(text) as IdNumberResult.Invalid).error
    private fun repair(text: String) = IdNumber.parseWithRepair(text, TEST_CLOCK)

    @Test
    fun `valid 18-digit number gives birth date and male gender`() {
        val id = validId(ID_MALE_1990)
        assertEquals(ID_MALE_1990, id.value)
        assertEquals(LocalDate.of(1990, 1, 1), id.birthDate)
        assertEquals(Gender.MALE, id.gender)
        assertFalse(id.isLegacy)
    }

    @Test
    fun `even sequence digit is female`() {
        assertEquals(Gender.FEMALE, validId(ID_FEMALE_1990).gender)
    }

    @Test
    fun `check digits match independently computed values`() {
        assertEquals('0', IdNumber.checkDigit("99010119900101123"))
        assertEquals('9', IdNumber.checkDigit("99010119900101124"))
        assertEquals('X', IdNumber.checkDigit("99010119900101102"))
        assertEquals('0', IdNumber.checkDigit("99010219851120456"))
        assertEquals('1', IdNumber.checkDigit("99010320000731567"))
    }

    @Test
    fun `wrong check digit is rejected`() {
        assertEquals(IdNumberError.CHECKSUM, error("990101199001011231"))
        assertEquals(IdNumberError.CHECKSUM, error("990101199001011238"))
        assertEquals(IdNumberError.CHECKSUM, error("99010119900101123X"))
    }

    @Test
    fun `check digit X is accepted in either case and normalised`() {
        assertEquals(ID_CHECK_X, validId(ID_CHECK_X).value)
        assertEquals(ID_CHECK_X, validId("99010119900101102x").value)
        assertEquals(ID_CHECK_X, validId("99010119900101102Ｘ").value)
    }

    @Test
    fun `leap day is valid only in leap years`() {
        assertEquals(LocalDate.of(2000, 2, 29), validId("99010120000229109X").birthDate)
        // 1900 is not a leap year; the check digit is right.
        // 1900 年不是闰年；校验码是正确的。
        assertEquals(IdNumberError.INVALID_DATE, error("990101190002291237"))
    }

    @Test
    fun `impossible dates are rejected`() {
        // 30 February, correct check digit.
        // 2 月 30 日，校验码正确。
        assertEquals(IdNumberError.INVALID_DATE, error("99010119900230123X"))
        // Month 13 and day 00, correct check digits.
        // 13 月和 00 日，校验码正确。
        assertEquals(IdNumberError.INVALID_DATE, error("990101199013011238"))
        assertEquals(IdNumberError.INVALID_DATE, error("990101199001001235"))
        // Year before 1800.
        // 1800 年之前的年份。
        assertEquals(IdNumberError.INVALID_DATE, error("990101179901011238"))
    }

    @Test
    fun `future birth dates are rejected relative to the injected clock`() {
        assertEquals(IdNumberError.FUTURE_DATE, error("990101209912311230"))
        assertEquals(IdNumberError.FUTURE_DATE, error("990101202612121230"))
        assertEquals(LocalDate.of(2026, 12, 11), validId("990101202612111235").birthDate)
    }

    @Test
    fun `legacy 15-digit numbers are 19xx without check digit`() {
        val id = validId("990101900101123")
        assertTrue(id.isLegacy)
        assertEquals(LocalDate.of(1990, 1, 1), id.birthDate)
        assertEquals(Gender.MALE, id.gender)
        assertEquals(Gender.FEMALE, validId("990101900101124").gender)
        assertEquals(IdNumberError.INVALID_DATE, error("990101900230123"))
    }

    @Test
    fun `wrong length and characters are format errors`() {
        assertEquals(IdNumberError.FORMAT, error(""))
        assertEquals(IdNumberError.FORMAT, error("99010119900101123"))
        assertEquals(IdNumberError.FORMAT, error("9901011990010112300"))
        assertEquals(IdNumberError.FORMAT, error("090101199001011230"))
        assertEquals(IdNumberError.FORMAT, error("9901011990X1011230"))
        assertEquals(IdNumberError.FORMAT, error("99O101199001011230"))
        assertEquals(IdNumberError.FORMAT, error("99010119900101123A"))
    }

    @Test
    fun `whitespace and full-width digits are normalised`() {
        assertEquals(ID_MALE_1990, validId("990101 19900101 1230").value)
        assertEquals(ID_MALE_1990, validId("９９０１０１１９９００１０１１２３０").value)
    }

    @Test
    fun `masked form and toString hide the middle`() {
        val id = validId(ID_MALE_1990)
        assertEquals("990101********1230", id.masked())
        assertEquals("990101*****1123", validId("990101900101123").masked())
        assertFalse(id.toString().contains(ID_MALE_1990))
    }

    @Test
    fun `repair maps the listed confusions when the checksum then passes`() {
        assertEquals(ID_MALE_1990, repair("99O1o1199DO1O11230")?.value)
        assertEquals(ID_MALE_1990, repair("99010lI99001011230")?.value)
        assertEquals(ID_MALE_1990, repair("99010|199001011230")?.value)
        assertEquals(ID_FEMALE_1990, repair("990101199001011Z49")?.value)
        assertEquals("990101202612111235", repair("99010120261211123S")?.value)
        assertEquals("990102198511204560", repair("99D10219B511204560")?.value)
        assertEquals(ID_MALE_1990, repair("９９０１０１１９９００１０１１２３０")?.value)
    }

    @Test
    fun `repair returns already valid numbers unchanged`() {
        assertEquals(ID_CHECK_X, repair(ID_CHECK_X)?.value)
    }

    @Test
    fun `repair does not accept a result that fails the checksum`() {
        // B→8 gives …1238, but the check digit is 0.
        // B→8 得到 …1238，但校验码应为 0。
        assertNull(repair("99010119900101123B"))
        // O→0 gives …1240, but the check digit is 9.
        // O→0 得到 …1240，但校验码应为 9。
        assertNull(repair("99010119900101124O"))
    }

    @Test
    fun `repair does not guess characters outside the maps`() {
        assertNull(repair("99010119900101A230"))
        assertNull(repair("9901011990010112E0"))
        assertNull(repair("9901011990X1011230"))
    }

    @Test
    fun `repair never touches 15-digit numbers`() {
        assertNull(repair("99O101900101123"))
    }

    @Test
    fun `repair keeps date checks`() {
        // 30 February with a correct check digit, as written and with an O for a 0.
        // 2 月 30 日且校验码正确：分别测试原样输入和把一个 0 写成 O 的情况。
        assertNull(repair("99010119900230123X"))
        assertNull(repair("99O10119900230123X"))
    }

    @Test
    fun `an invalid number is masked and carries its error`() {
        val invalid = InvalidIdNumber.of("990101199001011238", TEST_CLOCK)
        assertEquals(IdNumberError.CHECKSUM, invalid?.error)
        assertEquals("990101********1238", invalid?.masked())
        assertEquals("InvalidIdNumber(990101********1238, CHECKSUM)", invalid.toString())
        assertNull(InvalidIdNumber.of(ID_MALE_1990, TEST_CLOCK))
        assertEquals("****", InvalidIdNumber("1234", IdNumberError.FORMAT).masked())
    }
}
