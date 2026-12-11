package io.github.mangi.eta.agent.web

import io.github.mangi.eta.data.model.CustomWebImageConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CustomImageSearchTest {
    @Test fun normalParseKeepsOriginalThumbnailPageTitleAndSourceHost() {
        val body = JSONObject().put("results", JSONArray().put(imageItem())).toString()

        val parsed = CustomImageSearchParser.parse(CustomWebImageConfig(), body)

        assertEquals(1, parsed.candidates.size)
        val candidate = parsed.candidates.single()
        assertEquals("https://img.example.com/a.jpg", candidate.imageUrl)
        assertEquals("https://www.site.example.com/post/1", candidate.pageUrl)
        assertEquals("海边的猫", candidate.title)
        assertEquals("site.example.com", candidate.sourceName)
        assertEquals(0, parsed.skipped)
    }

    @Test fun missingResultsPathIsConfigInvalidWithActualValue() {
        val body = JSONObject().put("data", JSONArray().put(imageItem())).toString()

        try {
            CustomImageSearchParser.parse(CustomWebImageConfig(), body)
            fail("resultsPath 取不到数组时必须报 IMAGE_CONFIG_INVALID")
        } catch (failure: ImageSearchConfigException) {
            assertEquals("IMAGE_CONFIG_INVALID", failure.code)
            assertTrue(failure.message.orEmpty().contains("resultsPath=results"))
            assertTrue(failure.message.orEmpty().contains("data"))
        }
    }

    @Test fun resultsPathPointingToObjectReportsActualKeys() {
        val body = JSONObject().put("results", JSONObject().put("items", JSONArray().put(imageItem()))).toString()

        try {
            CustomImageSearchParser.parse(CustomWebImageConfig(), body)
            fail("resultsPath 指向对象时必须报 IMAGE_CONFIG_INVALID")
        } catch (failure: ImageSearchConfigException) {
            assertEquals("IMAGE_CONFIG_INVALID", failure.code)
            assertTrue(failure.message.orEmpty().contains("resultsPath=results"))
            assertTrue(failure.message.orEmpty().contains("items"))
        }
    }

    @Test fun allItemsWithoutImageFieldsAreConfigInvalid() {
        val body = JSONObject().put(
            "results",
            JSONArray().put(JSONObject().put("id", 1)).put(JSONObject().put("id", 2)),
        ).toString()

        try {
            CustomImageSearchParser.parse(CustomWebImageConfig(), body)
            fail("结果里所有字段都取不到图片地址时必须报 IMAGE_CONFIG_INVALID")
        } catch (failure: ImageSearchConfigException) {
            assertEquals("IMAGE_CONFIG_INVALID", failure.code)
            assertTrue(failure.message.orEmpty().contains("字段全空"))
            assertTrue(failure.message.orEmpty().contains("imageField=url"))
            assertTrue(failure.message.orEmpty().contains("id"))
        }
    }

    @Test fun emptyArrayReturnsZeroCandidatesWithoutError() {
        val body = JSONObject().put("results", JSONArray()).toString()

        val parsed = CustomImageSearchParser.parse(CustomWebImageConfig(), body)

        assertTrue(parsed.candidates.isEmpty())
        assertEquals(0, parsed.skipped)
    }

    @Test fun thumbnailIsFallbackAndInvalidEntriesAreCounted() {
        val body = JSONObject().put(
            "results",
            JSONArray()
                .put(imageItem(url = "", thumb = "https://img.example.com/thumb.jpg", page = "", title = ""))
                .put(JSONObject().put("id", 9)),
        ).toString()

        val parsed = CustomImageSearchParser.parse(CustomWebImageConfig(), body)

        assertEquals(1, parsed.candidates.size)
        assertEquals("https://img.example.com/thumb.jpg", parsed.candidates.single().imageUrl)
        assertEquals("图片", parsed.candidates.single().title)
        assertEquals("img.example.com", parsed.candidates.single().sourceName)
        assertEquals(1, parsed.skipped)
    }

    @Test fun blankImageFieldsAreConfigInvalid() {
        val body = JSONObject().put("results", JSONArray().put(imageItem())).toString()
        val config = CustomWebImageConfig(imageField = "", thumbField = "")

        try {
            CustomImageSearchParser.parse(config, body)
            fail("原图与缩略图字段同时为空时必须报 IMAGE_CONFIG_INVALID")
        } catch (failure: ImageSearchConfigException) {
            assertEquals("IMAGE_CONFIG_INVALID", failure.code)
            assertTrue(failure.message.orEmpty().contains("imageField"))
        }
    }

    private fun imageItem(
        url: String = "https://img.example.com/a.jpg",
        thumb: String = "https://img.example.com/a_thumb.jpg",
        page: String = "https://www.site.example.com/post/1",
        title: String = "海边的猫",
    ): JSONObject = JSONObject()
        .put("url", url)
        .put("thumbnail", thumb)
        .put("page", page)
        .put("title", title)
}
