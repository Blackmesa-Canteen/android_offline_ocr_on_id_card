package io.github.blackmesacanteen.idcardocr.core.idcard

/**
 * A field of [IdCardFront] that [FrameVoter] votes on.
 *
 * [FrameVoter] 投票的 [IdCardFront] 字段。
 */
public enum class CardField {
    /**
     * [IdCardFront.name].
     *
     * 姓名。
     */
    NAME,

    /**
     * [IdCardFront.gender].
     *
     * 性别。
     */
    GENDER,

    /**
     * [IdCardFront.ethnicity].
     *
     * 民族。
     */
    ETHNICITY,

    /**
     * [IdCardFront.birthDate].
     *
     * 出生日期。
     */
    BIRTH_DATE,

    /**
     * [IdCardFront.address].
     *
     * 住址。
     */
    ADDRESS,

    /**
     * [IdCardFront.idNumber].
     *
     * 公民身份号码。
     */
    ID_NUMBER,
}

/**
 * The fields agreed on over the recent frames. Immutable; [toString] is masked through
 * [IdCardFront.toString].
 *
 * 最近若干帧达成一致的字段。不可变；[toString] 经由 [IdCardFront.toString] 打码。
 */
public class VoteResult(
    /**
     * The stable value of each field (null where no value is stable yet), and the warnings that
     * are themselves stable.
     *
     * 每个字段的稳定值（尚无稳定值时为 null），以及本身已稳定的警告。
     */
    public val card: IdCardFront,
    /**
     * The fields that have a stable value.
     *
     * 已有稳定值的字段。
     */
    public val stableFields: Set<CardField>,
    /**
     * True once [REQUIRED_FIELDS] are all stable and the ID number is an 18-character,
     * checksum-validated one.
     *
     * 当 [REQUIRED_FIELDS] 全部稳定且身份号码为通过校验位验证的 18 位号码时为 true。
     */
    public val isComplete: Boolean,
    /**
     * The best value of every field so far, stable or not, for showing progress while scanning.
     *
     * 目前每个字段的最佳值（无论是否稳定），用于在扫描过程中显示进度。
     */
    public val partial: PartialResult = PartialResult(card, emptyMap()),
) {
    /**
     * Equal when all properties are equal.
     *
     * 所有属性都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is VoteResult && card == other.card && stableFields == other.stableFields &&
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
     * Masked through [IdCardFront.toString] and [PartialResult.toString].
     *
     * 经由 [IdCardFront.toString] 和 [PartialResult.toString] 脱敏。
     */
    override fun toString(): String =
        "VoteResult(card=$card, stableFields=$stableFields, isComplete=$isComplete, partial=$partial)"

    /**
     * Constants.
     *
     * 常量。
     */
    public companion object {
        /**
         * The fields that must be stable for a complete result.
         *
         * 结果完整所必须稳定的字段。
         */
        public val REQUIRED_FIELDS: Set<CardField> =
            setOf(CardField.NAME, CardField.ETHNICITY, CardField.ADDRESS, CardField.ID_NUMBER)
    }
}

/**
 * How the value shown for one field in [PartialResult] was voted. Numbers only. Immutable.
 *
 * [PartialResult] 中某字段所显示的值的投票情况。只有数字。不可变。
 *
 * @property share the weight of the frames that read this value over the weight of all frames in
 *   the window, in 0..1. / 读出该值的各帧权重之和占窗口内所有帧权重之和的比例，范围 0..1。
 * @property isStable whether the value is stable, that is, it is the value a complete result
 *   would have (for gender and birth date also when taken from a stable ID number). For the ID
 *   number, a [PartialResult.card]'s [IdCardFront.invalidIdNumber] is never stable. / 该值是否
 *   稳定，即完整结果会采用的值（性别和出生日期取自已稳定的身份号码时也算）。对身份号码而言，
 *   [PartialResult.card] 中的 [IdCardFront.invalidIdNumber] 从不算稳定。
 */
