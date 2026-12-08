package io.github.mangi.eta.agent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 正文分页的边界行为：越界要返回空页，不能报错（JSON 接口曾经因此读不出来）。 */
class WebPageContentTest {

    private fun textDoc(body: String) = WebPageContent.extract(body, "text/plain", "https://example.com")

    @Test
    fun `offset beyond content returns empty page instead of failing`() {
        val page = WebPageContent.page(textDoc("hello"), offsetChars = 999, maxChars = 100)
        assertEquals(5, page.offsetChars)
        assertEquals("", page.content)
        assertFalse(page.hasMore)
    }

    @Test
    fun `normal range still slices correctly`() {
        val page = WebPageContent.page(textDoc("hello"), offsetChars = 2, maxChars = 3)
        assertEquals(2, page.offsetChars)
        assertEquals("llo", page.content)
        assertFalse(page.hasMore)
    }

    @Test
    fun `negative offset reports the actual value`() {
        val error = runCatching { WebPageContent.page(textDoc("hello"), offsetChars = -1) }
            .exceptionOrNull()
        assertTrue(error is WebPageContentException)
        assertEquals("INVALID_CONTENT_RANGE", (error as WebPageContentException).code)
        assertTrue(error.message.orEmpty().contains("-1"))
    }

    @Test
    fun `max chars not positive reports the actual value`() {
        val error = runCatching { WebPageContent.page(textDoc("hello"), offsetChars = 0, maxChars = 0) }
            .exceptionOrNull()
        assertTrue(error is WebPageContentException)
        assertTrue(error.message.orEmpty().contains("0"))
    }

    @Test
    fun `json body is readable as text content`() {
        val doc = WebPageContent.extract("""{"ok":true}""", "application/json", "https://example.com/api")
        val page = WebPageContent.page(doc, offsetChars = 0, maxChars = 16_000)
        assertEquals("""{"ok":true}""", page.content)
    }
}
