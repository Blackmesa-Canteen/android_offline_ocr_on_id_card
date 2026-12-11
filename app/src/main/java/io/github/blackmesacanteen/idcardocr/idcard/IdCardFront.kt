package io.github.blackmesacanteen.idcardocr.idcard

import java.time.LocalDate

/** Something the parser noticed that the user should check on the card. */
enum class ParseWarning {
    /** The printed gender differs from the one encoded in the ID number. */
    GENDER_MISMATCH,

    /** The printed birth date differs from the one encoded in the ID number. */
    BIRTH_DATE_MISMATCH,

    /** Text that looks like an ID number was found, but it is not a valid one. */
    ID_NUMBER_INVALID,

    /** The ID number was only valid after replacing characters that OCR commonly confuses. */
    ID_NUMBER_CORRECTED,

    /** Text was found after the 民族 label, but it is not one of the 56 names. */
    ETHNICITY_UNRECOGNIZED,
}

/**
 * The fields of the front (photo) side of a resident identity card. Null means "not found".
 *
 * When [idNumber] is present, [gender] and [birthDate] are the values encoded in it (it is
 * checksum-validated, unlike a single OCR'd character); the printed values are only cross-checked
 * and reported through [warnings]. Without an ID number they are the printed values.
 *
 * [toString] does not print the personal data, so that the object cannot end up in a log by
 * accident.
 */
data class IdCardFront(
    val name: String? = null,
    val gender: Gender? = null,
    val ethnicity: String? = null,
    val birthDate: LocalDate? = null,
    val address: String? = null,
    val idNumber: IdNumber? = null,
    val warnings: Set<ParseWarning> = emptySet(),
) {
    override fun toString(): String {
        val present = listOfNotNull(
            "name".takeIf { name != null },
            "gender".takeIf { gender != null },
            "ethnicity".takeIf { ethnicity != null },
            "birthDate".takeIf { birthDate != null },
            "address".takeIf { address != null },
            "idNumber".takeIf { idNumber != null },
        )
        return "IdCardFront(present=$present, warnings=$warnings)"
    }
}
