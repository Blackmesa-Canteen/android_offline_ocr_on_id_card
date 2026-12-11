package io.github.blackmesacanteen.idcardocr.idcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FrameVoterTest {
    private val complete = IdCardFront(
        name = "张三",
        gender = Gender.MALE,
        ethnicity = "汉",
        birthDate = LocalDate.of(1990, 1, 1),
        address = "北京市东城区某某街道幸福路1号",
        idNumber = validId(ID_MALE_1990),
    )

    @Test
    fun `complete after the same values in three frames`() {
        val voter = FrameVoter()
        assertFalse(voter.add(complete).isComplete)
        assertFalse(voter.add(complete).isComplete)
        val result = voter.add(complete)
        assertTrue(result.isComplete)
        assertEquals(complete, result.card)
        assertEquals(CardField.entries.toSet(), result.stableFields)
    }

    @Test
    fun `stable despite unreadable frames in between`() {
        val voter = FrameVoter()
        voter.add(complete)
        voter.add(IdCardFront())
        voter.add(complete)
        assertFalse(voter.add(IdCardFront()).isComplete)
        assertTrue(voter.add(complete).isComplete)
    }

    @Test
    fun `alternating values are not stable`() {
        val voter = FrameVoter()
        val other = complete.copy(name = "李四")
        listOf(complete, other, complete, other).forEach { voter.add(it) }
        val result = voter.add(other.copy(name = "王五"))
        assertNull(result.card.name)
        assertFalse(CardField.NAME in result.stableFields)
        assertFalse(result.isComplete)
    }

    @Test
    fun `old frames leave the window`() {
        val voter = FrameVoter()
        val other = complete.copy(name = "李四")
        repeat(3) { voter.add(complete) }
        assertEquals("张三", voter.add(other).card.name)
        assertEquals("张三", voter.add(other).card.name)
        // Window is now 张三, 张三, 李四, 李四, 李四.
        assertEquals("李四", voter.add(other).card.name)
    }

    @Test
    fun `not complete while a required field is missing`() {
        val voter = FrameVoter()
        repeat(5) { voter.add(complete.copy(address = null)) }
        val result = voter.add(complete.copy(address = null))
        assertFalse(result.isComplete)
        assertFalse(CardField.ADDRESS in result.stableFields)
    }

    @Test
    fun `not complete with a legacy number, which has no checksum`() {
        val voter = FrameVoter()
        val legacy = complete.copy(idNumber = validId("990101900101123"))
        repeat(4) { voter.add(legacy) }
        val result = voter.add(legacy)
        assertTrue(CardField.ID_NUMBER in result.stableFields)
        assertFalse(result.isComplete)
    }

    @Test
    fun `gender and birth date fall back to a stable ID number`() {
        val voter = FrameVoter()
        val frame = complete.copy(gender = null, birthDate = null)
        repeat(3) { voter.add(frame) }
        val result = voter.add(frame)
        assertEquals(Gender.MALE, result.card.gender)
        assertEquals(LocalDate.of(1990, 1, 1), result.card.birthDate)
        assertFalse(CardField.GENDER in result.stableFields)
    }

    @Test
    fun `only warnings seen in enough frames are kept`() {
        val voter = FrameVoter()
        val warned = complete.copy(warnings = setOf(ParseWarning.GENDER_MISMATCH))
        voter.add(warned)
        voter.add(complete)
        assertEquals(emptySet<ParseWarning>(), voter.add(warned).card.warnings)
        assertEquals(setOf(ParseWarning.GENDER_MISMATCH), voter.add(warned).card.warnings)
    }

    @Test
    fun `reset forgets everything`() {
        val voter = FrameVoter()
        repeat(2) { voter.add(complete) }
        voter.reset()
        val result = voter.add(complete)
        assertFalse(result.isComplete)
        assertEquals(IdCardFront(), result.card)
        assertEquals(emptySet<CardField>(), result.stableFields)
    }

    @Test
    fun `custom thresholds`() {
        val voter = FrameVoter(required = 2, window = 3)
        voter.add(complete)
        assertTrue(voter.add(complete).isComplete)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `required above window is rejected`() {
        FrameVoter(required = 6, window = 5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero required is rejected`() {
        FrameVoter(required = 0, window = 5)
    }
}
