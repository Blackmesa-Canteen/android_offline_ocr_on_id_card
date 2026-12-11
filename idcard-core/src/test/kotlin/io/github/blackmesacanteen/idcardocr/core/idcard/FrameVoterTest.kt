package io.github.blackmesacanteen.idcardocr.core.idcard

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
        // 窗口现在是 张三、张三、李四、李四、李四。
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

    @Test
    fun `explicit full weights keep N of M`() {
        val voter = FrameVoter()
        assertFalse(voter.add(complete, weight = 1.0).isComplete)
        assertFalse(voter.add(complete, weight = 1.0).isComplete)
        assertTrue(voter.add(complete, weight = 1.0).isComplete)
    }

    @Test
    fun `lower weights need more frames`() {
        val voter = FrameVoter()
        // 0.6 per frame: 2.4 after four frames, 3.0 after five.
        // 每帧 0.6：四帧后为 2.4，五帧后为 3.0。
        repeat(4) { assertFalse(voter.add(complete, weight = 0.6).isComplete) }
        assertTrue(voter.add(complete, weight = 0.6).isComplete)
    }

    @Test
    fun `frames weighted below required over window never complete`() {
        val voter = FrameVoter()
        repeat(10) {
            val result = voter.add(complete, weight = 0.5)
            assertFalse(result.isComplete)
            assertEquals(emptySet<CardField>(), result.stableFields)
        }
    }

    @Test
    fun `one full-weight frame cannot outvote the window`() {
        val voter = FrameVoter()
        repeat(2) { voter.add(complete, weight = 0.1) }
        val result = voter.add(complete.copy(name = "李四"), weight = 1.0)
        assertNull(result.card.name)
        assertFalse(result.isComplete)
    }

    @Test
    fun `the heavier value wins when two values qualify`() {
        // Window of 7, two needed: 张三 three times at full weight (3.0), 李四 four times at 0.7
        // (2.8). Unweighted, 李四 would win four to three.
        // 窗口 7 帧、需要 2：张三 三帧满权重（3.0），李四 四帧权重 0.7（2.8）。不加权时李四以四比三胜出。
        val weighted = FrameVoter(required = 2, window = 7)
        repeat(3) { weighted.add(complete, weight = 1.0) }
        var result = weighted.add(complete.copy(name = "李四"), weight = 0.7)
        repeat(3) { result = weighted.add(complete.copy(name = "李四"), weight = 0.7) }
        assertEquals("张三", result.card.name)

        val unweighted = FrameVoter(required = 2, window = 7)
        repeat(3) { unweighted.add(complete) }
        repeat(3) { unweighted.add(complete.copy(name = "李四")) }
        assertEquals("李四", unweighted.add(complete.copy(name = "李四")).card.name)
    }

    @Test
    fun `warnings are weighted too`() {
        val voter = FrameVoter()
        val warned = complete.copy(warnings = setOf(ParseWarning.GENDER_MISMATCH))
        // 2.8 after four frames, 3.5 after five.
        // 四帧后为 2.8，五帧后为 3.5。
        repeat(3) { voter.add(warned, weight = 0.7) }
        assertEquals(emptySet<ParseWarning>(), voter.add(warned, weight = 0.7).card.warnings)
        assertEquals(setOf(ParseWarning.GENDER_MISMATCH), voter.add(warned, weight = 0.7).card.warnings)
    }

    @Test
    fun `zero weight frames count for nothing`() {
        val voter = FrameVoter()
        repeat(2) { voter.add(complete) }
        assertFalse(voter.add(complete, weight = 0.0).isComplete)
        assertTrue(voter.add(complete).isComplete)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `weight above one is rejected`() {
        FrameVoter().add(complete, weight = 1.5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `negative weight is rejected`() {
        FrameVoter().add(complete, weight = -0.1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `NaN weight is rejected`() {
        FrameVoter().add(complete, weight = Double.NaN)
    }

    @Test
    fun `the leading value of each field is reported with its share before it is stable`() {
        val voter = FrameVoter()
        voter.add(complete)
        val result = voter.add(complete.copy(name = "李四"))
        // Tie: the most recently seen value leads.
        // 并列：最近出现的值领先。
        assertEquals("李四", result.partial.card.name)
        assertEquals(FieldVote(share = 0.5, isStable = false), result.partial.votes[CardField.NAME])
        assertEquals(FieldVote(share = 1.0, isStable = false), result.partial.votes[CardField.ADDRESS])
        assertNull(result.card.name)
    }

    @Test
    fun `a stable value is reported as stable in the partial result`() {
        val voter = FrameVoter()
        repeat(2) { voter.add(complete) }
        val result = voter.add(complete.copy(address = null))
        assertEquals(FieldVote(share = 1.0, isStable = true), result.partial.votes[CardField.NAME])
        assertEquals(complete.address, result.partial.card.address)
        assertEquals(2.0 / 3.0, result.partial.votes.getValue(CardField.ADDRESS).share, 1e-9)
        assertFalse(result.partial.votes.getValue(CardField.ADDRESS).isStable)
    }

    @Test
    fun `shares are weighted`() {
        val voter = FrameVoter()
        voter.add(complete, weight = 0.25)
        val result = voter.add(IdCardFront(), weight = 0.75)
        assertEquals(0.25, result.partial.votes.getValue(CardField.NAME).share, 1e-9)
    }

    @Test
    fun `an invalid ID number leads unless a valid one weighs at least as much`() {
        val invalid = InvalidIdNumber("990101199001011238", IdNumberError.CHECKSUM)
        val unreadable = complete.copy(idNumber = null, invalidIdNumber = invalid)
        val voter = FrameVoter()
        voter.add(unreadable)
        var partial = voter.add(unreadable).partial
        assertEquals(invalid, partial.card.invalidIdNumber)
        assertNull(partial.card.idNumber)
        assertEquals(FieldVote(share = 1.0, isStable = false), partial.votes[CardField.ID_NUMBER])
        voter.add(complete)
        partial = voter.add(complete).partial
        // 2 : 2, the valid number wins the tie.
        // 2 : 2，有效号码在并列时胜出。
        assertEquals(complete.idNumber, partial.card.idNumber)
        assertNull(partial.card.invalidIdNumber)
    }

    @Test
    fun `the partial result is masked`() {
        val text = FrameVoter().add(complete).partial.toString()
        assertFalse(text.contains("张三"))
        assertFalse(text.contains(ID_MALE_1990))
    }
}
