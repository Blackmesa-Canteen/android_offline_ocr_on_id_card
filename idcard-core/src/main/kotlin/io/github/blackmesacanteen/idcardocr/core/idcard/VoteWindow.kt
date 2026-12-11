package io.github.blackmesacanteen.idcardocr.core.idcard

/**
 * A sliding window of weighted per-frame results, with the vote arithmetic shared by the voters:
 * the total weight of each value, the stable value (total weight at least `required`), and the
 * leading value. The most recent frame wins ties.
 *
 * Not thread-safe; owned by one voter.
 *
 * 带权重的逐帧结果滑动窗口，以及各投票器共用的计票逻辑：每个值的权重总和、稳定值（权重总和不少于
 * `required`）和领先值。权重相同时以最近一帧为准。
 *
 * 非线程安全；由单个投票器持有。
 */
internal class VoteWindow<C : Any>(private val required: Int, private val window: Int) {
    init {
        require(window >= 1 && required in 1..window) { "need 1 <= required <= window" }
    }

    private class Frame<C>(val card: C, val weight: Double)

    private val frames = ArrayDeque<Frame<C>>(window)

    /**
     * Adds a frame and drops the oldest one beyond the window.
     *
     * 加入一帧，并丢弃超出窗口的最旧一帧。
     */
    fun add(card: C, weight: Double) {
        require(weight in 0.0..1.0) { "weight must be in 0..1" }
        frames.addLast(Frame(card, weight))
        if (frames.size > window) frames.removeFirst()
    }

    fun clear() {
        frames.clear()
    }

    /**
     * Total weight per value, most recent first.
     *
     * 每个值的权重总和，最近的在前。
     */
    fun <T : Any> totals(selector: (C) -> T?): LinkedHashMap<T, Double> {
        val totals = LinkedHashMap<T, Double>()
        for (frame in frames.asReversed()) {
            val value = selector(frame.card) ?: continue
            totals[value] = (totals[value] ?: 0.0) + frame.weight
        }
        return totals
    }

    fun <T : Any> stable(selector: (C) -> T?): T? =
        totals(selector).entries.filter { isEnough(it.value) }.maxByOrNull { it.value }?.key

    fun <T : Any> leading(selector: (C) -> T?): T? =
        totals(selector).entries.maxByOrNull { it.value }?.key

    /**
     * True if frames carrying [predicate] together weigh enough to count as stable.
     *
     * 满足 [predicate] 的帧权重总和足以视为稳定时为 true。
     */
    fun isStable(predicate: (C) -> Boolean): Boolean =
        isEnough(frames.filter { predicate(it.card) }.sumOf { it.weight })

    /**
     * [weight] as a share of the window's total weight, in 0..1.
     *
     * [weight] 占窗口总权重的比例，范围 0..1。
     */
    fun share(weight: Double): Double {
        val total = frames.sumOf { it.weight }
        return if (total > 0.0) (weight / total).coerceIn(0.0, 1.0) else 0.0
    }

    private fun isEnough(total: Double): Boolean = total >= required - EPSILON

    private companion object {
        const val EPSILON = 1e-9
    }
}
