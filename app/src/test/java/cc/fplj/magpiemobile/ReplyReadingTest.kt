package cc.fplj.magpiemobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyReadingTest {
    @Test fun outlineKeepsDuplicateTitlesAndSkipsExamplesAndNestedQuotations() {
        val source = """
            # **概览**

            > ## 引用标题

            ~~~ txt
            # 代码示例
            ~~~

            ### 参考 [文档](https://example.invalid/private)

            ## 概览
        """.trimIndent()
        assertEquals(listOf(
            ReadingSection(0, 1, "概览"), ReadingSection(3, 3, "参考 文档"), ReadingSection(4, 2, "概览"),
        ), readingDocument(source).sections)
    }

    @Test fun plainAndOversizedTextStayReadableWithoutAnOutline() {
        val plain = readingDocument("一🌳二")
        assertEquals(3, plain.characterCount)
        assertNull(plain.blocks)
        val oversized = readingDocument("# 超长\n" + "文".repeat(65536))
        assertNull(oversized.blocks)
        assertTrue(oversized.sections.isEmpty())
    }

    @Test fun reflowUsesSectionBoundariesAndPreservesTopAndEnd() {
        val old = mapOf(0 to 0, 6 to 100, 9 to 500)
        val new = mapOf(0 to 0, 6 to 220, 9 to 820)
        assertEquals(370, readingPosition(old, 200, 700).offset(new, 1000))
        assertEquals(220, readingPosition(old, 100, 700).offset(new, 1000))
        assertEquals(910, readingPosition(old, 600, 700).offset(new, 1000))
        assertEquals(0, readingPosition(old, 0, 0).offset(new, 1000))
        assertEquals(1000, readingPosition(old, 700, 700).offset(new, 1000))
        assertEquals(300, readingPosition(emptyMap(), 150, 200).offset(emptyMap(), 400))
        assertEquals(90, readingPosition(old, 100, 700).offset(new, 90))
    }
}
