package io.github.blackmesacanteen.idcardocr.idcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EthnicityTest {
    @Test
    fun `there are exactly 56 distinct names`() {
        assertEquals(56, Ethnicity.ALL.size)
        assertEquals(56, Ethnicity.ALL.toSet().size)
    }

    @Test
    fun `every name matches itself`() {
        Ethnicity.ALL.forEach { assertEquals(it, Ethnicity.match(it)) }
    }

    @Test
    fun `labels and the zu suffix are stripped`() {
        assertEquals("汉", Ethnicity.match("汉族"))
        assertEquals("汉", Ethnicity.match("民族汉"))
        assertEquals("汉", Ethnicity.match("族汉"))
        assertEquals("维吾尔", Ethnicity.match("民族 维吾尔族"))
    }

    @Test
    fun `exact names win over near ones`() {
        assertEquals("土", Ethnicity.match("土"))
        assertEquals("土家", Ethnicity.match("土家"))
        assertEquals("塔吉克", Ethnicity.match("塔吉克"))
    }

    @Test
    fun `a single unambiguous near match is accepted`() {
        assertEquals("维吾尔", Ethnicity.match("维吾"))
        assertEquals("柯尔克孜", Ethnicity.match("柯尔克"))
        assertEquals("鄂温克", Ethnicity.match("鄂温"))
        assertEquals("塔吉克", Ethnicity.match("塔吉"))
        assertEquals("乌孜别克", Ethnicity.match("乌孜别兑"))
    }

    @Test
    fun `ambiguous or distant text is not guessed`() {
        // One wrong character of a one-character name is one edit from every one-character name.
        assertNull(Ethnicity.match("火"))
        // 布依 and 布朗.
        assertNull(Ethnicity.match("布"))
        // 哈萨克 (one deletion) and 哈尼 (one substitution).
        assertNull(Ethnicity.match("哈克"))
        assertNull(Ethnicity.match("中国"))
        assertNull(Ethnicity.match("abc"))
    }

    @Test
    fun `empty or label-only text is no match`() {
        assertNull(Ethnicity.match(""))
        assertNull(Ethnicity.match("民族"))
        assertNull(Ethnicity.match("族"))
    }
}
