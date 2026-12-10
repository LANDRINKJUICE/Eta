package io.github.mangi.eta.agent.site

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上传体是纯字节拼装：这里逐字节钉住格式，免得改一行换行符就悄悄坏掉。 */
class SiteMultipartTest {
    @Test
    fun `text only body matches the wire format byte for byte`() {
        val body = SiteMultipart.build(
            "eta-abc",
            listOf(MultipartPart("title", "猫"), MultipartPart("page", "2")),
            emptyList(),
        )
        val expected = buildString {
            append("--eta-abc\r\n")
            append("Content-Disposition: form-data; name=\"title\"\r\n\r\n")
            append("猫\r\n")
            append("--eta-abc\r\n")
            append("Content-Disposition: form-data; name=\"page\"\r\n\r\n")
            append("2\r\n")
            append("--eta-abc--\r\n")
        }
        assertArrayEquals(expected.toByteArray(Charsets.UTF_8), body)
    }

    @Test
    fun `file bytes are written through without escaping`() {
        // 0..255 覆盖 CR/LF、0x00 和 0xFF：任何一个被转义，整张图就会坏
        val bytes = ByteArray(256) { it.toByte() }
        val body = SiteMultipart.build(
            "eta-file",
            emptyList(),
            listOf(MultipartFilePart("image", "cat.jpg", "image/jpeg", bytes)),
        )
        val headers = "--eta-file\r\n" +
            "Content-Disposition: form-data; name=\"image\"; filename=\"cat.jpg\"\r\n" +
            "Content-Type: image/jpeg\r\n\r\n"
        val expected = headers.toByteArray(Charsets.UTF_8) +
            bytes +
            "\r\n--eta-file--\r\n".toByteArray(Charsets.UTF_8)
        assertArrayEquals(expected, body)
        assertTrue(indexOf(body, bytes) >= 0)
    }

    @Test
    fun `mixed parts keep order and end with the closing boundary`() {
        val body = SiteMultipart.build(
            "eta-mix",
            listOf(MultipartPart("caption", "第一张"), MultipartPart("album", "旅行")),
            listOf(
                MultipartFilePart("file", "a.txt", "text/plain", "AAA".toByteArray(Charsets.UTF_8)),
                MultipartFilePart("file", "b.bin", "application/octet-stream", byteArrayOf(0, 1, 2)),
            ),
        )
        val markers = listOf(
            "--eta-mix\r\n",
            "name=\"caption\"",
            "第一张",
            "name=\"album\"",
            "name=\"file\"; filename=\"a.txt\"",
            "AAA",
            "name=\"file\"; filename=\"b.bin\"",
        ).map { indexOf(body, it.toByteArray(Charsets.UTF_8)) }
        assertTrue(markers.all { it >= 0 })
        // 严格递增 = 输出顺序与传入顺序一致
        assertEquals(markers.sorted(), markers)
        assertTrue(
            indexOf(body, "b.bin".toByteArray(Charsets.UTF_8)) <
                indexOf(body, "--eta-mix--\r\n".toByteArray(Charsets.UTF_8)),
        )
        val tail = "\r\n--eta-mix--\r\n".toByteArray(Charsets.UTF_8)
        assertArrayEquals(tail, body.copyOfRange(body.size - tail.size, body.size))
    }

    @Test
    fun `boundary is prefixed, well formed and different on every call`() {
        val seen = (1..64).map { SiteMultipart.boundary() }
        assertEquals(seen.size, seen.toSet().size)
        seen.forEach { value ->
            assertTrue(value.startsWith("eta-"))
            // RFC 2046：boundary 最长 70 字符，且只用 token 允许的字符
            assertTrue(value.length <= 70)
            assertTrue(value.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' })
        }
    }

    @Test
    fun `content type header carries the boundary verbatim`() {
        val boundary = SiteMultipart.boundary()
        assertEquals("multipart/form-data; boundary=$boundary", SiteMultipart.contentType(boundary))
        assertEquals(
            "multipart/form-data; boundary=fixed",
            SiteMultipart.contentType("fixed"),
        )
    }

    @Test
    fun `field values are utf8 including emoji`() {
        val value = "标题 🐱 café"
        val body = SiteMultipart.build("eta-utf8", listOf(MultipartPart("text", value)), emptyList())
        assertArrayEquals(
            byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x90.toByte(), 0xB1.toByte()),
            "🐱".toByteArray(Charsets.UTF_8),
        )
        assertTrue(indexOf(body, value.toByteArray(Charsets.UTF_8)) >= 0)
        // 按 UTF-8 解回来必须还是原值：证明没走平台默认编码
        assertTrue(String(body, Charsets.UTF_8).contains(value))
    }

