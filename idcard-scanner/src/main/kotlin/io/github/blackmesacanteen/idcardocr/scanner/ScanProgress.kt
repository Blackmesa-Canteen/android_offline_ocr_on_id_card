package io.github.blackmesacanteen.idcardocr.scanner

import io.github.blackmesacanteen.idcardocr.core.idcard.BackField
import io.github.blackmesacanteen.idcardocr.core.idcard.BackPartialResult
import io.github.blackmesacanteen.idcardocr.core.idcard.CardField
import io.github.blackmesacanteen.idcardocr.core.idcard.CardSide
import io.github.blackmesacanteen.idcardocr.core.idcard.IdCardBack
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
     * The frame was not read: the phone moved, no card was found, the [FrameQualityGate] rejected
     * it, or it shows a side that is not needed ([FrameHint.TURN_CARD]). The vote is unchanged.
     *
     * 该帧未被识别：手机在移动、未找到卡片、被 [FrameQualityGate] 拒绝，或显示的是不需要的那一面
     * （[FrameHint.TURN_CARD]）。投票状态不变。
     *
     * @property hint what the user should change. / 用户应做的调整。
     */
    public class Rejected(public val hint: FrameHint) : ScanProgress {
        /**
         * Equal when all properties are equal.
         *
         * 所有属性都相等时即相等。
         */
        override fun equals(other: Any?): Boolean =
            other is Rejected && hint == other.hint

        /**
         * Hash of all properties.
         *
         * 所有属性的哈希值。
         */
        override fun hashCode(): Int = hint.hashCode()

        /**
         * For example `Rejected(hint=GLARE)`.
         *
         * 例如 `Rejected(hint=GLARE)`。
         */
        override fun toString(): String = "Rejected(hint=$hint)"
    }

    /**
     * The frame was read and voted on, but the side being read is not complete yet.
     *
     * 该帧已识别并参与投票，但正在读取的这一面尚未完成。
     *
     * @property side the side this frame shows. / 该帧显示的那一面。
     * @property stableFields front fields with a stable value so far. / 目前已有稳定值的正面字段。
     * @property required the front fields a complete front needs. / 正面完成所需的字段。
     * @property partial the leading value of every front field so far, for live feedback; personal
     *   data that must stay in memory. / 目前每个正面字段领先的值，用于实时反馈；属于个人数据，只能
     *   保存在内存中。
     * @property backStableFields back fields with a stable value so far. / 目前已有稳定值的背面字段。
     * @property backPartial the leading value of every back field so far, or null before the back
     *   was seen. / 目前每个背面字段领先的值；尚未看到背面时为 null。
     * @property completed the sides already complete in this scan. / 本次扫描中已完成的面。
     */
    public class InProgress(
        public val side: CardSide,
        public val stableFields: Set<CardField>,
        public val required: Set<CardField>,
        public val partial: PartialResult,
        public val backStableFields: Set<BackField> = emptySet(),
        public val backPartial: BackPartialResult? = null,
        public val completed: ScanResult = ScanResult(),
    ) : ScanProgress {
        /**
         * Equal when all properties are equal.
         *
         * 所有属性都相等时即相等。
         */
        override fun equals(other: Any?): Boolean =
            other is InProgress && side == other.side && stableFields == other.stableFields &&
                required == other.required && partial == other.partial &&
                backStableFields == other.backStableFields && backPartial == other.backPartial &&
                completed == other.completed

        /**
         * Hash of all properties.
         *
         * 所有属性的哈希值。
         */
        override fun hashCode(): Int {
            var result = side.hashCode()
            result = 31 * result + stableFields.hashCode()
            result = 31 * result + required.hashCode()
            result = 31 * result + partial.hashCode()
            result = 31 * result + backStableFields.hashCode()
            result = 31 * result + (backPartial?.hashCode() ?: 0)
            result = 31 * result + completed.hashCode()
            return result
        }

        /**
         * Masked: personal data is shown only through masked `toString` implementations.
         *
         * 已脱敏：个人数据只通过已脱敏的 `toString` 显示。
         */
        override fun toString(): String =
            "InProgress(side=$side, stableFields=$stableFields, required=$required, " +
                "partial=$partial, backStableFields=$backStableFields, backPartial=$backPartial, " +
                "completed=$completed)"
    }

    /**
     * One side is complete and the scan mode needs the other: the user should turn the card over.
     * The time-out restarts for the next side.
     *
     * 一面已完成，而扫描模式还需要另一面：用户应将卡片翻面。下一面重新开始计时。
     *
     * @property side the side just completed. / 刚完成的那一面。
     * @property next the side to show next. / 接下来要显示的那一面。
     * @property completed the sides complete so far; personal data that must stay in memory. /
     *   目前已完成的面；属于个人数据，只能保存在内存中。
     */
    public class SideComplete(
        public val side: CardSide,
        public val next: CardSide,
        public val completed: ScanResult,
    ) : ScanProgress {
        /**
         * Equal when all properties are equal.
         *
         * 所有属性都相等时即相等。
         */
        override fun equals(other: Any?): Boolean =
            other is SideComplete && side == other.side && next == other.next &&
                completed == other.completed

        /**
         * Hash of all properties.
         *
         * 所有属性的哈希值。
         */
        override fun hashCode(): Int {
            var result = side.hashCode()
            result = 31 * result + next.hashCode()
            result = 31 * result + completed.hashCode()
            return result
        }

        /**
         * Masked: personal data is shown only through masked `toString` implementations.
         *
         * 已脱敏：个人数据只通过已脱敏的 `toString` 显示。
         */
        override fun toString(): String =
            "SideComplete(side=$side, next=$next, completed=$completed)"
    }

    /**
     * Every side the scan mode needs is complete. The scanner has already forgotten its frames, so
     * the next [IdCardScanner.process] call starts a new scan.
     *
     * 扫描模式所需的每一面都已完成。扫描器已清除之前的帧，因此下一次 [IdCardScanner.process] 调用将
     * 开始新的扫描。
     *
     * @property result the sides read; personal data that must stay in memory. / 读到的各面；属于
     *   个人数据，只能保存在内存中。
     */
    public class Complete(public val result: ScanResult) : ScanProgress {
        /**
         * The front, for [ScanMode.FRONT] and [ScanMode.BOTH] scans.
         *
         * 正面，用于 [ScanMode.FRONT] 和 [ScanMode.BOTH] 扫描。
         */
        public val card: IdCardFront? get() = result.front

        /**
         * The back, for [ScanMode.BACK] and [ScanMode.BOTH] scans.
         *
         * 背面，用于 [ScanMode.BACK] 和 [ScanMode.BOTH] 扫描。
         */
        public val back: IdCardBack? get() = result.back

        /**
         * Equal when all properties are equal.
         *
         * 所有属性都相等时即相等。
         */
        override fun equals(other: Any?): Boolean =
            other is Complete && result == other.result

        /**
         * Hash of all properties.
         *
         * 所有属性的哈希值。
         */
        override fun hashCode(): Int = result.hashCode()

        /**
         * Masked: personal data is shown only through masked `toString` implementations.
         *
         * 已脱敏：个人数据只通过已脱敏的 `toString` 显示。
         */
        override fun toString(): String = "Complete(result=$result)"
    }

    /**
     * The side being read did not complete within the time-out (counted from its first accepted
     * frame). The scanner has already forgotten its frames, so the next [IdCardScanner.process]
     * call starts a new scan.
     *
     * 正在读取的那一面未能在超时时间内完成（从该面第一帧被接受时开始计时）。扫描器已清除之前的帧，
     * 因此下一次 [IdCardScanner.process] 调用将开始新的扫描。
     *
     * @property side the side that timed out. / 超时的那一面。
     * @property partial what was read of the front: stable and leading values; personal data that
     *   must stay in memory. / 已读出的正面内容：稳定值和领先的值；属于个人数据，只能保存在内存中。
     * @property missing the required front fields that are not stable. / 尚未稳定的正面必需字段。
     * @property backPartial what was read of the back, or null if the back was not being read. /
     *   已读出的背面内容；未在读取背面时为 null。
     * @property missingBack the back fields that are not stable. / 尚未稳定的背面字段。
     * @property completed the sides completed before the time-out. / 超时前已完成的面。
     * @property lastHint the hint of the last frame if it was rejected, otherwise
     *   [FrameHint.NONE]. / 若最后一帧被拒绝则为其提示，否则为 [FrameHint.NONE]。
     */
    public class TimedOut(
        public val side: CardSide,
        public val partial: PartialResult,
        public val missing: Set<CardField>,
        public val lastHint: FrameHint,
        public val backPartial: BackPartialResult? = null,
        public val missingBack: Set<BackField> = emptySet(),
        public val completed: ScanResult = ScanResult(),
    ) : ScanProgress {
        /**
         * Equal when all properties are equal.
         *
         * 所有属性都相等时即相等。
         */
        override fun equals(other: Any?): Boolean =
            other is TimedOut && side == other.side && partial == other.partial &&
                missing == other.missing && lastHint == other.lastHint &&
                backPartial == other.backPartial && missingBack == other.missingBack &&
                completed == other.completed

        /**
         * Hash of all properties.
         *
         * 所有属性的哈希值。
         */
        override fun hashCode(): Int {
            var result = side.hashCode()
            result = 31 * result + partial.hashCode()
            result = 31 * result + missing.hashCode()
            result = 31 * result + lastHint.hashCode()
            result = 31 * result + (backPartial?.hashCode() ?: 0)
            result = 31 * result + missingBack.hashCode()
            result = 31 * result + completed.hashCode()
            return result
        }

        /**
         * Masked: personal data is shown only through masked `toString` implementations.
         *
         * 已脱敏：个人数据只通过已脱敏的 `toString` 显示。
         */
        override fun toString(): String =
            "TimedOut(side=$side, partial=$partial, missing=$missing, lastHint=$lastHint, " +
                "backPartial=$backPartial, missingBack=$missingBack, completed=$completed)"
    }
}
