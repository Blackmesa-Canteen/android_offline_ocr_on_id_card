package io.github.blackmesacanteen.idcardocr.ppocr

/**
 * Greedy CTC decoding of the recognition model's output, ported from PaddleOCR v3.8.0
 * `ppocr/postprocess/rec_postprocess.py` (`BaseRecLabelDecode.__init__`, `add_special_char` and
 * `decode` of `CTCLabelDecode`); PaddleX v3.8.0
 * `paddlex/inference/models/text_recognition/processors.py` (`CTCLabelDecode`) does the same.
 *
 * Classes: index 0 is the CTC blank, indices 1..n are the dictionary entries in file order, and
 * the last index is a space (PaddleOCR's `use_space_char=True`). Per time step the most probable
 * class is taken (first one on ties, like `numpy.argmax`); repeats of the previous step are
 * collapsed and blanks dropped. The confidence is the mean of the kept steps' maximum
 * probabilities, or 0 when nothing is kept.
 *
 * Pure Kotlin, immutable and thread-safe.
 *
 * 识别模型输出的贪心 CTC 解码，移植自 PaddleOCR v3.8.0 `ppocr/postprocess/rec_postprocess.py`
 * （`BaseRecLabelDecode.__init__`、`CTCLabelDecode` 的 `add_special_char` 和 `decode`）；PaddleX
 * v3.8.0 `paddlex/inference/models/text_recognition/processors.py`（`CTCLabelDecode`）的做法相同。
 *
 * 类别：下标 0 为 CTC 空白，1..n 为按文件顺序排列的字典条目，最后一个下标为空格（PaddleOCR 的
 * `use_space_char=True`）。每个时间步取概率最大的类别（并列时取第一个，与 `numpy.argmax` 相同）；
 * 与上一步相同的重复类别被合并，空白被丢弃。置信度为保留下来的各时间步最大概率的平均值；若没有保留
 * 任何时间步则为 0。
 *
 * 纯 Kotlin 实现，不可变，线程安全。
 *
 * @param dictionary the dictionary entries in file order (an entry may be more than one UTF-16
 *   unit, e.g. a character outside the BMP). / 按文件顺序排列的字典条目（一个条目可能多于一个
 *   UTF-16 单元，例如 BMP 之外的字符）。
 */
internal class CtcDecoder(dictionary: List<String>) {
    private val characters: List<String> = buildList {
        add("") // blank, index 0 / 空白，下标 0
        addAll(dictionary)
        add(" ")
    }

    /**
     * The number of classes the model must output per time step.
     *
     * 模型在每个时间步应输出的类别数。
     */
    val classCount: Int get() = characters.size

    /**
     * Decodes one line.
     *
     * 解码一行。
     *
     * @param probabilities row-major [steps] × [classCount] probabilities, starting at [offset]. /
     *   行优先的 [steps] × [classCount] 概率，从 [offset] 开始。
     * @param steps the number of time steps. / 时间步数。
     * @param offset where this line starts in [probabilities]. / 该行在 [probabilities] 中的起始位置。
     * @return the text and its confidence in 0..1. / 文本及其 0..1 的置信度。
     */
    fun decode(probabilities: FloatArray, steps: Int, offset: Int = 0): Pair<String, Float> {
        val classes = classCount
        require(offset >= 0 && offset + steps * classes <= probabilities.size) {
            "probabilities too short for $steps steps of $classes classes"
        }
        val text = StringBuilder()
        var confidenceSum = 0.0
        var kept = 0
        var previous = -1
        for (t in 0 until steps) {
            val base = offset + t * classes
            var best = 0
            var bestProbability = probabilities[base]
            for (c in 1 until classes) {
                val p = probabilities[base + c]
                if (p > bestProbability) {
                    best = c
                    bestProbability = p
                }
            }
            // Keep a step if it is not blank and differs from the previous step
            // (is_remove_duplicate=True, ignored token 0).
            // 若该步不是空白且与上一步不同则保留（is_remove_duplicate=True，忽略下标 0）。
            if (best != 0 && best != previous) {
                text.append(characters[best])
                confidenceSum += bestProbability
                kept++
            }
            previous = best
        }
        val confidence = if (kept == 0) 0f else (confidenceSum / kept).toFloat()
        return text.toString() to confidence
    }

    companion object {
        /**
         * Parses a dictionary file like PaddleOCR (`line.decode("utf-8").strip("\n").strip("\r\n")`
         * for each line of `readlines()`): one entry per line, line breaks removed, nothing else
         * trimmed.
         *
         * 按 PaddleOCR 的方式解析字典文件（对 `readlines()` 的每一行执行
         * `line.decode("utf-8").strip("\n").strip("\r\n")`）：每行一个条目，去掉换行符，不做其他修剪。
         */
        fun parseDictionary(text: String): List<String> {
            val lines = text.split('\n').map { it.removeSuffix("\r") }
            // A final line break does not start another entry.
            // 结尾的换行符不会开始一个新条目。
            return if (text.endsWith('\n')) lines.dropLast(1) else lines
        }
    }
}