public class FieldVote(
    public val share: Double,
    public val isStable: Boolean,
) {
    /**
     * Equal when [share] (compared like [Double.equals]) and [isStable] are equal.
     *
     * [share]（按 [Double.equals] 的方式比较）和 [isStable] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is FieldVote && share.equals(other.share) && isStable == other.isStable

    /**
     * Hash of [share] and [isStable].
     *
     * [share] 与 [isStable] 的哈希值。
     */
    override fun hashCode(): Int = 31 * share.hashCode() + isStable.hashCode()

    /**
     * For example `FieldVote(share=0.6, isStable=false)`.
     *
     * 例如 `FieldVote(share=0.6, isStable=false)`。
     */
    override fun toString(): String = "FieldVote(share=$share, isStable=$isStable)"
}

/**
 * The leading value of every field over the vote window, for live feedback while scanning: the
 * stable value where there is one, otherwise the value with the largest total weight (on a tie,
 * the most recently seen one). For the ID number, the leading text may be an
 * [IdCardFront.invalidIdNumber] (valid and invalid readings compete by weight; on a tie the valid
 * one wins). Personal data that must stay in memory; [toString] is masked. Immutable.
 *
 * 投票窗口内每个字段领先的值，用于扫描过程中的实时反馈：有稳定值时取稳定值，否则取权重总和最大
 * 的值（相同时取最近出现的）。身份号码领先的文本可能是 [IdCardFront.invalidIdNumber]（有效与无效的
 * 读数按权重竞争；相同时有效者胜出）。属于个人数据，只能保存在内存中；[toString] 已脱敏。不可变。
 *
 * @property card the leading values; [IdCardFront.warnings] are the stable warnings. / 领先的值；
 *   [IdCardFront.warnings] 为已稳定的警告。
 * @property votes for each field that has a value in [card], how it was voted. / [card] 中有值的
 *   每个字段的投票情况。
 */
public class PartialResult(
    public val card: IdCardFront,
    public val votes: Map<CardField, FieldVote>,
) {
    /**
     * Equal when [card] and [votes] are equal.
     *
     * [card] 和 [votes] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is PartialResult && card == other.card && votes == other.votes

    /**
     * Hash of [card] and [votes].
     *
     * [card] 与 [votes] 的哈希值。
     */
    override fun hashCode(): Int = 31 * card.hashCode() + votes.hashCode()

    /**
     * Masked through [IdCardFront.toString].
     *
     * 经由 [IdCardFront.toString] 脱敏。
     */
    override fun toString(): String = "PartialResult(card=$card, votes=$votes)"
}

/**
 * Accumulates the parse results of consecutive frames and decides which field values are stable.
 *
 * Each frame has a weight in 0..1 (default 1.0), for example a sharpness score, so that a blurred
 * frame counts for less than a sharp one (focus-weighted integration of per-frame results:
 * Petrova, Bulatov, Arlazarov, ICMV 2019, arXiv:1911.12028). Within the last [window] frames, a
 * value is stable when the weights of the frames that read it add up to at least [required]; if
 * several values qualify, the one with the larger total wins, and on a tie the most recently seen
 * one. When every weight is 1.0 this is plain "seen in N of the last M frames". Because no weight
 * exceeds 1.0, a value always needs at least [required] frames, so one sharp misread can never
 * decide a field on its own. Frames that are all weighted below `required / window` can never
 * make a field stable; such frames should be rejected (and the user asked to hold still) instead.
 *
 * Gender and birth date that are not stable themselves are taken from a stable ID number.
 *
 * Not thread-safe: use one instance from one thread (or serialise the calls).
 *
 * 累积连续帧的解析结果，并判断哪些字段值已稳定。
 *
 * 每帧有一个 0..1 的权重（默认 1.0），例如清晰度评分，使模糊帧的分量低于清晰帧（按对焦程度加权整合
 * 逐帧结果：Petrova、Bulatov、Arlazarov，ICMV 2019，arXiv:1911.12028）。在最近 [window] 帧中，
 * 读出某个值的各帧权重之和达到 [required] 时，该值即为稳定；若有多个值满足，取总和较大者，相同时取
 * 最近出现的。所有权重均为 1.0 时，即为普通的“最近 M 帧中出现 N 次”。由于权重不超过 1.0，一个值
 * 至少需要 [required] 帧，单帧清晰的误读永远不能单独决定字段。若所有帧的权重都低于
 * `required / window`，字段将无法稳定；这类帧应直接拒绝（并提示用户保持稳定）。
 *
 * 本身未稳定的性别和出生日期取自已稳定的身份号码。
 *
 * 非线程安全：一个实例只在一个线程中使用（或将调用串行化）。
 *
 * @param required the total weight a value needs; 1..[window]. / 一个值所需的权重总和，范围
 *   1..[window]。
 * @param window how many recent frames are kept; at least 1. / 保留的最近帧数，至少为 1。
 */
