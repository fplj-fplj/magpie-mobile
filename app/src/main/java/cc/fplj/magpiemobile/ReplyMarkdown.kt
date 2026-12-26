package cc.fplj.magpiemobile

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

internal enum class ReplyEmphasis { BOLD, ITALIC, CODE }

internal data class ReplyRun(val text: String, val emphasis: Set<ReplyEmphasis> = emptySet())

internal sealed interface ReplyBlock {
    data class Prose(val runs: List<ReplyRun>, val heading: Int? = null) : ReplyBlock
    data class CodeBlock(val text: String, val language: String? = null) : ReplyBlock
    data class Quote(val blocks: List<ReplyBlock>) : ReplyBlock
    data class Items(val firstNumber: Int?, val items: List<List<ReplyBlock>>, val tight: Boolean) : ReplyBlock
    data class Table(val rows: List<List<List<ReplyRun>>>) : ReplyBlock
    data object Divider : ReplyBlock
}

private const val MAX_FORMATTED_CHARS = 64 * 1024
private val replyParser by lazy {
    Parser.builder()
        .maxOpenBlockParsers(32)
        .maxInlineNesting(16)
        .extensions(listOf(TablesExtension.builder().maxCells(256).build()))
        .build()
}

/** The original reply remains available, including when a document exceeds the rendering budget. */
internal fun parseReplyMarkdown(source: String): List<ReplyBlock>? {
    if (source.isBlank() || source.length > MAX_FORMATTED_CHARS) return null
    // Avoid reparsing ordinary text when it has no Markdown syntax characters.
    if (source.none { it in "#*_~\u0060[]<>!|.()-+=&\\\t\n\r" } && !source.startsWith("    ")) return null
    return try {
        val reader = ReplyMarkdownReader()
        val blocks = reader.blocks(replyParser.parse(source))
        blocks.takeIf { reader.formatted && it.isNotEmpty() }
    } catch (_: CannotFormatReply) {
        null
    } catch (_: IllegalArgumentException) {
        // The table extension can stop before producing a tree when it reaches its cell budget.
        null
    }
}

private class CannotFormatReply : RuntimeException()

private class ReplyMarkdownReader {
    var formatted = false
        private set
    private var blocksLeft = 180
    private var inlinesLeft = 3600

    private fun checkDepth(depth: Int) {
        if (depth > 12) throw CannotFormatReply()
    }

    fun blocks(parent: Node, depth: Int = 0): List<ReplyBlock> {
        checkDepth(depth)
        return parent.children().mapNotNull { node ->
            if (--blocksLeft < 0) throw CannotFormatReply()
            if (node !is Paragraph && node !is LinkReferenceDefinition) formatted = true
            when (node) {
                is Paragraph -> ReplyBlock.Prose(inlines(node))
                is Heading -> ReplyBlock.Prose(inlines(node), heading = node.level)
                is FencedCodeBlock -> ReplyBlock.CodeBlock(
                    node.literal, node.info.orEmpty().takeWhile { !it.isWhitespace() }.take(28)
                        .takeIf { label -> label.isNotEmpty() && label.all { it.isLetterOrDigit() || it in "_+-.#" } },
                )
                is IndentedCodeBlock -> ReplyBlock.CodeBlock(node.literal)
                is BlockQuote -> ReplyBlock.Quote(blocks(node, depth + 1))
                is BulletList -> list(node, null, depth)
                is OrderedList -> list(node, node.markerStartNumber ?: 1, depth)
                is TableBlock -> table(node)
                is ThematicBreak -> ReplyBlock.Divider
                is HtmlBlock -> ReplyBlock.Prose(listOf(ReplyRun(node.literal)))
                is LinkReferenceDefinition -> null
                else -> throw CannotFormatReply()
            }
        }.toList()
    }

    private fun list(node: ListBlock, first: Int?, depth: Int): ReplyBlock.Items = ReplyBlock.Items(
        firstNumber = first,
        items = node.children().map { item ->
            if (item !is ListItem || --blocksLeft < 0) throw CannotFormatReply()
            blocks(item, depth + 1)
        }.toList(),
        tight = node.isTight,
    )

    private fun table(node: TableBlock): ReplyBlock.Table {
        val rows = node.children().flatMap { group ->
            if (group !is TableHead && group !is TableBody) throw CannotFormatReply()
            group.children().map { row ->
                if (row !is TableRow || --blocksLeft < 0) throw CannotFormatReply()
                row.children().map { cell ->
                    if (cell !is TableCell || --blocksLeft < 0) throw CannotFormatReply()
                    inlines(cell)
                }.take(9).toList().also { if (it.size > 8) throw CannotFormatReply() }
            }
        }.take(33).toList()
        if (rows.isEmpty() || rows.size > 32 || rows.first().isEmpty()) throw CannotFormatReply()
        return ReplyBlock.Table(rows)
    }

    private fun inlines(parent: Node): List<ReplyRun> = buildList {
        collectRuns(parent, emptySet(), 0)
    }

    private fun MutableList<ReplyRun>.collectRuns(parent: Node, emphasis: Set<ReplyEmphasis>, depth: Int) {
        checkDepth(depth)
        for (node in parent.children()) {
            if (--inlinesLeft < 0) throw CannotFormatReply()
            if (node !is Text && node !is SoftLineBreak) formatted = true
            when (node) {
                is Text -> add(ReplyRun(node.literal, emphasis))
                is Emphasis -> collectRuns(node, emphasis + ReplyEmphasis.ITALIC, depth + 1)
                is StrongEmphasis -> collectRuns(node, emphasis + ReplyEmphasis.BOLD, depth + 1)
                is Code -> add(ReplyRun(node.literal, emphasis + ReplyEmphasis.CODE))
                is SoftLineBreak, is HardLineBreak -> add(ReplyRun("\n", emphasis))
                // Link targets stay in the source view. Do not make model output an app action.
                is Link -> collectRuns(node, emphasis, depth + 1)
                is Image -> {
                    add(ReplyRun("[图片] ", emphasis))
                    collectRuns(node, emphasis, depth + 1)
                }
                is HtmlInline -> add(ReplyRun(node.literal, emphasis))
                else -> throw CannotFormatReply()
            }
        }
    }
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }
