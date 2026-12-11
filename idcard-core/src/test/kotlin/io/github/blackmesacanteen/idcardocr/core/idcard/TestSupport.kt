package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.geometry.Quad
import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * "Today" in all tests: 2026-12-11.
 *
 * 所有测试中的"今天"：2026-12-11。
 */
val TEST_CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC)

// Test ID numbers use region codes 990101/990102/990103. "99" is not an assigned province code,
// so no test number can belong to a real person. Birth date and sequence code are made up; the
// check digits were computed independently of the code under test.
// 测试用身份号码使用地区码 990101/990102/990103。"99" 不是已分配的省级代码，因此任何测试号码都
// 不可能属于真实的人。出生日期和顺序码均为虚构；校验码独立于被测代码计算得出。
const val ID_MALE_1990 = "990101199001011230"
const val ID_FEMALE_1990 = "990101199001011249"
const val ID_CHECK_X = "99010119900101102X"

/**
 * An axis-aligned OCR line; coordinates are in 0.1 mm on an 85.6 × 54 mm card.
 *
 * 与坐标轴对齐的 OCR 文本行；坐标以 0.1 mm 为单位，基于 85.6 × 54 mm 的卡片。
 */
fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, confidence: Float = 0.95f) =
    TextLine(
        text,
        confidence,
        Quad.fromRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
    )

fun validId(text: String): IdNumber =
    (IdNumber.parse(text, TEST_CLOCK) as IdNumberResult.Valid).idNumber

// The value types are regular classes, not data classes, so that adding a property does not break
// binary compatibility (docs/architecture.md, "Public API discipline"). These test-only helpers
// stand in for the `copy` functions they no longer have.
// 这些值类型是普通类而不是 data class，因此增加属性不会破坏二进制兼容性（docs/architecture.md，
// "Public API discipline"）。以下仅供测试使用的辅助函数代替它们不再具有的 `copy` 函数。

fun IdCardFront.copy(
    name: String? = this.name,
    gender: Gender? = this.gender,
    ethnicity: String? = this.ethnicity,
    birthDate: LocalDate? = this.birthDate,
    address: String? = this.address,
    idNumber: IdNumber? = this.idNumber,
    warnings: Set<ParseWarning> = this.warnings,
    invalidIdNumber: InvalidIdNumber? = this.invalidIdNumber,
): IdCardFront = IdCardFront(name, gender, ethnicity, birthDate, address, idNumber, warnings, invalidIdNumber)

fun IdCardBack.copy(
    issuingAuthority: String? = this.issuingAuthority,
    validity: ValidityPeriod? = this.validity,
    warnings: Set<BackWarning> = this.warnings,
): IdCardBack = IdCardBack(issuingAuthority, validity, warnings)

fun TextLine.copy(text: String = this.text): TextLine = TextLine(text, confidence, box)
