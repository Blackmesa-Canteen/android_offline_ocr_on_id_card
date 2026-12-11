package io.github.blackmesacanteen.idcardocr.core.idcard

import java.time.LocalDate

/**
 * Something the parser noticed that the user should check on the card.
 *
 * 解析器发现的、需要用户在卡面上核对的问题。
 */
public enum class ParseWarning {
    /**
     * The printed gender differs from the one encoded in the ID number.
     *
     * 卡面印制的性别与身份号码中编码的性别不一致。
     */
    GENDER_MISMATCH,

    /**
     * The printed birth date differs from the one encoded in the ID number.
     *
     * 卡面印制的出生日期与身份号码中编码的出生日期不一致。
     */
    BIRTH_DATE_MISMATCH,

    /**
     * Text that looks like an ID number was found, but it is not a valid one.
     *
     * 找到了看起来像身份号码的文本，但它不是有效的号码。
     */
    ID_NUMBER_INVALID,

    /**
     * The ID number was only valid after replacing characters that OCR commonly confuses.
     *
     * 身份号码只有在替换了 OCR 常混淆的字符之后才有效。
     */
    ID_NUMBER_CORRECTED,

    /**
     * Text was found after the 民族 label, but it is not one of the 56 names.
     *
     * 在 民族 标签之后找到了文本，但它不属于 56 个民族名称之一。
     */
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
 * accident. Immutable and safe to share between threads.
 *
 * 居民身份证正面（照片面）的各字段。null 表示"未找到"。
 *
 * 当 [idNumber] 存在时，[gender] 和 [birthDate] 取自号码中编码的值（号码经过校验码验证，不像单个
 * OCR 字符那样不可靠）；卡面印制的值只用于交叉核对，并通过 [warnings] 报告。没有身份号码时，它们就是
 * 卡面印制的值。
 *
 * [toString] 不输出个人数据，以免该对象意外进入日志。不可变，可安全地在线程间共享。
 */
public class IdCardFront(
    /**
     * 姓名: two or more Han characters, optionally with middle dots.
     *
     * 姓名：两个或以上汉字，可含间隔点。
     */
    public val name: String? = null,
    /**
     * 性别; from [idNumber] when it is present.
     *
     * 性别；[idNumber] 存在时取自该号码。
     */
    public val gender: Gender? = null,
    /**
     * 民族: one of the 56 official names, without the "族" suffix.
     *
     * 民族：56 个正式名称之一，不带 "族" 后缀。
     */
    public val ethnicity: String? = null,
    /**
     * 出生; from [idNumber] when it is present.
     *
     * 出生；[idNumber] 存在时取自该号码。
     */
    public val birthDate: LocalDate? = null,
    /**
     * 住址: the wrapped address lines joined without separators.
     *
     * 住址：折行的地址各行直接拼接，不加分隔符。
     */
    public val address: String? = null,
    /**
     * 公民身份号码, validated.
     *
     * 公民身份号码，已校验。
     */
    public val idNumber: IdNumber? = null,
    /**
     * What the user should check on the card.
     *
     * 需要用户在卡面上核对的内容。
     */
    public val warnings: Set<ParseWarning> = emptySet(),
    /**
     * Text that looks like the ID number but failed validation, with the reason; only when
     * [idNumber] is null. Personal data, masked in [toString].
     *
     * 看起来像身份号码但未通过校验的文本及原因；仅在 [idNumber] 为 null 时存在。属于个人数据，在
     * [toString] 中脱敏。
     */
    public val invalidIdNumber: InvalidIdNumber? = null,
) {
    /**
     * Equal when every field, [warnings] and [invalidIdNumber] are equal.
     *
     * 所有字段、[warnings] 和 [invalidIdNumber] 都相等时即相等。
     */
    override fun equals(other: Any?): Boolean =
        other is IdCardFront && name == other.name && gender == other.gender &&
            ethnicity == other.ethnicity && birthDate == other.birthDate && address == other.address &&
            idNumber == other.idNumber && warnings == other.warnings &&
            invalidIdNumber == other.invalidIdNumber

    /**
     * Hash of every field, [warnings] and [invalidIdNumber].
     *
     * 所有字段、[warnings] 与 [invalidIdNumber] 的哈希值。
     */
    override fun hashCode(): Int {
        var result = name?.hashCode() ?: 0
        result = 31 * result + (gender?.hashCode() ?: 0)
        result = 31 * result + (ethnicity?.hashCode() ?: 0)
        result = 31 * result + (birthDate?.hashCode() ?: 0)
        result = 31 * result + (address?.hashCode() ?: 0)
        result = 31 * result + (idNumber?.hashCode() ?: 0)
        result = 31 * result + warnings.hashCode()
        result = 31 * result + (invalidIdNumber?.hashCode() ?: 0)
        return result
    }

    /**
     * Masked: names the fields that are present, never their values.
     *
     * 已脱敏：只列出存在的字段名，从不输出字段值。
     */
    override fun toString(): String {
        val present = listOfNotNull(
            "name".takeIf { name != null },
            "gender".takeIf { gender != null },
            "ethnicity".takeIf { ethnicity != null },
            "birthDate".takeIf { birthDate != null },
            "address".takeIf { address != null },
            "idNumber".takeIf { idNumber != null },
            "invalidIdNumber".takeIf { invalidIdNumber != null },
        )
        return "IdCardFront(present=$present, warnings=$warnings)"
    }
}
