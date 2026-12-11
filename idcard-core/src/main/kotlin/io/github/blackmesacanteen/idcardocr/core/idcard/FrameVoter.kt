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
public data class VoteResult(
    /**
     * The stable value of each field (null where no value is stable yet), and the warnings that
     * are themselves stable.
     *
     * 每个字段的稳定值（尚无稳定值时为 null），以及本身已稳定的警告。
     */
    val card: IdCardFront,
    /**
     * The fields that have a stable value.
     *
     * 已有稳定值的字段。
     */
    val stableFields: Set<CardField>,
    /**
     * True once [REQUIRED_FIELDS] are all stable and the ID number is an 18-character,
     * checksum-validated one.
     *
     * 当 [REQUIRED_FIELDS] 全部稳定且身份号码为通过校验位验证的 18 位号码时为 true。
     */
    val isComplete: Boolean,
) {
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
        return VoteResult(card, stableFields, isComplete)
    }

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
    private fun <T : Any> stableValue(selector: (IdCardFront) -> T?): T? {
        val totals = LinkedHashMap<T, Double>()
        // Newest first, so that on a tie maxByOrNull (which keeps the first maximum) picks the
        // most recently seen value.
        // 从最新的帧开始遍历：maxByOrNull 在相同时保留第一个最大值，因此会选中最近出现的值。
        for (frame in frames.asReversed()) {
            val value = selector(frame.card) ?: continue
            totals[value] = (totals[value] ?: 0.0) + frame.weight
        }
        return totals.entries
            .filter { isEnough(it.value) }
            .maxByOrNull { it.value }
            ?.key
    }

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
