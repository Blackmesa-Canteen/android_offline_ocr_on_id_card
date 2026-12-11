package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.min

/**
 * Turns the OCR lines of one frame of the card's front (photo) side into [IdCardFront].
 *
 * The lines are grouped into rows by their vertical position, and the text of each row is read
 * left to right, so a label may be merged with its value ("姓名张三") or be a box of its own
 * ("姓名", "张三"). Rows are identified by the printed labels 姓名, 性别, 民族, 出生, 住址 and
 * 公民身份号码, with a few positional fallbacks when a label was not recognised.
 *
 * Stateless and free of Android dependencies, so one instance may be shared between threads.
 * It never logs or stores the text it reads.
 *
 * 将卡片正面（照片面）一帧的 OCR 文本行解析为 [IdCardFront]。
 *
 * 文本行按垂直位置分组成行，每行文本从左到右读取，因此标签可能与其值合并（"姓名张三"），也可能
 * 单独成框（"姓名"、"张三"）。各行通过卡面印制的标签 姓名、性别、民族、出生、住址 和 公民身份号码
 * 来识别；标签未被识别时，有少量基于位置的回退规则。
 *
 * 无状态且不依赖 Android，因此一个实例可在线程间共享。它从不记录日志，也不存储读到的文本。
 *
 * @param clock decides what "today" is for the birth-date checks. / 决定出生日期检查中的"今天"
 *   是哪一天。
 * @param minConfidence lines below this [TextLine.confidence] are ignored. / 低于此
 *   [TextLine.confidence] 的文本行会被忽略。
 */
