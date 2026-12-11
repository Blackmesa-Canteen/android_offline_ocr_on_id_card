package io.github.blackmesacanteen.idcardocr.core.idcard

import io.github.blackmesacanteen.idcardocr.core.ocr.TextLine
import kotlin.math.abs
import kotlin.math.min

/**
 * One visual row of text: lines sorted left to right. Shared by the front and back parsers.
 *
 * 视觉上的一行文本：其中的文本行按从左到右排序。正面和背面解析器共用。
 */
internal class TextRow(val lines: List<TextLine>) {
    /**
     * The row's text with all whitespace removed.
     *
     * 去除所有空白后的行文本。
     */
    val text: String = lines.joinToString("") { line -> line.text.filterNot { it.isWhitespace() } }

    /**
     * The row's text with the boxes separated by one space.
     *
     * 各框之间以一个空格分隔的行文本。
     */
    val spacedText: String = lines.joinToString(" ") { it.text.trim() }
    val minX: Float = lines.minOf { it.box.minX }
    val maxX: Float = lines.maxOf { it.box.maxX }
    val minY: Float = lines.minOf { it.box.minY }
    val maxY: Float = lines.maxOf { it.box.maxY }
    val height: Float = lines.maxOf { it.box.height }
}

/**
 * Groups [lines] into rows from top to bottom: a line joins the current row when its vertical
 * centre is within [tolerance] times the smaller line height of the row's mean centre.
 *
 * 将 [lines] 自上而下归为若干行：若某文本行的垂直中心与当前行平均中心的距离不超过两者中较小行高的
 * [tolerance] 倍，则并入当前行。
 */
internal fun groupIntoRows(lines: List<TextLine>, tolerance: Float): List<TextRow> {
    val groups = mutableListOf<MutableList<TextLine>>()
    for (line in lines.sortedBy { it.box.centerY }) {
        val group = groups.lastOrNull()
        if (group != null) {
            val groupCenter = group.map { it.box.centerY }.average().toFloat()
            val limit = tolerance * min(line.box.height, group.minOf { it.box.height })
            if (abs(line.box.centerY - groupCenter) <= limit) {
                group += line
                continue
            }
        }
        groups += mutableListOf(line)
    }
    return groups.map { group -> TextRow(group.sortedBy { it.box.minX }) }
}
