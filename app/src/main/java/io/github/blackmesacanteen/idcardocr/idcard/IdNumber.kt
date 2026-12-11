package io.github.blackmesacanteen.idcardocr.idcard

import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate

/** Why a string is not a valid citizen identity number. */
enum class IdNumberError {
    /** Wrong length or characters. */
    FORMAT,

    /** 18-digit number whose last character does not match the GB 11643-1999 check digit. */
    CHECKSUM,

    /** The birth date part is not a real calendar date. */
    INVALID_DATE,

    /** The birth date part is after today. */
    FUTURE_DATE,
}

sealed interface IdNumberResult {
    data class Valid(val idNumber: IdNumber) : IdNumberResult
    data class Invalid(val error: IdNumberError) : IdNumberResult
}

/**
 * A validated citizen identity number (GB 11643-1999): 18 characters with an ISO 7064 MOD 11-2
 * check digit, or the legacy 15-digit form, which has no check digit and a two-digit year (19xx).
 *
 * Instances exist only for valid numbers. [toString] is masked so that the full number cannot end
 * up in a log by accident; use [value] where the full number is really needed.
 */
class IdNumber private constructor(
    /** The normalised number: ASCII digits, an upper-case X as the 18th character if present. */
    val value: String,
    val birthDate: LocalDate,
    val gender: Gender,
) {
    /** True for the 15-digit form, which has no check digit. */
    val isLegacy: Boolean get() = value.length == LEGACY_LENGTH

    /** The first six and last four characters, the rest replaced by '*'. */
    fun masked(): String =
        value.take(6) + "*".repeat(value.length - 10) + value.takeLast(4)

    override fun equals(other: Any?): Boolean = other is IdNumber && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = "IdNumber(${masked()})"

    companion object {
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
         */
        private val CONFUSIONS = mapOf(
            'O' to '0', 'o' to '0', 'D' to '0',
            'I' to '1', 'l' to '1', '|' to '1',
            'Z' to '2',
            'S' to '5',
            'B' to '8',
        )

        /** The check digit for the first 17 digits of an 18-character number. */
        fun checkDigit(first17: String): Char {
            require(first17.length == LENGTH - 1 && first17.all { it in '0'..'9' }) {
                "expected 17 ASCII digits"
            }
            val sum = first17.indices.sumOf { (first17[it] - '0') * WEIGHTS[it] }
            return CHECK_CHARACTERS[sum % 11]
        }

        /**
         * Validates [text] as written, after removing whitespace, mapping full-width digits and
         * 'Ｘ' to ASCII, and upper-casing a final 'x'. [clock] decides what "today" is.
         */
        fun parse(text: String, clock: Clock = Clock.systemDefaultZone()): IdNumberResult {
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
         */
        fun parseWithRepair(text: String, clock: Clock = Clock.systemDefaultZone()): IdNumber? {
            (parse(text, clock) as? IdNumberResult.Valid)?.let { return it.idNumber }
            val number = normalize(text)
            if (number.length != LENGTH) return null
            val repaired = String(CharArray(LENGTH) { CONFUSIONS[number[it]] ?: number[it] })
            if (repaired == number) return null
            return (parse(repaired, clock) as? IdNumberResult.Valid)?.idNumber
        }

        /** Whitespace removed, full-width digits and X mapped to ASCII, a final 'x' upper-cased. */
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
