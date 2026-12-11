package io.github.blackmesacanteen.idcardocr.core.idcard

import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate

/**
 * Why a string is not a valid citizen identity number.
 *
 * 字符串不是有效公民身份号码的原因。
 */
public enum class IdNumberError {
    /**
     * Wrong length or characters.
     *
     * 长度或字符不正确。
     */
    FORMAT,

    /**
     * 18-digit number whose last character does not match the GB 11643-1999 check digit.
     *
     * 18 位号码的最后一个字符与 GB 11643-1999 校验码不符。
     */
    CHECKSUM,

    /**
     * The birth date part is not a real calendar date.
     *
     * 出生日期部分不是真实存在的日历日期。
     */
    INVALID_DATE,

    /**
     * The birth date part is after today.
     *
     * 出生日期部分晚于今天。
     */
    FUTURE_DATE,
}

/**
 * The outcome of [IdNumber.parse].
 *
 * [IdNumber.parse] 的结果。
 */
public sealed interface IdNumberResult {
    /**
     * The text is a valid number.
     *
     * 文本是有效号码。
     */
    public class Valid(
        /**
         * The validated number; its [toString] is masked.
         *
         * 已校验的号码；其 [toString] 已脱敏。
         */
        public val idNumber: IdNumber,
    ) : IdNumberResult {
        /**
         * Equal when [idNumber] is equal.
         *
         * [idNumber] 相等时即相等。
         */
        override fun equals(other: Any?): Boolean = other is Valid && idNumber == other.idNumber

        /**
         * Hash of [idNumber].
         *
         * [idNumber] 的哈希值。
         */
        override fun hashCode(): Int = idNumber.hashCode()

        /**
         * Masked through [IdNumber.toString].
         *
         * 经由 [IdNumber.toString] 脱敏。
         */
        override fun toString(): String = "Valid(idNumber=$idNumber)"
    }

    /**
     * The text is not a valid number.
     *
     * 文本不是有效号码。
     */
    public class Invalid(
        /**
         * Why it is not valid.
         *
         * 无效的原因。
         */
        public val error: IdNumberError,
    ) : IdNumberResult {
        /**
         * Equal when [error] is equal.
         *
         * [error] 相等时即相等。
         */
        override fun equals(other: Any?): Boolean = other is Invalid && error == other.error

        /**
         * Hash of [error].
         *
         * [error] 的哈希值。
         */
        override fun hashCode(): Int = error.hashCode()

        /**
         * For example `Invalid(error=CHECKSUM)`.
         *
         * 例如 `Invalid(error=CHECKSUM)`。
         */
        override fun toString(): String = "Invalid(error=$error)"
    }
}

/**
 * A validated citizen identity number (GB 11643-1999): 18 characters with an ISO 7064 MOD 11-2
 * check digit, or the legacy 15-digit form, which has no check digit and a two-digit year (19xx).
 *
 * Instances exist only for valid numbers. [toString] is masked so that the full number cannot end
 * up in a log by accident; use [value] where the full number is really needed. Immutable and
 * safe to share between threads.
 *
 * 已校验的公民身份号码（GB 11643-1999）：带 ISO 7064 MOD 11-2 校验码的 18 位号码，或旧版 15 位号码
 * （无校验码，年份为两位数，即 19xx）。
 *
 * 只有有效号码才能创建实例。[toString] 已脱敏，以免完整号码意外进入日志；确实需要完整号码时请使用
 * [value]。不可变，可安全地在线程间共享。
 */
