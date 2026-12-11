package io.github.blackmesacanteen.idcardocr.idcard

import io.github.blackmesacanteen.idcardocr.ocr.TextLine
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
 * Stateless and free of Android dependencies; [clock] decides what "today" is for date checks.
 */
class IdCardFrontParser(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
) {
    fun parse(lines: List<TextLine>): IdCardFront {
        val usable = lines.filter { line ->
            line.confidence >= minConfidence && line.text.any { it.isLetterOrDigit() }
        }
        val rows = groupIntoRows(usable)
        if (rows.isEmpty()) return IdCardFront()

        val warnings = mutableSetOf<ParseWarning>()
        val idMatch = findIdNumber(rows, warnings)
        // Everything except the ID number is printed above the ID number row.
        val body = if (idMatch != null) removePhotoArea(rows, idMatch.rowIndex) else rows

        // Name, gender, ethnicity and birth date are printed above 住址. Searching only there
        // keeps address lines such as "名都花园…" or "民族大道…" from being read as labels.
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
        )
    }

    /** One visual row of text: lines sorted left to right. */
    private class Row(val lines: List<TextLine>) {
        /** The row's text with all whitespace removed. */
        val text: String = lines.joinToString("") { line -> line.text.filterNot { it.isWhitespace() } }

        /** The row's text with the boxes separated by one space. */
        val spacedText: String = lines.joinToString(" ") { it.text.trim() }
        val minX: Float = lines.minOf { it.box.minX }
        val maxX: Float = lines.maxOf { it.box.maxX }
        val minY: Float = lines.minOf { it.box.minY }
        val maxY: Float = lines.maxOf { it.box.maxY }
        val height: Float = lines.maxOf { it.box.height }
    }

    private class IdMatch(val rowIndex: Int, val idNumber: IdNumber?)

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
            return IdMatch(invalidIndex, null)
        }
        val labelIndex = rows.indexOfLast { it.text.contains(ID_LABEL) }
        return if (labelIndex >= 0) IdMatch(labelIndex, null) else null
    }

    /** Runs of digit-like characters long enough to be an ID number. */
    private fun idCandidates(text: String): List<String> =
        ID_CHARACTERS.findAll(text).map { it.value }.filter { it.length >= LEGACY_ID_LENGTH }.toList()

    /**
     * The rows above the ID number row, without the lines that start inside the photo on the
     * right. The photo's left edge is estimated from the text column's left edge and the right
     * end of the ID number row, which spans almost the whole card.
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

        /** Lines whose centres differ by less than this many line heights are on one row. */
        const val ROW_TOLERANCE = 0.5f

        /** The card photo starts at about this fraction of the text column → ID number end. */
        const val PHOTO_LEFT_FRACTION = 0.65f

        /** The address takes up to three lines on the card; one more for OCR splits. */
        const val MAX_ADDRESS_ROWS = 4

        /** Wrapped address lines are less than this many line heights apart. */
        const val MAX_LINE_GAP = 1.5f

        const val LEGACY_ID_LENGTH = 15
        const val MAX_NAME_LENGTH = 30

        /** "姓名", or "名" when OCR lost the first character. */
        val NAME_LABEL = Regex("^姓?名")

        /** "性别", or "别" when OCR lost the first character. */
        val GENDER_LABEL = Regex("^性?别")
        const val ETHNICITY_LABEL = "民族"
        val ETHNICITY_SPLIT = Regex("民?族")
        const val BIRTH_LABEL = "出生"
        const val ADDRESS_LABEL = "住址"
        const val ID_LABEL = "身份号码"

        /** Digits (ASCII or full-width), X, and the characters IdNumber may repair. */
        val ID_CHARACTERS = Regex("[0-9０-９XxＸｘOoDIl|ZSB]+")

        // [0-9] rather than \d: on Android (ICU) \d also matches non-ASCII digits.
        val DATE_WITH_UNITS = Regex("([0-9]{4})年([0-9]{1,2})月([0-9]{1,2})")

        /** For boxes read without 年/月, e.g. "1990" "1" "1" (separated by spaces). */
        val DATE_LOOSE = Regex("([0-9]{4})[^0-9]{1,2}([0-9]{1,2})[^0-9]{1,2}([0-9]{1,2})")

        val NAME_DOT_VARIANTS = setOf('.', '•', '・', '･', '∙', '⋅', '‧')
    }
}
