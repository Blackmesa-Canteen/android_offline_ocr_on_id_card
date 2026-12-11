package io.github.blackmesacanteen.idcardocr.scanner

import android.graphics.Bitmap

/**
 * Port: decides whether an upright card image is good enough to read, and how much its result
 * should count.
 *
 * Contract for implementations: called on the thread that drives [IdCardScanner], one call at a
 * time; the card image belongs to the scanner, so do not recycle it or keep a reference to it.
 * Memory only, as for [OcrEngine]. If the implementation holds resources, also implement
 * [AutoCloseable]: [IdCardScanner.close] then closes it.
 *
 * 端口：判断摆正后的卡片图像是否足以识别，以及其结果应占多大分量。
 *
 * 实现须遵守的约定：在驱动 [IdCardScanner] 的线程上调用，每次只有一个调用；卡片图像归扫描器所有，
 * 不要 recycle 它或保留它的引用。只在内存中处理，与 [OcrEngine] 相同。若实现持有资源，请同时实现
 * [AutoCloseable]：[IdCardScanner.close] 会关闭它。
 */
public interface FrameQualityGate {
    /**
     * Checks [card], the output of the [CardRectifier].
     *
     * 检查 [card]，即 [CardRectifier] 的输出。
     *
     * @param card the upright card; read-only for this call. / 摆正后的卡片；本次调用中只读。
     */
    public fun check(card: Bitmap): FrameQuality
}

/**
 * What the user can do to get a readable frame.
 *
 * 用户为获得可识别的画面可以做的调整。
 */
public enum class FrameHint {
    /**
     * Nothing to change.
     *
     * 无需调整。
     */
    NONE,

    /**
     * No card was found in the frame.
     *
     * 画面中未找到卡片。
     */
    NO_CARD,

    /**
     * The image is blurred: hold the phone and the card still.
     *
     * 图像模糊：请保持手机和卡片稳定。
     */
    HOLD_STILL,

    /**
     * Reflections cover part of the card: tilt it.
     *
     * 反光遮住了卡片的一部分：请倾斜卡片。
     */
    GLARE,

    /**
     * The image is too dark: add light or turn on the torch.
     *
     * 图像太暗：请增加光线或打开手电筒。
     */
    TOO_DARK,

    /**
     * The other side of the card is needed: turn the card over.
     *
     * 需要卡片的另一面：请将卡片翻面。
     */
    TURN_CARD,
}

/**
 * The verdict of a [FrameQualityGate] on one card image. Immutable.
 *
 * [FrameQualityGate] 对一张卡片图像的判定结果。不可变。
 *
 * @property accepted whether the image is read at all. / 是否识别该图像。
 * @property sharpness a relative score in 0..1 used as the frame's vote weight in
 *   [io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter]; 1.0 means sharp enough to count
 *   as a full vote. / 0..1 的相对评分，用作该帧在
 *   [io.github.blackmesacanteen.idcardocr.core.idcard.FrameVoter] 中的投票权重；1.0 表示清晰到可以
 *   算作一整票。
 * @property hint what the user should change; shown when the frame is rejected. / 用户应做的调整；
 *   在帧被拒绝时显示。
 * @throws IllegalArgumentException if [sharpness] is not in 0..1 (NaN included). / [sharpness]
 *   不在 0..1 之内（包括 NaN）时抛出。
 */
public class FrameQuality(
    public val accepted: Boolean,
    public val sharpness: Double = 1.0,
    public val hint: FrameHint = FrameHint.NONE,
) {
    init {
        require(sharpness in 0.0..1.0) { "sharpness must be in 0..1" }
    }

    /**
     * Equal when [accepted], [sharpness] (compared like [Double.equals]) and [hint] are equal.
     *
     * [accepted]、[sharpness]（按 [Double.equals] 的方式比较）和 [hint] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is FrameQuality && accepted == other.accepted && sharpness.equals(other.sharpness) &&
            hint == other.hint

    /**
     * Hash of [accepted], [sharpness] and [hint].
     *
     * [accepted]、[sharpness] 与 [hint] 的哈希值。
     */
    override fun hashCode(): Int {
        var result = accepted.hashCode()
        result = 31 * result + sharpness.hashCode()
        result = 31 * result + hint.hashCode()
        return result
    }

    /**
     * For example `FrameQuality(accepted=true, sharpness=1.0, hint=NONE)`.
     *
     * 例如 `FrameQuality(accepted=true, sharpness=1.0, hint=NONE)`。
     */
    override fun toString(): String = "FrameQuality(accepted=$accepted, sharpness=$sharpness, hint=$hint)"

    /**
     * Common values.
     *
     * 常用取值。
     */
    public companion object {
        /**
         * Accepted at full weight, nothing to change.
         *
         * 以满权重接受，无需调整。
         */
        public val ACCEPTED: FrameQuality = FrameQuality(accepted = true)
    }
}

/**
 * The default [FrameQualityGate]: accepts every image at full weight. Stateless and thread-safe.
 *
 * 默认的 [FrameQualityGate]：以满权重接受所有图像。无状态，线程安全。
 */
public object AcceptAllGate : FrameQualityGate {
    /**
     * Always [FrameQuality.ACCEPTED].
     *
     * 总是返回 [FrameQuality.ACCEPTED]。
     */
    override fun check(card: Bitmap): FrameQuality = FrameQuality.ACCEPTED
}
