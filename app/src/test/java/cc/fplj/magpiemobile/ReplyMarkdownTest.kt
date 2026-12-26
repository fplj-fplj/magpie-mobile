package cc.fplj.magpiemobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyMarkdownTest {
    @Test fun headingsQuotesListsAndInlineStylesKeepTheirContent() {
        val source = """
            ## 阅读提要

            先看 **重点 *强调* 结束**，再检查 @inline@。

            3. 第三项
               - 子项
            4. 第四项

            > 补充说明

            ---
        """.trimIndent().replace('@', 96.toChar())
        val blocks = checkNotNull(parseReplyMarkdown(source))
        val heading = blocks[0] as ReplyBlock.Prose
        assertEquals(2, heading.heading)
        assertEquals("阅读提要", heading.runs.single().text)
        val runs = (blocks[1] as ReplyBlock.Prose).runs
        assertTrue(runs.any { it.text == "强调" &&
            it.emphasis == setOf(ReplyEmphasis.BOLD, ReplyEmphasis.ITALIC) })
        assertTrue(runs.any { it.text == "inline" && it.emphasis == setOf(ReplyEmphasis.CODE) })
        val list = blocks[2] as ReplyBlock.Items
        assertEquals(3, list.firstNumber)
        assertEquals(2, list.items.size)
        val nested = list.items.first().last() as ReplyBlock.Items
        assertNull(nested.firstNumber)
        assertEquals("子项", (nested.items.single().single() as ReplyBlock.Prose).runs.single().text)
        val quote = blocks[3] as ReplyBlock.Quote
        assertEquals("补充说明", (quote.blocks.single() as ReplyBlock.Prose).runs.single().text)
        assertEquals(ReplyBlock.Divider, blocks[4])
    }

    @Test fun fencesRetainIndentationBlankLinesAndTheInformationLabel() {
        val source = "~~~~ kotlin sample\r\n    val n = 2\r\n\r\n    println(n)\r\n~~~~\r\n"
        val code = checkNotNull(parseReplyMarkdown(source)).single() as ReplyBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("    val n = 2\n\n    println(n)\n", code.text)
        assertEquals(ReplyBlock.CodeBlock("one\n"), checkNotNull(parseReplyMarkdown("    one")).single())
    }

    @Test fun tablesKeepLabelsAndInlineCodeWhileLinksAndHtmlStayInert() {
        val source = """
            | 工具 | 用途 |
            | --- | --- |
            | @git status@ | **检查** |

            [文档](https://example.invalid/document) ![示意图](https://example.invalid/image.png)

            <div>
            文本 HTML
            </div>
        """.trimIndent().replace('@', 96.toChar())
        val blocks = checkNotNull(parseReplyMarkdown(source))
        val table = blocks[0] as ReplyBlock.Table
        assertEquals(listOf("工具", "用途"), table.rows[0].map { it.single().text })
        assertEquals(ReplyRun("git status", setOf(ReplyEmphasis.CODE)), table.rows[1][0].single())
        val renderedLink = (blocks[1] as ReplyBlock.Prose).runs.joinToString("") { it.text }
        assertEquals("文档 [图片] 示意图", renderedLink)
        assertFalse(renderedLink.contains("https://"))
        val html = (blocks[2] as ReplyBlock.Prose).runs.single().text
        assertTrue(html.startsWith("<div>"))
        assertTrue(html.contains("文本 HTML"))
    }

    @Test fun plainTextAndOversizeDocumentsKeepTheOriginalPresentation() {
        assertNull(parseReplyMarkdown("纯文本\n保留原始换行，内容不足以启用格式。"))
        assertNull(parseReplyMarkdown("\n\t "))
        assertNull(parseReplyMarkdown("## Title\n" + "a".repeat(65_536)))
        assertNull(parseReplyMarkdown(List(200) { "# 标题" }.joinToString("\n\n")))
        val largeTable = "| " + List(9) { "标题" }.joinToString(" | ") + " |\n" +
            ("| --- ".repeat(9) + "|\n") + ("| 字 ".repeat(9) + "|\n").repeat(30)
        assertNull(parseReplyMarkdown(largeTable))
    }
}