public class IdNumber private constructor(
    /**
     * The normalised number: ASCII digits, an upper-case X as the 18th character if present.
     *
     * 规范化后的号码：ASCII 数字；若第 18 位为 X，则为大写 X。
     */
    public val value: String,
    /**
     * The birth date encoded in the number.
     *
     * 号码中编码的出生日期。
     */
    public val birthDate: LocalDate,
    /**
     * The gender encoded in the sequence code (odd: male, even: female).
     *
     * 顺序码中编码的性别（奇数为男，偶数为女）。
     */
    public val gender: Gender,
) {
    /**
     * True for the 15-digit form, which has no check digit.
     *
     * 为 15 位旧版号码（无校验码）时为 true。
     */
    public val isLegacy: Boolean get() = value.length == LEGACY_LENGTH

    /**
     * The first six and last four characters, the rest replaced by '*'.
     *
     * 保留前六位和后四位，其余替换为 '*'。
     */
    public fun masked(): String =
        value.take(6) + "*".repeat(value.length - 10) + value.takeLast(4)

    /**
     * Equal when [value] is equal.
     *
     * [value] 相等时即相等。
     */
    override fun equals(other: Any?): Boolean = other is IdNumber && other.value == value

    /**
     * Hash of [value].
     *
     * [value] 的哈希值。
     */
    override fun hashCode(): Int = value.hashCode()

    /**
     * Masked, as [masked].
     *
     * 已脱敏，与 [masked] 相同。
     */
    override fun toString(): String = "IdNumber(${masked()})"

    /**
     * Parsing and validation.
     *
     * 解析与校验。
     */
    public companion object {
        private const val LENGTH = 18
        private const val LEGACY_LENGTH = 15
        private const val MIN_BIRTH_YEAR = 1800
        private val WEIGHTS = intArrayOf(7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2)
        private const val CHECK_CHARACTERS = "10X98765432"

        private val PATTERN_18 = Regex("[1-9][0-9]{16}[0-9X]")
        private val PATTERN_15 = Regex("[1-9][0-9]{14}")

        /**
         * Characters that OCR commonly returns instead of a digit. Only these are repaired, and only
         * when the repaired 18-character number then passes the checksum.
         *
         * OCR 常误识别为非数字的字符。只修复这些字符，并且只有在修复后的 18 位号码通过校验码检查时才
         * 采用。
         */
        private val CONFUSIONS = mapOf(
            'O' to '0', 'o' to '0', 'D' to '0',
            'I' to '1', 'l' to '1', '|' to '1',
            'Z' to '2',
            'S' to '5',
            'B' to '8',
        )

        /**
         * The check digit for the first 17 digits of an 18-character number.
         *
         * 根据 18 位号码的前 17 位计算校验码。
         */
        internal fun checkDigit(first17: String): Char {
            require(first17.length == LENGTH - 1 && first17.all { it in '0'..'9' }) {
                "expected 17 ASCII digits"
            }
            val sum = first17.indices.sumOf { (first17[it] - '0') * WEIGHTS[it] }
            return CHECK_CHARACTERS[sum % 11]
        }

        /**
         * Validates [text] as written, after removing whitespace, mapping full-width digits and
         * 'Ｘ' to ASCII, and upper-casing a final 'x'. [clock] decides what "today" is.
         *
         * 按原样校验 [text]：先去除空白，将全角数字和 'Ｘ' 转为 ASCII，并将末尾的 'x' 转为大写。
         * [clock] 决定"今天"是哪一天。
         */
        public fun parse(text: String, clock: Clock = Clock.systemDefaultZone()): IdNumberResult {
            val number = normalize(text)
            val isLegacy = when {
                PATTERN_18.matches(number) -> false
                PATTERN_15.matches(number) -> true
                else -> return IdNumberResult.Invalid(IdNumberError.FORMAT)
            }
            if (!isLegacy && checkDigit(number.substring(0, LENGTH - 1)) != number.last()) {
                return IdNumberResult.Invalid(IdNumberError.CHECKSUM)
            }
            val birthDate = birthDateOf(number, isLegacy)
                ?: return IdNumberResult.Invalid(IdNumberError.INVALID_DATE)
            if (birthDate.isAfter(LocalDate.now(clock))) {
                return IdNumberResult.Invalid(IdNumberError.FUTURE_DATE)
            }
            // The sequence code's last digit: odd for men, even for women.
            // 顺序码的最后一位：奇数为男，偶数为女。
            val sequenceDigit = number[if (isLegacy) LEGACY_LENGTH - 1 else LENGTH - 2] - '0'
            val gender = if (sequenceDigit % 2 == 1) Gender.MALE else Gender.FEMALE
            return IdNumberResult.Valid(IdNumber(number, birthDate, gender))
        }

        /**
         * Like [parse], but if [text] is not valid as written, replaces the usual OCR confusions
         * (O/o/D→0, I/l/|→1, Z→2, S→5, B→8) and accepts the result only if it is an 18-character
         * number that passes the checksum and the date checks. Nothing beyond these maps is guessed,
         * and 15-digit numbers are never repaired because they have no check digit to confirm it.
         * Returns null if neither the text nor its repair is valid.
         *
         * 与 [parse] 类似，但如果 [text] 按原样无效，则替换常见的 OCR 混淆字符
         * （O/o/D→0、I/l/|→1、Z→2、S→5、B→8），且只有当结果是通过校验码和日期检查的 18 位号码时才
         * 接受。除上述映射外不做任何猜测；15 位号码没有校验码可供确认，因此从不修复。如果原文本和修复
         * 结果都无效，则返回 null。
         */
        public fun parseWithRepair(text: String, clock: Clock = Clock.systemDefaultZone()): IdNumber? {
            (parse(text, clock) as? IdNumberResult.Valid)?.let { return it.idNumber }
            val number = normalize(text)
            if (number.length != LENGTH) return null
            val repaired = String(CharArray(LENGTH) { CONFUSIONS[number[it]] ?: number[it] })
            if (repaired == number) return null
            return (parse(repaired, clock) as? IdNumberResult.Valid)?.idNumber
        }

        /**
         * Whitespace removed, full-width digits and X mapped to ASCII, a final 'x' upper-cased.
         *
         * 去除空白，将全角数字和 X 转为 ASCII，并将末尾的 'x' 转为大写。
         */
        internal fun normalize(text: String): String {
            val mapped = buildString(text.length) {
                for (c in text) {
                    when {
                        c.isWhitespace() -> Unit
                        c in '０'..'９' -> append('0' + (c - '０'))
                        c == 'Ｘ' -> append('X')
                        c == 'ｘ' -> append('x')
                        else -> append(c)
                    }
                }
            }
            return if (mapped.endsWith('x')) mapped.dropLast(1) + 'X' else mapped
        }

        private fun birthDateOf(number: String, isLegacy: Boolean): LocalDate? {
            val year: Int
            val rest: String
            if (isLegacy) {
                year = 1900 + number.substring(6, 8).toInt()
                rest = number.substring(8, 12)
            } else {
                year = number.substring(6, 10).toInt()
                rest = number.substring(10, 14)
            }
            if (year < MIN_BIRTH_YEAR) return null
            return try {
                LocalDate.of(year, rest.substring(0, 2).toInt(), rest.substring(2, 4).toInt())
            } catch (e: DateTimeException) {
                null
            }
        }
    }
}

