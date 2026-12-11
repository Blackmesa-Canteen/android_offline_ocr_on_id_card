package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate

/**
 * Turns the OCR lines of one frame of the card's back (national emblem) side into [IdCardBack].
 *
 * Two fields are read: 签发机关 (issuing authority) and 有效期限 (validity period). Each is
 * taken from the row that carries its label, whether the label and the value are one OCR box or
 * two; if a label was not read, an unlabelled row that looks like the value is used instead (an
 * authority ending in 公安局 or 分局, or a date range).
 *
 * The validity period is checked against the Resident Identity Card Law (art. 5): a period lasts
 * 5, 10 or 20 years, or is long-term (长期). Anything else, a start before 1984 or after today, and
 * an expired card are reported as [BackWarning]s, never by dropping the field.
 *
 * Stateless and thread-safe.
 *
 * 将卡片背面（国徽面）一帧的 OCR 文本行解析为 [IdCardBack]。
 *
 * 读取两个字段：签发机关和有效期限。每个字段取自带有其标签的那一行，不论标签与内容是一个 OCR 框
 * 还是两个；如果没有读到标签，则改用看起来像该字段值的无标签行（以"公安局"或"分局"结尾的机关名，
 * 或一个日期区间）。
 *
 * 有效期限按《居民身份证法》第五条检查：期限为 5、10、20 年或长期。其他期限、起始日期早于 1984 年
 * 或晚于今天、以及已过期，都以 [BackWarning] 报告，而不会丢弃该字段。
 *
 * 无状态，线程安全。
 *
 * @param clock decides what "today" is for the expiry and start-date checks. / 决定过期检查和
 *   起始日期检查中的"今天"。
 * @param minConfidence lines with a lower OCR confidence are ignored. / OCR 置信度低于此值的文本行
 *   会被忽略。
 */
public class IdCardBackParser(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
) {
    /**
     * Parses the lines of one frame. Lines may come in any order.
     *
     * 解析一帧的文本行。文本行可以是任意顺序。
     */
    public fun parse(lines: List<TextLine>): IdCardBack {
        val rows = groupIntoRows(lines.filter { it.confidence >= minConfidence }, ROW_TOLERANCE)
            .map { normalize(it.text) }
        val authority = findAuthority(rows)
        val validity = findValidity(rows)
        val warnings = validity?.let(::check).orEmpty()
        return IdCardBack(issuingAuthority = authority, validity = validity, warnings = warnings)
    }

    private fun findAuthority(rows: List<String>): String? {
        val labelled = rows.firstOrNull { AUTHORITY_LABEL in it }
            ?.substringAfter(AUTHORITY_LABEL)
            ?.trimStart(*PUNCTUATION)
            ?.takeIf { it.isNotEmpty() }
        if (labelled != null) return labelled
        // No label read: an unlabelled row naming a public security bureau.
        // 没有读到标签：取一行不带标签、写着公安机关名称的文本。
        return rows.firstOrNull { row ->
            AUTHORITY_SUFFIXES.any { row.endsWith(it) } && FRONT_TITLES.none { it in row }
        }
    }

    private fun findValidity(rows: List<String>): ValidityPeriod? {
        val labelled = rows.firstOrNull { VALIDITY_LABEL in it }?.substringAfter(VALIDITY_LABEL)
        return (listOfNotNull(labelled) + rows).firstNotNullOfOrNull(::parseRange)
    }

    private fun parseRange(text: String): ValidityPeriod? {
        val match = RANGE.find(text) ?: return null
        val (sy, sm, sd, ey, em, ed) = match.destructured
        val start = date(sy, sm, sd) ?: return null
        val end = if (ey.isEmpty()) {
            ValidityEnd.LongTerm
        } else {
            ValidityEnd.OnDate(date(ey, em, ed) ?: return null)
        }
        return ValidityPeriod(start, end)
    }

    private fun check(period: ValidityPeriod): Set<BackWarning> {
        val warnings = mutableSetOf<BackWarning>()
        val today = LocalDate.now(clock)
        if (period.start.year < FIRST_ISSUE_YEAR || period.start.isAfter(today)) {
            warnings += BackWarning.IMPLAUSIBLE_START
        }
        val end = period.end
        if (end is ValidityEnd.OnDate) {
            val allowed = ALLOWED_YEARS.any { period.start.plusYears(it.toLong()) == end.date }
            if (!allowed) warnings += BackWarning.UNUSUAL_PERIOD
            if (period.isExpired(clock)) warnings += BackWarning.EXPIRED
        }
        return warnings
    }

    private fun date(year: String, month: String, day: String): LocalDate? = try {
        LocalDate.of(year.toInt(), month.toInt(), day.toInt())
    } catch (e: DateTimeException) {
        null
    }

    private fun normalize(text: String): String = buildString(text.length) {
        for (c in text) {
            when {
                c.isWhitespace() -> Unit
                c in '０'..'９' -> append('0' + (c - '０'))
                else -> append(c)
            }
        }
    }

    private companion object {
        const val DEFAULT_MIN_CONFIDENCE = 0.3f

        /**
         * Same row tolerance as the front parser.
         *
         * 与正面解析器相同的行容差。
         */
        const val ROW_TOLERANCE = 0.5f

        const val AUTHORITY_LABEL = "签发机关"
        const val VALIDITY_LABEL = "有效期限"
        val AUTHORITY_SUFFIXES = listOf("公安局", "分局")

        /**
         * Titles printed on the back that must not be taken for an authority.
         *
         * 背面印的标题，不能被当作签发机关。
         */
        val FRONT_TITLES = listOf("中华人民共和国", "居民身份证")
        val PUNCTUATION = charArrayOf(':', '：', '.', '·', ',', '，')

        /**
         * Resident identity cards were first issued in 1984.
         *
         * 居民身份证于 1984 年首次签发。
         */
        const val FIRST_ISSUE_YEAR = 1984

        /**
         * Validity periods in years allowed by the Resident Identity Card Law, art. 5.
         *
         * 《居民身份证法》第五条规定的有效期年限。
         */
        val ALLOWED_YEARS = listOf(5, 10, 20)

        /**
         * YYYY.MM.DD-YYYY.MM.DD or YYYY.MM.DD-长期, tolerating missing or misread separators.
         *
         * YYYY.MM.DD-YYYY.MM.DD 或 YYYY.MM.DD-长期，容忍分隔符缺失或被误识别。
         */
        val RANGE = Regex(
            "([0-9]{4})[.．·,，]?([0-9]{2})[.．·,，]?([0-9]{2})" +
                "[-－—–~～至]*" +
                "(?:([0-9]{4})[.．·,，]?([0-9]{2})[.．·,，]?([0-9]{2})|长期)",
        )
    }
}
