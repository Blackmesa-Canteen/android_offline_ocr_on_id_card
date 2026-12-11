package io.github.blackmesacanteen.idcardocr.core.idcard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackFrameVoterTest {
    private val period = ValidityPeriod(LocalDate.of(2016, 5, 28), ValidityEnd.OnDate(LocalDate.of(2036, 5, 28)))
    private val good = IdCardBack("示例市公安局", period)

    @Test
    fun completesWhenBothFieldsAreStable() {
        val voter = BackFrameVoter()
        repeat(2) { assertFalse(voter.add(good).isComplete) }
        val result = voter.add(good)
        assertTrue(result.isComplete)
        assertEquals(good, result.card)
        assertEquals(BackField.entries.toSet(), result.stableFields)
    }

    @Test
    fun oneMisreadDoesNotWin() {
        val voter = BackFrameVoter()
        voter.add(good)
        voter.add(good.copy(issuingAuthority = "示例市公安肩"))
        voter.add(good)
        val result = voter.add(good)
        assertEquals("示例市公安局", result.card.issuingAuthority)
    }

    @Test
    fun partialShowsLeadingValuesBeforeTheyAreStable() {
        val voter = BackFrameVoter()
        val result = voter.add(good.copy(warnings = setOf(BackWarning.EXPIRED)))
        assertNull(result.card.issuingAuthority)
        assertEquals("示例市公安局", result.partial.card.issuingAuthority)
        assertEquals(setOf(BackWarning.EXPIRED), result.partial.card.warnings)
        assertFalse(result.partial.votes.getValue(BackField.VALIDITY).isStable)
    }

    @Test
    fun lowWeightFramesNeedMoreVotes() {
        val voter = BackFrameVoter()
        repeat(5) { assertFalse(voter.add(good, weight = 0.5).isComplete) }
        assertTrue(voter.add(good, weight = 1.0).isComplete)
    }

    @Test
    fun resetForgetsFrames() {
        val voter = BackFrameVoter()
        repeat(2) { voter.add(good) }
        voter.reset()
        assertFalse(voter.add(good).isComplete)
    }
}
