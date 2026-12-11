package io.github.blackmesacanteen.idcardocr.core.idcard

/**
 * The voted back side after the latest frame.
 *
 * 最新一帧之后的背面投票结果。
 *
 * @property card the stable fields only. / 只含稳定的字段。
 * @property stableFields which fields are stable. / 哪些字段已稳定。
 * @property isComplete both fields are stable. / 两个字段都已稳定。
 * @property partial the leading value of every field, stable or not, with its vote. / 每个字段的
 *   领先值（不论是否稳定）及其得票。
 */
public class BackVoteResult(
    public val card: IdCardBack,
    public val stableFields: Set<BackField>,
    public val isComplete: Boolean,
    public val partial: BackPartialResult,
) {
    /**
     * Equal when all properties are equal.
     *
     * 所有属性都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is BackVoteResult && card == other.card && stableFields == other.stableFields &&
            isComplete == other.isComplete && partial == other.partial

    /**
     * Hash of all properties.
     *
     * 所有属性的哈希值。
     */
    override fun hashCode(): Int {
        var result = card.hashCode()
        result = 31 * result + stableFields.hashCode()
        result = 31 * result + isComplete.hashCode()
        result = 31 * result + partial.hashCode()
        return result
    }

    /**
     * Masked through [IdCardBack.toString].
     *
     * 经由 [IdCardBack.toString] 脱敏。
     */
    override fun toString(): String =
        "BackVoteResult(card=$card, stableFields=$stableFields, isComplete=$isComplete, partial=$partial)"
}

/**
 * The leading value of every back field that has been read, and its vote.
 *
 * 每个已读到的背面字段的领先值及其得票。
 */
public class BackPartialResult(
    /**
     * The leading values.
     *
     * 领先的值。
     */
    public val card: IdCardBack,
    /**
     * For each field that has a value in [card], how it was voted.
     *
     * [card] 中有值的每个字段的投票情况。
     */
    public val votes: Map<BackField, FieldVote>,
) {
    /**
     * Equal when [card] and [votes] are equal.
     *
     * [card] 和 [votes] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is BackPartialResult && card == other.card && votes == other.votes

    /**
     * Hash of [card] and [votes].
     *
     * [card] 与 [votes] 的哈希值。
     */
    override fun hashCode(): Int = 31 * card.hashCode() + votes.hashCode()

    /**
     * Masked through [IdCardBack.toString].
     *
     * 经由 [IdCardBack.toString] 脱敏。
     */
    override fun toString(): String = "BackPartialResult(card=$card, votes=$votes)"
}

/**
 * Votes on the back side across frames, like [FrameVoter] does for the front: a field is stable
 * when its value's total vote weight in the last [window] frames reaches [required]. The back is
 * complete when the issuing authority and the validity period are both stable.
 *
 * Not thread-safe; use from one thread.
 *
 * 像 [FrameVoter] 对正面那样，跨帧对背面投票：某字段的值在最近 [window] 帧中的权重总和达到
 * [required] 时视为稳定。签发机关和有效期限都稳定时，背面识别完成。
 *
 * 非线程安全；请在单一线程中使用。
 */
public class BackFrameVoter(
    required: Int = FrameVoter.DEFAULT_REQUIRED,
    window: Int = FrameVoter.DEFAULT_WINDOW,
) {
    private val votes = VoteWindow<IdCardBack>(required, window)

    /**
     * Adds one frame's result with a vote [weight] in 0..1 and returns the vote so far.
     *
     * 加入一帧的结果（投票权重 [weight] 取值 0..1），返回当前的投票结果。
     */
    public fun add(frame: IdCardBack, weight: Double = 1.0): BackVoteResult {
        votes.add(frame, weight)
        val authority = votes.stable { it.issuingAuthority }
        val validity = votes.stable { it.validity }
        val stableFields = buildSet {
            if (authority != null) add(BackField.ISSUING_AUTHORITY)
            if (validity != null) add(BackField.VALIDITY)
        }
        val warnings = BackWarning.entries.filterTo(mutableSetOf()) { warning ->
            votes.isStable { warning in it.warnings }
        }
        val card = IdCardBack(authority, validity, warnings)
        return BackVoteResult(card, stableFields, stableFields.size == BackField.entries.size, partial(card))
    }

    /**
     * Forgets all frames.
     *
     * 清除所有帧。
     */
    public fun reset() {
        votes.clear()
    }

    private fun partial(stable: IdCardBack): BackPartialResult {
        val fieldVotes = mutableMapOf<BackField, FieldVote>()
        fun <T : Any> pick(field: BackField, stableValue: T?, selector: (IdCardBack) -> T?): T? {
            val totals = votes.totals(selector)
            val value = stableValue ?: totals.entries.maxByOrNull { it.value }?.key ?: return null
            fieldVotes[field] = FieldVote(votes.share(totals[value] ?: 0.0), isStable = stableValue != null)
            return value
        }
        val leadingValidity = pick(BackField.VALIDITY, stable.validity) { it.validity }
        val card = IdCardBack(
            issuingAuthority = pick(BackField.ISSUING_AUTHORITY, stable.issuingAuthority) { it.issuingAuthority },
            validity = leadingValidity,
            // Warnings of the leading validity period, so an unstable result still says why it looks wrong.
            // 领先有效期限的警告，使尚未稳定的结果也能说明哪里不对。
            warnings = stable.warnings.ifEmpty {
                votes.leading { frame -> frame.warnings.takeIf { frame.validity == leadingValidity } }.orEmpty()
            },
        )
        return BackPartialResult(card, fieldVotes)
    }
}
