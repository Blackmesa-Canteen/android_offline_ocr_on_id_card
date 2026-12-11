package io.github.blackmesacanteen.idcardocr.idcard

import io.github.blackmesacanteen.idcardocr.ocr.Quad
import io.github.blackmesacanteen.idcardocr.ocr.TextLine
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** "Today" in all tests: 2026-12-11. */
val TEST_CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC)

// Test ID numbers use region codes 990101/990102/990103. "99" is not an assigned province code,
// so no test number can belong to a real person. Birth date and sequence code are made up; the
// check digits were computed independently of the code under test.
const val ID_MALE_1990 = "990101199001011230"
const val ID_FEMALE_1990 = "990101199001011249"
const val ID_CHECK_X = "99010119900101102X"

/** An axis-aligned OCR line; coordinates are in 0.1 mm on an 85.6 × 54 mm card. */
fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, confidence: Float = 0.95f) =
    TextLine(
        text,
        confidence,
        Quad.fromRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
    )

fun validId(text: String): IdNumber =
    (IdNumber.parse(text, TEST_CLOCK) as IdNumberResult.Valid).idNumber
