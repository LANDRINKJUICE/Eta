package io.github.mangi.eta.agent.browser

import org.json.JSONObject

/** 浏览器文本结果的最终 UTF-8 载荷闸门。 */
internal object BrowserPayloadLimiter {
    const val MAX_BYTES = 12 * 1024

    /** site_fetch 的 text 是"接口原始响应体"，是数据不是展示文本，必须完整送到，否则会被截成非法 JSON。 */
    const val MAX_SITE_BYTES = 2 * 1024 * 1024

    fun serialize(envelope: JSONObject, maxBytes: Int = MAX_BYTES): String {
        require(maxBytes >= 512)
        // 页面内取数（site_fetch）需要完整 body；展示类动作仍按 12KB 控制，避免把会话撑爆。
        val budget = if (envelope.optString("action") == "site_fetch") {
            maxOf(maxBytes, MAX_SITE_BYTES)
        } else {
            maxBytes
        }

        fun encodedSize(): Int = envelope.toString().toByteArray(Charsets.UTF_8).size

        envelope.optJSONArray("elements")?.let { elements ->
            if (encodedSize() > budget) {
                val originalCount = elements.length()
                envelope.put("elements_truncated", true)
                envelope.put("truncated", true)
                while (elements.length() > 0 && encodedSize() > budget) {
                    elements.remove(elements.length() - 1)
                    envelope.put("element_count", elements.length())
                }
                if (elements.length() == originalCount) {
                    envelope.remove("elements_truncated")
                }
            }
        }

        if (encodedSize() > budget && envelope.has("text")) {
            val original = envelope.optString("text")
            val offset = envelope.optInt("offset", 0).coerceAtLeast(0)
            envelope.put("payload_truncated", true)
            envelope.put("truncated", true)
            envelope.put("text", "")
            envelope.put("returned_chars", 0)
            envelope.put("next_offset", offset)

            var bestEnd = 0
            var low = 0
            var high = original.length
            while (low <= high) {
                val midpoint = (low + high) ushr 1
                val safeEnd = safePrefixEnd(original, midpoint)
                envelope.put("text", original.substring(0, safeEnd))
                envelope.put("returned_chars", safeEnd)
                envelope.put("next_offset", offset + safeEnd)
                if (encodedSize() <= budget) {
                    bestEnd = safeEnd
                    low = midpoint + 1
                } else {
                    high = midpoint - 1
                }
            }
            envelope.put("text", original.substring(0, bestEnd))
            envelope.put("returned_chars", bestEnd)
            envelope.put("next_offset", offset + bestEnd)
        }

        if (encodedSize() <= budget) return envelope.toString()

        val minimal = JSONObject()
        listOf(
            "ok", "tool", "action", "status", "code", "message", "content_source",
            "network_policy", "url", "display_url", "host", "title", "http_status",
            "risk_challenge",
            // site_eval 的唯一产出就是 value；漏了它，超限时 token 会被整条丢掉，
            // 表现是"取 token 永远为空"，而且完全看不出为什么。
            "value",
            // text 是 site_fetch 的整段响应体；漏了它，页面内取数永远"拿不到数据"。
            "text",
        ).forEach { key ->
            if (!envelope.has(key)) return@forEach
            val value = envelope.opt(key)
            // value/text 是凭据或响应体，不能被 240 截断；其余展示字段才按 240 收敛。
            val limit = when (key) {
                "value" -> 4_096
                "text" -> MAX_SITE_BYTES
                else -> 240
            }
            minimal.put(key, if (value is String) value.take(limit) else value)
        }
        minimal.put("payload_truncated", true)
        return minimal.toString()
    }

    private fun safePrefixEnd(value: String, requestedEnd: Int): Int {
        var end = requestedEnd.coerceIn(0, value.length)
        if (
            end in 1 until value.length &&
            Character.isHighSurrogate(value[end - 1]) &&
            Character.isLowSurrogate(value[end])
        ) {
            end--
        }
        return end
    }
}
