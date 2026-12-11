package io.github.blackmesacanteen.idcardocr.core.idcard

import java.time.Clock
import java.time.LocalDate

/**
 * A field on the back of a resident identity card.
 *
 * 居民身份证背面的字段。
 */
public enum class BackField {
    /**
     * 签发机关, the issuing public security bureau.
     *
     * 签发机关。
     */
    ISSUING_AUTHORITY,

    /**
     * 有效期限, the validity period.
     *
     * 有效期限。
     */
    VALIDITY,
}

/**
 * Something about the back of a card that looks wrong. Warnings never stop a field from being
 * read; they tell the caller what to check.
 *
 * 背面看起来有问题的地方。警告不会阻止字段被读取，只提示调用方需要核对什么。
 */
public enum class BackWarning {
    /**
     * The validity period has ended before today.
     *
     * 有效期限已在今天之前结束。
     */
    EXPIRED,

    /**
     * The end date is not 5, 10 or 20 years after the start date (the periods the Resident Identity
     * Card Law allows), or it is not after the start date.
     *
     * 截止日期不是起始日期之后的 5、10 或 20 年（居民身份证法规定的期限），或不晚于起始日期。
     */
    UNUSUAL_PERIOD,

    /**
     * The start date is before 1984, when resident identity cards were first issued, or after
     * today.
     *
     * 起始日期早于 1984 年（首次签发居民身份证的年份）或晚于今天。
     */
    IMPLAUSIBLE_START,
}

/**
 * The end of a validity period: a date, or 长期 (long-term, no end).
 *
 * 有效期限的截止：一个日期，或"长期"（无截止日期）。
 */
public sealed interface ValidityEnd {
    /**
     * Valid up to and including [date]. [toString] does not show the date.
     *
     * 有效至 [date]（含当日）。[toString] 不显示该日期。
     */
    public class OnDate(
        /**
         * The last day of validity. Read from the card: never log or store it.
         *
         * 有效期的最后一天。从卡片读出：切勿记录日志或存储。
         */
        public val date: LocalDate,
    ) : ValidityEnd {
        /**
         * Equal when [date] is equal.
         *
         * [date] 相等时即相等。
         */
        override fun equals(other: Any?): Boolean = other is OnDate && date == other.date

        /**
         * Hash of [date].
         *
         * [date] 的哈希值。
         */
        override fun hashCode(): Int = date.hashCode()

        /**
         * Masked: never shows the date.
         *
         * 已脱敏：从不显示日期。
         */
        override fun toString(): String = "OnDate(date=masked)"
    }

    /**
     * 长期: valid without an end date.
     *
     * 长期：无截止日期。
     */
    public data object LongTerm : ValidityEnd
}

/**
 * The validity period printed on the back, from [start] to [end]. [toString] does not show the
 * dates. Immutable.
 *
 * 背面印的有效期限，从 [start] 到 [end]。[toString] 不显示日期。不可变。
 */
public class ValidityPeriod(
    /**
     * The first day of validity. Read from the card: never log or store it.
     *
     * 有效期的第一天。从卡片读出：切勿记录日志或存储。
     */
    public val start: LocalDate,
    /**
     * The end: a date or long-term.
     *
     * 截止：一个日期或"长期"。
     */
    public val end: ValidityEnd,
) {
    /**
     * True if the period ended before today according to [clock]; a long-term period never expires.
     *
     * 按 [clock] 判断，若有效期限在今天之前已结束则为 true；"长期"永不过期。
     */
    public fun isExpired(clock: Clock = Clock.systemDefaultZone()): Boolean =
        end is ValidityEnd.OnDate && end.date.isBefore(LocalDate.now(clock))

    /**
     * Equal when [start] and [end] are equal.
     *
     * [start] 和 [end] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is ValidityPeriod && start == other.start && end == other.end

    /**
     * Hash of [start] and [end].
     *
     * [start] 与 [end] 的哈希值。
     */
    override fun hashCode(): Int = 31 * start.hashCode() + end.hashCode()

    /**
     * Masked: shows whether the period is long-term, never the dates.
     *
     * 已脱敏：只显示是否为"长期"，从不显示日期。
     */
    override fun toString(): String = "ValidityPeriod(start=masked, end=$end)"
}

/**
 * The fields read from the back of a resident identity card. A field is null if it was not read.
 *
 * [toString] lists only which fields are present, so the values cannot end up in a log by
 * accident.
 *
 * 从居民身份证背面读取的字段。未读到的字段为 null。
 *
 * [toString] 只列出哪些字段存在，避免字段值被意外写进日志。
 */
public class IdCardBack(
    /**
     * 签发机关, the issuing authority.
     *
     * 签发机关。
     */
    public val issuingAuthority: String? = null,
    /**
     * 有效期限, the validity period.
     *
     * 有效期限。
     */
    public val validity: ValidityPeriod? = null,
    /**
     * What the user should check on the card.
     *
     * 需要用户在卡面上核对的内容。
     */
    public val warnings: Set<BackWarning> = emptySet(),
) {
    /**
     * Equal when every field and [warnings] are equal.
     *
     * 所有字段和 [warnings] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is IdCardBack && issuingAuthority == other.issuingAuthority &&
            validity == other.validity && warnings == other.warnings

    /**
     * Hash of every field and [warnings].
     *
     * 所有字段与 [warnings] 的哈希值。
     */
    override fun hashCode(): Int {
        var result = issuingAuthority?.hashCode() ?: 0
        result = 31 * result + (validity?.hashCode() ?: 0)
        result = 31 * result + warnings.hashCode()
        return result
    }

    /**
     * Masked: names the fields that are present, never their values.
     *
     * 已脱敏：只列出存在的字段名，从不输出字段值。
     */
    override fun toString(): String {
        val present = listOfNotNull(
            "issuingAuthority".takeIf { issuingAuthority != null },
            "validity".takeIf { validity != null },
        )
        return "IdCardBack(present=$present, warnings=$warnings)"
    }
}
