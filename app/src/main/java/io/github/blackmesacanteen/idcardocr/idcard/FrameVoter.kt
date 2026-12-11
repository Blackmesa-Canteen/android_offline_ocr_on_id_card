package io.github.blackmesacanteen.idcardocr.idcard

enum class CardField { NAME, GENDER, ETHNICITY, BIRTH_DATE, ADDRESS, ID_NUMBER }

/**
 * The fields agreed on over the recent frames.
 *
 * @property card the stable value of each field (null where no value is stable yet), and the
 *   warnings that are themselves stable.
 * @property stableFields the fields that have a stable value.
 * @property isComplete true once [REQUIRED_FIELDS] are all stable and the ID number is an
 *   18-character, checksum-validated one.
 */
data class VoteResult(
    val card: IdCardFront,
    val stableFields: Set<CardField>,
    val isComplete: Boolean,
) {
    companion object {
        val REQUIRED_FIELDS: Set<CardField> =
            setOf(CardField.NAME, CardField.ETHNICITY, CardField.ADDRESS, CardField.ID_NUMBER)
    }
}

/**
 * Accumulates the parse results of consecutive frames. A field is stable when the same non-null
 * value was seen in at least [required] of the last [window] frames. Gender and birth date that
 * are not stable themselves are taken from a stable ID number.
 *
 * Not thread-safe: use it from one thread (the analysis thread).
 */
class FrameVoter(
    private val required: Int = DEFAULT_REQUIRED,
    private val window: Int = DEFAULT_WINDOW,
) {
    init {
        require(window >= 1 && required in 1..window) { "need 1 <= required <= window" }
    }

    private val frames = ArrayDeque<IdCardFront>(window)

    fun add(frame: IdCardFront): VoteResult {
        frames.addLast(frame)
        if (frames.size > window) frames.removeFirst()

        val stableFields = mutableSetOf<CardField>()
        fun <T : Any> field(field: CardField, selector: (IdCardFront) -> T?): T? =
            stableValue(selector)?.also { stableFields += field }

        val idNumber = field(CardField.ID_NUMBER) { it.idNumber }
        val card = IdCardFront(
            name = field(CardField.NAME) { it.name },
            gender = field(CardField.GENDER) { it.gender } ?: idNumber?.gender,
            ethnicity = field(CardField.ETHNICITY) { it.ethnicity },
            birthDate = field(CardField.BIRTH_DATE) { it.birthDate } ?: idNumber?.birthDate,
            address = field(CardField.ADDRESS) { it.address },
            idNumber = idNumber,
            warnings = ParseWarning.entries.filterTo(mutableSetOf()) { warning ->
                frames.count { warning in it.warnings } >= required
            },
        )
        val isComplete = stableFields.containsAll(VoteResult.REQUIRED_FIELDS) &&
            idNumber?.isLegacy == false
        return VoteResult(card, stableFields, isComplete)
    }

    /** Forgets all frames. */
    fun reset() {
        frames.clear()
    }

    /** The value seen in at least [required] frames; on a tie, the most recently seen one. */
    private fun <T : Any> stableValue(selector: (IdCardFront) -> T?): T? {
        val values = frames.mapNotNull(selector)
        val counts = values.groupingBy { it }.eachCount()
        return values.asReversed()
            .filter { counts.getValue(it) >= required }
            .maxByOrNull { counts.getValue(it) }
    }

    companion object {
        const val DEFAULT_REQUIRED = 3
        const val DEFAULT_WINDOW = 5
    }
}
