package io.github.blackmesacanteen.idcardocr.scan

import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.FieldVote
import io.github.blackmesacanteen.idcardocr.core.idcard.IdNumberError
import io.github.blackmesacanteen.idcardocr.scanner.FrameHint
import io.github.blackmesacanteen.idcardocr.scanner.ScanProgress

/**
 * Why a scan did not complete in time; the result screen puts each into words. Holds no
 * recognised data.
 *
 * 扫描未能按时完成的原因；结果界面把每一条转换为文字。不含识别出的数据。
 */
sealed interface IncompleteReason {
    /**
     * No card text was read, or the last frame showed no card.
     *
     * 未读到卡片文字，或最后一帧中没有卡片。
     */
    data object NoCard : IncompleteReason

    /**
     * The last frame was rejected for this reason (blur, glare, too dark).
     *
     * 最后一帧因此原因被拒绝（模糊、反光、太暗）。
     */
    data class LastFrame(val hint: FrameHint) : IncompleteReason

    /**
     * Text like the ID number was read but it is not valid.
     *
     * 读到了类似身份号码的文本，但它无效。
     */
    data class IdNumberInvalid(val error: IdNumberError) : IncompleteReason

    /**
     * The field was read, but not the same way in enough frames.
     *
     * 读到了该字段，但在足够多的帧中读法不一致。
     */
    data class NotStable(val field: CardField) : IncompleteReason

    /**
     * The field was not found in any recent frame.
     *
     * 最近的帧中都没有找到该字段。
     */
    data class NotFound(val field: CardField) : IncompleteReason

    /**
     * A back field was read, but not the same way in enough frames.
     *
     * 读到了某个背面字段，但在足够多的帧中读法不一致。
     */
    data class BackNotStable(val field: BackField) : IncompleteReason

    /**
     * A back field was not read at all.
     *
     * 完全没有读到某个背面字段。
     */
    data class BackNotFound(val field: BackField) : IncompleteReason
}

/**
 * The part of a timed-out scan that the result screen needs besides the card: how each shown value
 * was voted, and why the scan did not complete. Holds no recognised text.
 *
 * 超时扫描中结果界面除卡片之外所需的部分：每个显示值的投票情况，以及扫描未完成的原因。不含识别出的
 * 文本。
 */
data class IncompleteScan(
    val votes: Map<CardField, FieldVote>,
    val reasons: List<IncompleteReason>,
    val backVotes: Map<BackField, FieldVote> = emptyMap(),
) {
    companion object {
        /**
         * The reasons for [timedOut], in card order: first what was wrong with the last frame,
         * then each missing required field.
         *
         * [timedOut] 的原因，按卡面顺序：先是最后一帧的问题，然后是每个缺失的必需字段。
         */
        fun from(timedOut: ScanProgress.TimedOut): IncompleteScan {
            val card = timedOut.partial.card
            val votes = timedOut.partial.votes
            val backVotes = timedOut.backPartial?.votes.orEmpty()
            val sideVotes = if (timedOut.side == CardSide.FRONT) votes else backVotes
            val reasons = mutableListOf<IncompleteReason>()
            when {
                timedOut.lastHint == FrameHint.NO_CARD || sideVotes.isEmpty() -> reasons += IncompleteReason.NoCard
                timedOut.lastHint != FrameHint.NONE -> reasons += IncompleteReason.LastFrame(timedOut.lastHint)
            }
            val idNumber = card.idNumber
            val invalid = card.invalidIdNumber
            for (field in CardField.entries) {
                val idProblem = field == CardField.ID_NUMBER && (idNumber?.isLegacy == true || invalid != null)
                if (field !in timedOut.missing && !idProblem) continue
                reasons += when {
                    // A 15-digit number cannot be on a current card: report it as a format error.
                    // 现行证件上不可能是 15 位号码：按格式错误报告。
                    field == CardField.ID_NUMBER && idNumber?.isLegacy == true ->
                        IncompleteReason.IdNumberInvalid(IdNumberError.FORMAT)
                    field == CardField.ID_NUMBER && idNumber == null && invalid != null ->
                        IncompleteReason.IdNumberInvalid(invalid.error)
                    field in votes -> IncompleteReason.NotStable(field)
                    else -> IncompleteReason.NotFound(field)
                }
            }
            for (field in timedOut.missingBack) {
                reasons += if (field in backVotes) IncompleteReason.BackNotStable(field) else IncompleteReason.BackNotFound(field)
            }
            return IncompleteScan(votes, reasons, backVotes)
        }
    }
}