public class IdCardFrontParser(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
) {
    /**
     * Parses the lines of one frame. The boxes must be in the coordinates of an upright card
     * image (text rows horizontal, the photo on the right). Returns an empty [IdCardFront] if
     * nothing usable was found.
     *
     * 解析一帧的文本行。各框必须使用竖直放正的卡片图像坐标（文本行水平，照片在右侧）。如果没有找到
     * 可用内容，则返回空的 [IdCardFront]。
     */
    public fun parse(lines: List<TextLine>): IdCardFront {
        val usable = lines.filter { line ->
            line.confidence >= minConfidence && line.text.any { it.isLetterOrDigit() }
        }
        val rows = groupIntoRows(usable)
        if (rows.isEmpty()) return IdCardFront()

        val warnings = mutableSetOf<ParseWarning>()
        val idMatch = findIdNumber(rows, warnings)
        // Everything except the ID number is printed above the ID number row.
        // 除身份号码外，其余内容都印在身份号码行的上方。
        val body = if (idMatch != null) removePhotoArea(rows, idMatch.rowIndex) else rows

        // Name, gender, ethnicity and birth date are printed above 住址. Searching only there
        // keeps address lines such as "名都花园…" or "民族大道…" from being read as labels.
        // 姓名、性别、民族和出生日期印在 住址 上方。只在这部分查找，可避免把 "名都花园…" 或
        // "民族大道…" 这样的地址行误读为标签。
        val addressIndex = body.indexOfFirst { it.text.startsWith(ADDRESS_LABEL) }
        val header = if (addressIndex >= 0) body.take(addressIndex) else body

        val genderIndex = header.indexOfFirst {
            GENDER_LABEL.containsMatchIn(it.text) || it.text.contains(ETHNICITY_LABEL)
        }
        val name = findName(header, genderIndex)
        val printedGender = genderIndex.takeIf { it >= 0 }?.let { findPrintedGender(header[it]) }
        val ethnicity = findEthnicity(header, genderIndex, warnings)
        val birthIndex = header.indexOfFirst { it.text.startsWith(BIRTH_LABEL) }
            .takeIf { it >= 0 }
            ?: header.indexOfFirst { DATE_WITH_UNITS.containsMatchIn(digitsToAscii(it.text)) }
        val printedBirthDate = birthIndex.takeIf { it >= 0 }
            ?.let { parseDate(header[it]) }
        val address = findAddress(body, addressIndex, birthIndex, hasIdRow = idMatch != null)

        val idNumber = idMatch?.idNumber
        var gender = printedGender
        var birthDate = printedBirthDate
        if (idNumber != null) {
            if (printedGender != null && printedGender != idNumber.gender) {
                warnings += ParseWarning.GENDER_MISMATCH
            }
            if (printedBirthDate != null && printedBirthDate != idNumber.birthDate) {
                warnings += ParseWarning.BIRTH_DATE_MISMATCH
            }
            gender = idNumber.gender
            birthDate = idNumber.birthDate
        }

        return IdCardFront(
            name = name,
            gender = gender,
            ethnicity = ethnicity,
            birthDate = birthDate,
            address = address,
            idNumber = idNumber,
            warnings = warnings,
            invalidIdNumber = idMatch?.invalid,
        )
    }

    /**
     * One visual row of text: lines sorted left to right.
     *
     * 视觉上的一行文本：其中的文本行按从左到右排序。
     */
    private class Row(val lines: List<TextLine>) {
        /**
         * The row's text with all whitespace removed.
         *
         * 去除所有空白后的行文本。
         */
        val text: String = lines.joinToString("") { line -> line.text.filterNot { it.isWhitespace() } }

        /**
         * The row's text with the boxes separated by one space.
         *
         * 各框之间以一个空格分隔的行文本。
         */
        val spacedText: String = lines.joinToString(" ") { it.text.trim() }
        val minX: Float = lines.minOf { it.box.minX }
        val maxX: Float = lines.maxOf { it.box.maxX }
        val minY: Float = lines.minOf { it.box.minY }
        val maxY: Float = lines.maxOf { it.box.maxY }
        val height: Float = lines.maxOf { it.box.height }
    }

    private class IdMatch(val rowIndex: Int, val idNumber: IdNumber?, val invalid: InvalidIdNumber? = null)

    private fun groupIntoRows(lines: List<TextLine>): List<Row> {
        val groups = mutableListOf<MutableList<TextLine>>()
        for (line in lines.sortedBy { it.box.centerY }) {
            val group = groups.lastOrNull()
            if (group != null) {
                val groupCenter = group.map { it.box.centerY }.average().toFloat()
                val tolerance = ROW_TOLERANCE * min(line.box.height, group.minOf { it.box.height })
                if (abs(line.box.centerY - groupCenter) <= tolerance) {
                    group += line
                    continue
                }
            }
            groups += mutableListOf(line)
        }
        return groups.map { group -> Row(group.sortedBy { it.box.minX }) }
    }

    /**
     * The bottom-most row holding a valid ID number. If there is none, the bottom-most row with
     * ID-number-like text (with an [ParseWarning.ID_NUMBER_INVALID] warning) or the 公民身份号码
     * label row, so that the address still has a lower bound.
     *
     * 含有有效身份号码的最下面一行。如果没有，则取含有类似身份号码文本的最下面一行（并给出
     * [ParseWarning.ID_NUMBER_INVALID] 警告），或 公民身份号码 标签所在行，使地址仍有下边界。
     */
    private fun findIdNumber(rows: List<Row>, warnings: MutableSet<ParseWarning>): IdMatch? {
        for (index in rows.indices.reversed()) {
            for (candidate in idCandidates(rows[index].text)) {
                val strict = IdNumber.parse(candidate, clock)
                if (strict is IdNumberResult.Valid) return IdMatch(index, strict.idNumber)
                val repaired = IdNumber.parseWithRepair(candidate, clock)
                if (repaired != null) {
                    warnings += ParseWarning.ID_NUMBER_CORRECTED
                    return IdMatch(index, repaired)
                }
            }
        }
        val invalidIndex = rows.indexOfLast { idCandidates(it.text).isNotEmpty() }
        if (invalidIndex >= 0) {
            warnings += ParseWarning.ID_NUMBER_INVALID
            val candidate = idCandidates(rows[invalidIndex].text)
                .minBy { abs(IdNumber.normalize(it).length - ID_LENGTH) }
            return IdMatch(invalidIndex, null, InvalidIdNumber.of(candidate, clock))
        }
        val labelIndex = rows.indexOfLast { it.text.contains(ID_LABEL) }
        return if (labelIndex >= 0) IdMatch(labelIndex, null) else null
    }

    /**
     * Runs of digit-like characters long enough to be an ID number.
     *
     * 长度足以构成身份号码的连续类数字字符串。
     */
    private fun idCandidates(text: String): List<String> =
        ID_CHARACTERS.findAll(text).map { it.value }.filter { it.length >= LEGACY_ID_LENGTH }.toList()

    /**
     * The rows above the ID number row, without the lines that start inside the photo on the
     * right. The photo's left edge is estimated from the text column's left edge and the right
     * end of the ID number row, which spans almost the whole card.
     *
     * 身份号码行上方的各行，去掉起点落在右侧照片区域内的文本行。照片左边缘根据文本列的左边缘和
     * 身份号码行的右端（该行几乎横跨整张卡片）估算。
     */
    private fun removePhotoArea(rows: List<Row>, idRowIndex: Int): List<Row> {
        val idRow = rows[idRowIndex]
        val left = rows.take(idRowIndex + 1).minOf { it.minX }
        val photoLeft = left + PHOTO_LEFT_FRACTION * (idRow.maxX - left)
        return rows.take(idRowIndex).mapNotNull { row ->
            row.lines.filter { it.box.minX < photoLeft }.takeIf { it.isNotEmpty() }?.let(::Row)
        }
    }

    private fun findName(body: List<Row>, genderIndex: Int): String? {
        val labelled = body.firstOrNull { NAME_LABEL.containsMatchIn(it.text) }
        if (labelled != null) return cleanName(NAME_LABEL.replaceFirst(labelled.text, ""))
        // No label recognised: the row directly above the gender row, if it looks like a name.
        // 未识别到标签：取性别行正上方的一行（如果它看起来像姓名）。
        val above = body.getOrNull(genderIndex - 1) ?: return null
        return if (isLabelRow(above)) null else cleanName(above.text)
    }

    private fun findPrintedGender(row: Row): Gender? {
        val afterLabel = GENDER_LABEL.replaceFirst(row.text, "")
        return Gender.fromPrinted(afterLabel.split(ETHNICITY_SPLIT, limit = 2)[0])
    }

    private fun findEthnicity(
        body: List<Row>,
        genderIndex: Int,
        warnings: MutableSet<ParseWarning>,
    ): String? {
        val value = body.firstOrNull { it.text.contains(ETHNICITY_LABEL) }
            ?.text?.substringAfter(ETHNICITY_LABEL)
            // "民" not recognised: the text after "族" on the gender row.
            // 未识别到 "民"：取性别行上 "族" 之后的文本。
            ?: body.getOrNull(genderIndex)?.text
                ?.takeIf { it.contains('族') }?.substringAfter('族')
            ?: return null
        if (value.isEmpty()) return null
        return Ethnicity.match(value).also { if (it == null) warnings += ParseWarning.ETHNICITY_UNRECOGNIZED }
    }

    private fun parseDate(row: Row): LocalDate? {
        val match = DATE_WITH_UNITS.find(digitsToAscii(row.text))
            ?: DATE_LOOSE.find(digitsToAscii(row.spacedText))
            ?: return null
        val (year, month, day) = match.destructured
        val date = try {
            LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        } catch (e: DateTimeException) {
            return null
        }
        return date.takeUnless { it.isAfter(LocalDate.now(clock)) }
    }

    /**
     * The 住址 row's value (at [labelIndex]) followed by the rows below it, at most
     * [MAX_ADDRESS_ROWS] rows, and stopping at the 公民身份号码 label or at a vertical gap that is
     * too large for wrapped lines. Without the 住址 label, the rows between the birth row and the
     * ID number row are used. [body] never contains the ID number row itself.
     *
     * Only the ID number label ends the address: the other labels are relaxed patterns ("^姓?名",
     * "^性?别", "民族") that real address lines can match, e.g. "名都花园…", "别墅…", "民族大道…".
     *
     * 住址 行（位于 [labelIndex]）的值加上其下方的各行，最多 [MAX_ADDRESS_ROWS] 行；遇到
     * 公民身份号码 标签，或遇到对折行来说过大的垂直间距时停止。没有 住址 标签时，使用出生行与身份号码行
     * 之间的各行。[body] 从不包含身份号码行本身。
     *
     * 只有身份号码标签会终止地址：其他标签是宽松的模式（"^姓?名"、"^性?别"、"民族"），真实的地址行
     * 也可能匹配，例如 "名都花园…"、"别墅…"、"民族大道…"。
     */
    private fun findAddress(
        body: List<Row>,
        labelIndex: Int,
        birthIndex: Int,
        hasIdRow: Boolean,
    ): String? {
        val firstIndex = when {
            labelIndex >= 0 -> labelIndex
            birthIndex >= 0 && hasIdRow -> birthIndex + 1
            else -> return null
        }
        val parts = mutableListOf<String>()
        var previous: Row? = null
        for (index in firstIndex until minOf(body.size, firstIndex + MAX_ADDRESS_ROWS)) {
            val row = body[index]
            if (row.text.contains(ID_LABEL)) break
            if (previous != null && row.minY - previous.maxY > MAX_LINE_GAP * previous.height) break
            parts += if (index == labelIndex) row.text.removePrefix(ADDRESS_LABEL) else row.text
            previous = row
        }
        return parts.joinToString("").ifEmpty { null }
    }

    private fun isLabelRow(row: Row): Boolean {
        val text = row.text
        return NAME_LABEL.containsMatchIn(text) || GENDER_LABEL.containsMatchIn(text) ||
            text.contains(ETHNICITY_LABEL) || text.startsWith(BIRTH_LABEL) ||
            text.startsWith(ADDRESS_LABEL) || text.contains(ID_LABEL)
    }

    /**
     * A name is two or more Han characters, optionally with a middle dot between parts (as in
     * transliterated minority names). Dot look-alikes are normalised to '·'.
     *
     * 姓名由两个或以上汉字组成，各部分之间可有间隔点（如音译的少数民族姓名）。形似的点号统一规范为
     * '·'。
     */
    private fun cleanName(text: String): String? {
        val name = text.map { if (it in NAME_DOT_VARIANTS) '·' else it }.joinToString("")
        val codePoints = name.codePoints().toArray()
        if (codePoints.size < 2 || codePoints.size > MAX_NAME_LENGTH) return null
        val isHan = { cp: Int -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN }
        if (!isHan(codePoints.first()) || !isHan(codePoints.last())) return null
        if (name.contains("··")) return null
        return name.takeIf { codePoints.all { isHan(it) || it == '·'.code } }
    }

    private fun digitsToAscii(text: String): String =
        text.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")

    private companion object {
        const val DEFAULT_MIN_CONFIDENCE = 0.3f

        /**
         * Lines whose centres differ by less than this many line heights are on one row.
         *
         * 中心相差小于这么多倍行高的文本行属于同一行。
         */
        const val ROW_TOLERANCE = 0.5f

        /**
         * The card photo starts at about this fraction of the text column → ID number end.
         *
         * 卡片照片大约从"文本列左边缘 → 身份号码末端"这段距离的这一比例处开始。
         */
        const val PHOTO_LEFT_FRACTION = 0.65f

        /**
         * The address takes up to three lines on the card; one more for OCR splits.
         *
         * 地址在卡面上最多占三行；再多留一行以应对 OCR 拆行。
         */
        const val MAX_ADDRESS_ROWS = 4

        /**
         * Wrapped address lines are less than this many line heights apart.
         *
         * 折行的地址各行之间的间距小于这么多倍行高。
         */
        const val MAX_LINE_GAP = 1.5f

        const val LEGACY_ID_LENGTH = 15
        const val ID_LENGTH = 18
        const val MAX_NAME_LENGTH = 30

        /**
         * "姓名", or "名" when OCR lost the first character.
         *
         * "姓名"，或在 OCR 丢失第一个字时为 "名"。
         */
        val NAME_LABEL = Regex("^姓?名")

        /**
         * "性别", or "别" when OCR lost the first character.
         *
         * "性别"，或在 OCR 丢失第一个字时为 "别"。
         */
        val GENDER_LABEL = Regex("^性?别")
        const val ETHNICITY_LABEL = "民族"
        val ETHNICITY_SPLIT = Regex("民?族")
        const val BIRTH_LABEL = "出生"
        const val ADDRESS_LABEL = "住址"
        const val ID_LABEL = "身份号码"

        /**
         * Digits (ASCII or full-width), X, and the characters IdNumber may repair.
         *
         * 数字（ASCII 或全角）、X，以及 IdNumber 可能修复的字符。
         */
        val ID_CHARACTERS = Regex("[0-9０-９XxＸｘOoDIl|ZSB]+")

        // [0-9] rather than \d: on Android (ICU) \d also matches non-ASCII digits.
        // 用 [0-9] 而不是 \d：在 Android（ICU）上 \d 还会匹配非 ASCII 数字。
        val DATE_WITH_UNITS = Regex("([0-9]{4})年([0-9]{1,2})月([0-9]{1,2})")

        /**
         * For boxes read without 年/月, e.g. "1990" "1" "1" (separated by spaces).
         *
         * 用于未识别出 年/月 的框，例如 "1990" "1" "1"（以空格分隔）。
         */
        val DATE_LOOSE = Regex("([0-9]{4})[^0-9]{1,2}([0-9]{1,2})[^0-9]{1,2}([0-9]{1,2})")

        val NAME_DOT_VARIANTS = setOf('.', '•', '・', '･', '∙', '⋅', '‧')
    }
}
