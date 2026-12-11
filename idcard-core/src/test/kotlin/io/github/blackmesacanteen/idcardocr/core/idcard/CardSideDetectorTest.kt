package io.github.blackmesacanteen.idcardocr.core.idcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardSideDetectorTest {
    @Test
    fun detectsFront() {
        val lines = listOf(
            line("姓名张三", 0, 0, 100, 20),
            line("性别男 民族汉", 0, 30, 100, 50),
            line("公民身份号码 $ID_MALE_1990", 0, 200, 400, 220),
        )
        assertEquals(CardSide.FRONT, CardSideDetector.detect(lines))
    }

    @Test
    fun detectsBack() {
        val lines = listOf(
            line("中华人民共和国", 0, 0, 100, 20),
            line("居 民 身 份 证", 0, 30, 100, 50),
            line("签发机关", 0, 100, 50, 120),
        )
        assertEquals(CardSide.BACK, CardSideDetector.detect(lines))
    }

    @Test
    fun unknownWithoutLabelsOrOnATie() {
        assertNull(CardSideDetector.detect(listOf(line("测试文字", 0, 0, 100, 20))))
        assertNull(CardSideDetector.detect(listOf(line("住址", 0, 0, 50, 20), line("有效期限", 0, 30, 50, 50))))
    }
}