    @Test
    fun `double quotes in names become percent escapes`() {
        val body = SiteMultipart.build(
            "eta-q",
            listOf(MultipartPart("a\"b", "v")),
            listOf(MultipartFilePart("f\"g", "x\"y.jpg", "image/jpeg", byteArrayOf(1))),
        )
        val text = String(body, Charsets.ISO_8859_1)
        assertTrue(text.contains("name=\"a%22b\""))
        assertTrue(text.contains("name=\"f%22g\"; filename=\"x%22y.jpg\""))
        assertFalse(text.contains("a\"b"))
    }

    @Test
    fun `line break in a field name fails with the part index`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build(
                "eta-bad",
                listOf(MultipartPart("ok", "1"), MultipartPart("bad\r\nname", "2")),
                emptyList(),
            )
        }
        assertEquals("SITE_UPLOAD_BAD_FIELD", error.code)
        assertEquals(1, error.detail.getInt("part_index"))
        assertEquals("bad\r\nname", error.detail.getString("name"))
        assertEquals("line_break", error.detail.getString("reason"))
    }

    @Test
    fun `empty field name fails as a bad field`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build("eta-bad", listOf(MultipartPart("", "v")), emptyList())
        }
        assertEquals("SITE_UPLOAD_BAD_FIELD", error.code)
        assertEquals(0, error.detail.getInt("part_index"))
        assertEquals("empty", error.detail.getString("reason"))
    }

    @Test
    fun `empty file name fails as a bad file name`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build(
                "eta-bad",
                emptyList(),
                listOf(MultipartFilePart("file", "", "image/jpeg", byteArrayOf(1))),
            )
        }
        assertEquals("SITE_UPLOAD_BAD_FILENAME", error.code)
        assertEquals(0, error.detail.getInt("part_index"))
        assertEquals("file", error.detail.getString("name"))
        assertEquals("", error.detail.getString("file_name"))
        assertEquals("empty", error.detail.getString("reason"))
    }

    @Test
    fun `line break in a file name fails as a bad file name`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build(
                "eta-bad",
                emptyList(),
                listOf(MultipartFilePart("file", "a\nb.jpg", "image/jpeg", byteArrayOf(1))),
            )
        }
        assertEquals("SITE_UPLOAD_BAD_FILENAME", error.code)
        assertEquals("a\nb.jpg", error.detail.getString("file_name"))
        assertEquals("line_break", error.detail.getString("reason"))
    }

    @Test
    fun `empty content type fails as a bad content type`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build(
                "eta-bad",
                emptyList(),
                listOf(MultipartFilePart("file", "a.jpg", "", byteArrayOf(1))),
            )
        }
        assertEquals("SITE_UPLOAD_BAD_CONTENT_TYPE", error.code)
        assertEquals(0, error.detail.getInt("part_index"))
        assertEquals("a.jpg", error.detail.getString("file_name"))
        assertEquals("empty", error.detail.getString("reason"))
    }

    @Test
    fun `file part index continues after the text fields`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build(
                "eta-bad",
                listOf(MultipartPart("a", "1")),
                listOf(MultipartFilePart("file", "a.jpg", "image/\r\njpeg", byteArrayOf(1))),
            )
        }
        assertEquals("SITE_UPLOAD_BAD_CONTENT_TYPE", error.code)
        assertEquals(1, error.detail.getInt("part_index"))
        assertEquals("line_break", error.detail.getString("reason"))
    }

    @Test
    fun `no fields and no files fails before writing anything`() {
        val error = assertThrows(SiteMultipartException::class.java) {
            SiteMultipart.build("eta-empty", emptyList(), emptyList())
        }
        assertEquals("SITE_UPLOAD_EMPTY", error.code)
        assertEquals(0, error.detail.getInt("fields"))
        assertEquals(0, error.detail.getInt("files"))
    }

    @Test
    fun `file content that looks like a boundary stays untouched`() {
        val tricky = "\r\n--eta-tricky\r\nContent-Disposition: form-data; name=\"x\"\r\n".toByteArray(Charsets.UTF_8)
        val body = SiteMultipart.build(
            "eta-tricky",
            emptyList(),
            listOf(MultipartFilePart("f", "x.bin", "application/octet-stream", tricky)),
        )
        assertTrue(indexOf(body, tricky) >= 0)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty()) return 0
        outer@ for (start in 0..haystack.size - needle.size) {
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) continue@outer
            }
            return start
        }
        return -1
    }
}
