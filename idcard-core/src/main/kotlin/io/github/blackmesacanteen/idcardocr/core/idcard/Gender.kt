package io.github.blackmesacanteen.idcardocr.core.idcard

/**
 * Gender as printed on the card (性别) or encoded in the ID number.
 *
 * 卡面印制的性别（性别），或身份号码中编码的性别。
 */
public enum class Gender {
    /**
     * 男.
     *
     * 男。
     */
    MALE,

    /**
     * 女.
     *
     * 女。
     */
    FEMALE;

    /**
     * Parsing helpers, used by [IdCardFrontParser].
     *
     * 解析辅助函数，供 [IdCardFrontParser] 使用。
     */
    internal companion object {
        /**
         * The value printed on the card: exactly "男" or "女", nothing guessed.
         *
         * 卡面印制的值：必须恰好是 "男" 或 "女"，不做任何猜测。
         */
        fun fromPrinted(text: String): Gender? = when (text) {
            "男" -> MALE
            "女" -> FEMALE
            else -> null
        }
    }
}
