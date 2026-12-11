package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardFront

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
     */
    public data class InProgress(
        val stableFields: Set<CardField>,
        val required: Set<CardField>,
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
}
