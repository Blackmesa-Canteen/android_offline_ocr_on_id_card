package io.github.blackmesacanteen.idcardocr.scan

import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.FieldVote
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.core.idcard.InvalidIdNumber
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult
import io.github.blackmesacanteen.idcardocr.core.idcard.VoteResult
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The reasons of a timed-out scan. Fictional values; the ID text uses the unassigned region 990101.
 *
 * 超时扫描的原因。虚构数据；身份号码文本使用未分配的地区码 990101。
 */
class IncompleteScanTest {
    private val stable = FieldVote(share = 1.0, isStable = true)
    private val leading = FieldVote(share = 0.4, isStable = false)

    @Test
    fun `invalid ID number, unstable and missing fields`() {
        val card = IdCardFront(
            name = "张三",
            ethnicity = "汉",
            invalidIdNumber = InvalidIdNumber("990101199001011231", IdNumberError.CHECKSUM),
        )
        val votes = mapOf(CardField.NAME to stable, CardField.ETHNICITY to leading, CardField.ID_NUMBER to leading)
        val timedOut = ScanProgress.TimedOut(
            partial = PartialResult(card, votes),
            missing = setOf(CardField.ETHNICITY, CardField.ADDRESS, CardField.ID_NUMBER),
            lastHint = FrameHint.NONE,
        )
        val scan = IncompleteScan.from(timedOut)
        assertEquals(votes, scan.votes)
        assertEquals(
            listOf(
                IncompleteReason.NotStable(CardField.ETHNICITY),
                IncompleteReason.NotFound(CardField.ADDRESS),
                IncompleteReason.IdNumberInvalid(IdNumberError.CHECKSUM),
            ),
            scan.reasons,
        )
    }

    @Test
    fun `nothing read means no card`() {
        val timedOut = ScanProgress.TimedOut(
            partial = PartialResult(IdCardFront(), emptyMap()),
            missing = VoteResult.REQUIRED_FIELDS,
            lastHint = FrameHint.NONE,
        )
        val reasons = IncompleteScan.from(timedOut).reasons
        assertEquals(IncompleteReason.NoCard, reasons.first())
        assertEquals(1 + VoteResult.REQUIRED_FIELDS.size, reasons.size)
    }

    @Test
    fun `a rejected last frame is reported first`() {
        val timedOut = ScanProgress.TimedOut(
            partial = PartialResult(IdCardFront(name = "张三"), mapOf(CardField.NAME to leading)),
            missing = setOf(CardField.NAME),
            lastHint = FrameHint.GLARE,
        )
        assertEquals(
            listOf(IncompleteReason.LastFrame(FrameHint.GLARE), IncompleteReason.NotStable(CardField.NAME)),
            IncompleteScan.from(timedOut).reasons,
        )
    }
}
