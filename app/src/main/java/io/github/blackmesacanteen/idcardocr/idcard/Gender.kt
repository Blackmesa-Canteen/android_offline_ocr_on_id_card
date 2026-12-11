package io.github.blackmesacanteen.idcardocr.idcard

enum class Gender {
    MALE,
    FEMALE;

    companion object {
        /** The value printed on the card: exactly "男" or "女", nothing guessed. */
        fun fromPrinted(text: String): Gender? = when (text) {
            "男" -> MALE
            "女" -> FEMALE
            else -> null
        }
    }
}
