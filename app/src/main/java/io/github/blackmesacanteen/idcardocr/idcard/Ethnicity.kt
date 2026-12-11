package io.github.blackmesacanteen.idcardocr.idcard

/** The 56 ethnic groups as printed on the card (without the "族" suffix). */
object Ethnicity {
    /** In GB/T 3304 code order. */
    val ALL: List<String> = listOf(
        "汉", "蒙古", "回", "藏", "维吾尔", "苗", "彝", "壮", "布依", "朝鲜",
        "满", "侗", "瑶", "白", "土家", "哈尼", "哈萨克", "傣", "黎", "傈僳",
        "佤", "畲", "高山", "拉祜", "水", "东乡", "纳西", "景颇", "柯尔克孜", "土",
        "达斡尔", "仫佬", "羌", "布朗", "撒拉", "毛南", "仡佬", "锡伯", "阿昌", "普米",
        "塔吉克", "怒", "乌孜别克", "俄罗斯", "鄂温克", "德昂", "保安", "裕固", "京", "塔塔尔",
        "独龙", "鄂伦春", "赫哲", "门巴", "珞巴", "基诺",
    )

    private val NAMES = ALL.toSet()

    /** Longest official name; longer input is not an ethnicity value. */
    private val MAX_LENGTH = ALL.maxOf { it.length } + 1

    /**
     * Matches an OCR'd ethnicity value. A leading "民族"/"族" label and a trailing "族" are removed
     * first. Returns the exact name if there is one; otherwise the single name at edit distance 1,
     * or null if there is none or more than one (so a misread one-character name is never guessed).
     */
    fun match(text: String): String? {
        val value = text.filterNot { it.isWhitespace() }
            .trimStart('民', '族')
            .removeSuffix("族")
        if (value.isEmpty() || value.length > MAX_LENGTH) return null
        if (value in NAMES) return value
        val nearest = ALL.filter { editDistance(value, it) == 1 }
        return nearest.singleOrNull()
    }

    /** Levenshtein distance; the strings here are a few characters long. */
    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitution)
            }
            previous = current
        }
        return previous[b.length]
    }
}