public class FrameVoter(
    private val required: Int = DEFAULT_REQUIRED,
    private val window: Int = DEFAULT_WINDOW,
) {
    init {
        require(window >= 1 && required in 1..window) { "need 1 <= required <= window" }
    }

    private class Frame(val card: IdCardFront, val weight: Double)

    private val frames = ArrayDeque<Frame>(window)

    /**
     * Adds the parse result of one frame with the given [weight] and returns the vote over the
     * last [window] frames, this one included.
     *
     * 以给定的 [weight] 加入一帧的解析结果，并返回包括该帧在内最近 [window] 帧的投票结果。
     *
     * @param weight how much this frame counts, in 0..1. Use 1.0 when there is no quality score.
     *   / 该帧的分量，范围 0..1；没有质量评分时用 1.0。
     * @throws IllegalArgumentException if [weight] is not in 0..1 (NaN included). / [weight]
     *   不在 0..1 之内（包括 NaN）时抛出。
     */
    public fun add(frame: IdCardFront, weight: Double = 1.0): VoteResult {
        require(weight in 0.0..1.0) { "weight must be in 0..1" }
        frames.addLast(Frame(frame, weight))
        if (frames.size > window) frames.removeFirst()

        val stableFields = mutableSetOf<CardField>()
        fun <T : Any> field(field: CardField, selector: (IdCardFront) -> T?): T? =
            stableValue(selector)?.also { stableFields += field }

        val idNumber = field(CardField.ID_NUMBER) { it.idNumber }
        val card = IdCardFront(
            name = field(CardField.NAME) { it.name },
            gender = field(CardField.GENDER) { it.gender } ?: idNumber?.gender,
            ethnicity = field(CardField.ETHNICITY) { it.ethnicity },
            birthDate = field(CardField.BIRTH_DATE) { it.birthDate } ?: idNumber?.birthDate,
            address = field(CardField.ADDRESS) { it.address },
            idNumber = idNumber,
            warnings = ParseWarning.entries.filterTo(mutableSetOf()) { warning ->
                isEnough(frames.filter { warning in it.card.warnings }.sumOf { it.weight })
            },
        )
        val isComplete = stableFields.containsAll(VoteResult.REQUIRED_FIELDS) &&
            idNumber?.isLegacy == false
        return VoteResult(card, stableFields, isComplete, partial(card, stableFields))
    }

    /**
     * The leading value of each field; see [PartialResult].
     *
     * 每个字段领先的值；见 [PartialResult]。
     */
    private fun partial(stable: IdCardFront, stableFields: Set<CardField>): PartialResult {
        val windowWeight = frames.sumOf { it.weight }
        val votes = mutableMapOf<CardField, FieldVote>()
        fun share(weight: Double) = if (windowWeight > 0.0) (weight / windowWeight).coerceIn(0.0, 1.0) else 0.0
        fun <T : Any> pick(field: CardField, stableValue: T?, selector: (IdCardFront) -> T?): T? {
            val totals = totals(selector)
            val value = stableValue ?: leading(totals) ?: return null
            votes[field] = FieldVote(share(totals[value] ?: 0.0), isStable = stableValue != null)
            return value
        }
        // Valid and invalid ID readings compete as one field; on a tie the valid one wins.
        // 有效与无效的身份号码读数作为同一字段竞争；相同时有效者胜出。
        val idTotals = totals { it.idNumber ?: it.invalidIdNumber }
        val idLeader: Any? = stable.idNumber ?: idTotals.entries
            .maxWithOrNull(compareBy<Map.Entry<Any, Double>>({ it.value }, { it.key is IdNumber }))?.key
        if (idLeader != null) {
            votes[CardField.ID_NUMBER] = FieldVote(
                share(idTotals[idLeader] ?: 0.0),
                isStable = CardField.ID_NUMBER in stableFields,
            )
        }
        val card = IdCardFront(
            name = pick(CardField.NAME, stable.name) { it.name },
            gender = pick(CardField.GENDER, stable.gender) { it.gender },
            ethnicity = pick(CardField.ETHNICITY, stable.ethnicity) { it.ethnicity },
            birthDate = pick(CardField.BIRTH_DATE, stable.birthDate) { it.birthDate },
            address = pick(CardField.ADDRESS, stable.address) { it.address },
            idNumber = idLeader as? IdNumber,
            warnings = stable.warnings,
            invalidIdNumber = idLeader as? InvalidIdNumber,
        )
        return PartialResult(card, votes)
    }

    /**
     * Total weight of each value in the window, newest value first.
     *
     * 窗口内每个值的权重总和，最新出现的值在前。
     */
    private fun <T : Any> totals(selector: (IdCardFront) -> T?): LinkedHashMap<T, Double> {
        val totals = LinkedHashMap<T, Double>()
        // Newest first, so that on a tie maxByOrNull (which keeps the first maximum) picks the
        // most recently seen value.
        // 从最新的帧开始遍历：maxByOrNull 在相同时保留第一个最大值，因此会选中最近出现的值。
        for (frame in frames.asReversed()) {
            val value = selector(frame.card) ?: continue
            totals[value] = (totals[value] ?: 0.0) + frame.weight
        }
        return totals
    }

    /**
     * The value with the largest total, the most recently seen one on a tie.
     *
     * 权重总和最大的值，相同时取最近出现的。
     */
    private fun <T : Any> leading(totals: Map<T, Double>): T? = totals.entries.maxByOrNull { it.value }?.key

    /**
     * Forgets all frames.
     *
     * 清除所有帧。
     */
    public fun reset() {
        frames.clear()
    }

    /**
     * The value whose frames weigh at least [required] in total; if several do, the heaviest, and
     * on a tie the most recently seen one.
     *
     * 各帧权重之和至少为 [required] 的值；若有多个，取总和最大者，相同时取最近出现的。
     */
    private fun <T : Any> stableValue(selector: (IdCardFront) -> T?): T? =
        totals(selector).entries
            .filter { isEnough(it.value) }
            .maxByOrNull { it.value }
            ?.key

    /**
     * Whether a total weight reaches [required], allowing for rounding in the sum.
     *
     * 权重总和是否达到 [required]（容许求和时的舍入误差）。
     */
    private fun isEnough(total: Double): Boolean = total >= required - EPSILON

    /**
     * Defaults.
     *
     * 默认值。
     */
    public companion object {
        /**
         * Default total weight a value needs (three full-weight frames).
         *
         * 一个值默认所需的权重总和（三帧满权重）。
         */
        public const val DEFAULT_REQUIRED: Int = 3

        /**
         * Default number of recent frames kept.
         *
         * 默认保留的最近帧数。
         */
        public const val DEFAULT_WINDOW: Int = 5

        private const val EPSILON = 1e-9
    }
}
