package cc.fplj.magpiemobile

import kotlin.math.roundToInt

internal data class ReadingSection(val index: Int, val level: Int, val title: String)

internal data class ReadingDocument(
    val blocks: List<ReplyBlock>?,
    val sections: List<ReadingSection>,
    val characterCount: Int,
)

internal fun readingDocument(source: String): ReadingDocument {
    val blocks = parseReplyMarkdown(source)
    // Only direct headings have a reading position. Keep duplicate titles distinct by block index.
    val sections = blocks.orEmpty().mapIndexedNotNull { index, block ->
        if (block !is ReplyBlock.Prose || block.heading == null) return@mapIndexedNotNull null
        val title = block.runs.joinToString("") { it.text }.trim()
        if (title.isEmpty()) null else ReadingSection(index, block.heading, title)
    }
    return ReadingDocument(blocks, sections, source.codePointCount(0, source.length))
}

/** Keep the same fraction of the current section on reflow, or of the page if it has no headings. */
internal data class ReadingPosition(val start: Int?, val end: Int?, val fraction: Float) {
    fun offset(headings: Map<Int, Int>, maximum: Int): Int {
        val from = start?.let(headings::get) ?: 0
        val to = end?.let(headings::get) ?: maximum
        return (from + (to - from) * fraction).roundToInt().coerceIn(0, maximum)
    }
}

internal fun readingPosition(headings: Map<Int, Int>, offset: Int, maximum: Int): ReadingPosition {
    if (offset <= 0) return ReadingPosition(null, null, 0f)
    if (offset >= maximum) return ReadingPosition(null, null, 1f)
    val start = headings.entries.filter { it.value <= offset }.maxByOrNull { it.value }
    val end = headings.entries.filter { it.value > offset }.minByOrNull { it.value }
    val from = start?.value ?: 0
    val to = end?.value ?: maximum
    return ReadingPosition(start?.key, end?.key, (offset - from).toFloat() / (to - from))
}
