package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront
import io.github.blackmesacanteen.idcardocr.core.idcard.PartialResult

/**
 * The outcome of [IdCardScanner.process] for one frame. Immutable; [toString] never shows
 * recognised data.
 *
 * [IdCardScanner.process] 对一帧的处理结果。不可变；[toString] 从不显示识别出的数据。
 */
public sealed interface ScanProgress {
    /**
     * The frame was not read: no card was found, or the [FrameQualityGate] rejected it. The vote
     * is unchanged.
     *
     * 该帧未被识别：未找到卡片，或被 [FrameQualityGate] 拒绝。投票状态不变。
     *
     * @property hint what the user should change. / 用户应做的调整。
     */
    public data class Rejected(val hint: FrameHint) : ScanProgress

    /**
     * The frame was read and voted on, but not every required field is stable yet.
     *
     * 该帧已识别并参与投票，但尚非所有必需字段都已稳定。
     *
     * @property stableFields the fields with a stable value so far (required or not). / 目前已有
     *   稳定值的字段（无论是否必需）。
     * @property required the fields a complete result needs. / 完整结果所需的字段。
     * @property partial the leading value of every field so far, stable or not, for live
     *   feedback; personal data that must stay in memory. / 目前每个字段领先的值（无论是否稳定），
     *   用于实时反馈；属于个人数据，只能保存在内存中。
     */
    public data class InProgress(
        val stableFields: Set<CardField>,
        val required: Set<CardField>,
        val partial: PartialResult,
    ) : ScanProgress

    /**
     * All required fields are stable. The scanner has already forgotten its frames, so the next
     * [IdCardScanner.process] call starts a new scan.
     *
     * 所有必需字段均已稳定。扫描器已清除之前的帧，因此下一次 [IdCardScanner.process] 调用将开始
     * 新的扫描。
     *
     * @property card the result; personal data that must stay in memory. / 识别结果；属于个人数据，
     *   只能保存在内存中。
     */
    public data class Complete(val card: IdCardFront) : ScanProgress

    /**
     * The scan did not complete within the time-out (counted from the first accepted frame). The
     * scanner has already forgotten its frames, so the next [IdCardScanner.process] call starts a
     * new scan.
     *
     * 扫描未能在超时时间内完成（从第一帧被接受时开始计时）。扫描器已清除之前的帧，因此下一次
     * [IdCardScanner.process] 调用将开始新的扫描。
     *
     * @property partial what was read: the stable and the leading values; personal data that must
     *   stay in memory. / 已读出的内容：稳定值和领先的值；属于个人数据，只能保存在内存中。
     * @property missing the required fields that are not stable. / 尚未稳定的必需字段。
     * @property lastHint the hint of the last frame if it was rejected, otherwise
     *   [FrameHint.NONE]. / 若最后一帧被拒绝则为其提示，否则为 [FrameHint.NONE]。
     */
    public data class TimedOut(
        val partial: PartialResult,
        val missing: Set<CardField>,
        val lastHint: FrameHint,
    ) : ScanProgress
}