/**
 * Text that looks like a citizen identity number (a run of at least 15 digit-like characters)
 * but is not a valid one, kept so that a UI can say what is wrong with it, for example
 * "checksum mismatch". Personal data like [IdNumber]: [toString] is masked; use [text] only where
 * it is really needed (on screen, never in a log). Immutable and safe to share between threads.
 *
 * 看起来像公民身份号码（至少 15 个类数字字符的连续串）但无效的文本。保留它是为了让界面能说明问题
 * 所在，例如"校验位不符"。与 [IdNumber] 一样属于个人数据：[toString] 已脱敏；只在确实需要的地方
 * （屏幕上，绝不在日志中）使用 [text]。不可变，可安全地在线程间共享。
 */
public class InvalidIdNumber(
    /**
     * The text as read, normalised like [IdNumber.value] (whitespace removed, full-width digits
     * and X mapped to ASCII, a final 'x' upper-cased); no character is repaired.
     *
     * 读到的文本，按 [IdNumber.value] 的方式规范化（去除空白，全角数字和 X 转为 ASCII，末尾的 'x'
     * 转为大写）；不修复任何字符。
     */
    public val text: String,
    /**
     * Why [text] is not a valid number (the first check it fails).
     *
     * [text] 不是有效号码的原因（第一个未通过的检查）。
     */
    public val error: IdNumberError,
) {
    /**
     * The first six and last four characters, the rest replaced by '*'; all '*' if [text] is
     * shorter than 11 characters.
     *
     * 保留前六位和后四位，其余替换为 '*'；若 [text] 短于 11 个字符则全部替换为 '*'。
     */
    public fun masked(): String =
        if (text.length <= 10) "*".repeat(text.length) else text.take(6) + "*".repeat(text.length - 10) + text.takeLast(4)

    /**
     * Equal when [text] and [error] are equal.
     *
     * [text] 和 [error] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is InvalidIdNumber && other.text == text && other.error == error

    /**
     * Hash of [text] and [error].
     *
     * [text] 与 [error] 的哈希值。
     */
    override fun hashCode(): Int = 31 * text.hashCode() + error.hashCode()

    /**
     * Masked, as [masked], with the error.
     *
     * 已脱敏，与 [masked] 相同，并附错误原因。
     */
    override fun toString(): String = "InvalidIdNumber(${masked()}, $error)"

    /**
     * Construction from OCR text.
     *
     * 由 OCR 文本构造。
     */
    public companion object {
        /**
         * The [InvalidIdNumber] for [text], or null if [text] is a valid number as written
         * ([IdNumber.parse]).
         *
         * [text] 对应的 [InvalidIdNumber]；若 [text] 按原样就是有效号码（[IdNumber.parse]），则返回
         * null。
         */
        public fun of(text: String, clock: Clock = Clock.systemDefaultZone()): InvalidIdNumber? =
            when (val result = IdNumber.parse(text, clock)) {
                is IdNumberResult.Valid -> null
                is IdNumberResult.Invalid -> InvalidIdNumber(IdNumber.normalize(text), result.error)
            }
    }
}
