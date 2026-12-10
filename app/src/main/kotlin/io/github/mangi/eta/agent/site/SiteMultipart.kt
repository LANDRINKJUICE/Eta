package io.github.mangi.eta.agent.site

import org.json.JSONObject
import java.security.SecureRandom

/** 上传接口上的普通文本字段：站点通常还要 token、说明、相册名之类。 */
internal data class MultipartPart(
    val name: String,
    val value: String,
)

/**
 * 上传接口上的文件字段。
 *
 * bytes 由调用方在内存里准备好：这里不碰磁盘、不猜 MIME，只负责按规范写进 body。
 */
internal data class MultipartFilePart(
    val name: String,          // 表单字段名
    val fileName: String,      // 上传时用的文件名
    val contentType: String,   // 例如 image/jpeg
    val bytes: ByteArray,
)

/**
 * 上传体构造失败。
 *
 * code 细分到每种原因，是因为调用方要把它原样回给用户：
 * 只说"上传失败"的话，用户不知道该去改字段名、文件名还是 Content-Type。
 */
internal class SiteMultipartException(
    val code: String,
    message: String,
    val detail: JSONObject = JSONObject(),
) : IllegalArgumentException(message)

/**
 * multipart/form-data 请求体构造（RFC 7578）。
 *
 * 纯函数：不读文件、不发请求、不写日志，站点引擎和单测都直接调。
 * 文本字段与文件字段按"先 fields 后 files、各自保持传入顺序"输出，
 * 因此 part_index 是 body 里的全局序号（第 i 个 field 是 i，第 j 个 file 是 fields.size + j）。
 */
internal object SiteMultipart {
    /** 前缀让抓包和日志里一眼认出这是 Eta 造的 boundary，而不是站点自己回显的。 */
    private const val BOUNDARY_PREFIX = "eta"

    /** 128 位随机：足够避开正文内容里的巧合，长度也远低于 RFC 2046 的 70 字符上限。 */
    private const val BOUNDARY_RANDOM_BYTES = 16

    private const val CRLF = "\r\n"

    private val HEX = "0123456789abcdef".toCharArray()

    // 共用一份即可，SecureRandom 本身线程安全。
    private val random = SecureRandom()

    /** 随机 boundary（含前缀，便于识别），每次调用都不同。 */
    fun boundary(): String {
        val bytes = ByteArray(BOUNDARY_RANDOM_BYTES)
        random.nextBytes(bytes)
        return buildString(BOUNDARY_PREFIX.length + 1 + BOUNDARY_RANDOM_BYTES * 2) {
            append(BOUNDARY_PREFIX).append('-')
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4]).append(HEX[value and 0x0F])
            }
        }
    }

    /** 对应的 Content-Type 头值：multipart/form-data; boundary=... */
    fun contentType(boundary: String): String = "multipart/form-data; boundary=$boundary"

    /**
     * 按 multipart/form-data 规范拼请求体。
     * fields 与 files 都按传入顺序输出；允许其中之一为空列表，但两者都空要报错。
     */
    fun build(
        boundary: String,
        fields: List<MultipartPart>,
        files: List<MultipartFilePart>,
    ): ByteArray {
        if (fields.isEmpty() && files.isEmpty()) {
            // 空 body 到站点只会换来一个 400，这里先点明是"没给内容"。
            throw SiteMultipartException(
                "SITE_UPLOAD_EMPTY",
                "multipart 请求体至少要有一个文本字段或一个文件",
                JSONObject().put("fields", 0).put("files", 0),
            )
        }
        // 先整体校验再拼字节：任何一处不合法都整份失败，别把半截 body 发出去。
        fields.forEachIndexed { index, field -> requireName(field.name, index) }
        files.forEachIndexed { index, file ->
            val partIndex = fields.size + index
            requireName(file.name, partIndex)
            requireFileName(file, partIndex)
            requireContentType(file, partIndex)
        }

        val chunks = ArrayList<ByteArray>(fields.size * 4 + files.size * 5 + 1)
        fields.forEach { field ->
            chunks += "--$boundary$CRLF".toByteArray(Charsets.UTF_8)
            val headers = "Content-Disposition: form-data; name=\"${quoted(field.name)}\"$CRLF$CRLF"
            chunks += headers.toByteArray(Charsets.UTF_8)
            chunks += field.value.toByteArray(Charsets.UTF_8)
            chunks += CRLF.toByteArray(Charsets.UTF_8)
        }
        files.forEach { file ->
            chunks += "--$boundary$CRLF".toByteArray(Charsets.UTF_8)
            val headers = "Content-Disposition: form-data; name=\"${quoted(file.name)}\"; " +
                "filename=\"${quoted(file.fileName)}\"$CRLF" +
                "Content-Type: ${file.contentType}$CRLF$CRLF"
            chunks += headers.toByteArray(Charsets.UTF_8)
            chunks += file.bytes
            chunks += CRLF.toByteArray(Charsets.UTF_8)
        }
        chunks += "--$boundary--$CRLF".toByteArray(Charsets.UTF_8)
        return concat(chunks)
    }

    private fun requireName(name: String, partIndex: Int) {
        val reason = when {
            name.isEmpty() -> "empty"
            name.hasLineBreak() -> "line_break"
            else -> return
        }
        val message = if (reason == "empty") {
            "第 $partIndex 个 part 缺少字段名"
        } else {
            "第 $partIndex 个 part 的字段名含换行符"
        }
        throw SiteMultipartException(
            "SITE_UPLOAD_BAD_FIELD",
            message,
            JSONObject()
                .put("part_index", partIndex)
                .put("name", name)
                .put("reason", reason),
        )
    }

    private fun requireFileName(file: MultipartFilePart, partIndex: Int) {
        val reason = when {
            file.fileName.isEmpty() -> "empty"
            file.fileName.hasLineBreak() -> "line_break"
            else -> return
        }
        val message = if (reason == "empty") {
            "第 $partIndex 个 part 缺少文件名"
        } else {
            "第 $partIndex 个 part 的文件名含换行符"
        }
        throw SiteMultipartException(
            "SITE_UPLOAD_BAD_FILENAME",
            message,
            JSONObject()
                .put("part_index", partIndex)
                .put("name", file.name)
                .put("file_name", file.fileName)
                .put("reason", reason),
        )
    }

    private fun requireContentType(file: MultipartFilePart, partIndex: Int) {
        val reason = when {
            file.contentType.isEmpty() -> "empty"
            file.contentType.hasLineBreak() -> "line_break"
            else -> return
        }
        val message = if (reason == "empty") {
            "第 $partIndex 个 part 缺少 Content-Type"
        } else {
            "第 $partIndex 个 part 的 Content-Type 含换行符"
        }
        throw SiteMultipartException(
            "SITE_UPLOAD_BAD_CONTENT_TYPE",
            message,
            JSONObject()
                .put("part_index", partIndex)
                .put("name", file.name)
                .put("file_name", file.fileName)
                .put("content_type", file.contentType)
                .put("reason", reason),
        )
    }

    /** 头部里的双引号会截断参数值，按 RFC 7578 的惯例换成 %22 而不是硬塞转义反斜杠。 */
    private fun quoted(value: String): String = value.replace("\"", "%22")

    private fun String.hasLineBreak(): Boolean = indexOf('\r') >= 0 || indexOf('\n') >= 0

    private fun concat(chunks: List<ByteArray>): ByteArray {
        val out = ByteArray(chunks.sumOf { it.size })
        var at = 0
        for (chunk in chunks) {
            chunk.copyInto(out, at)
            at += chunk.size
        }
        return out
    }
}
