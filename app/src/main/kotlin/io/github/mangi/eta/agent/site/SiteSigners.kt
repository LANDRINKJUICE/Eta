package io.github.mangi.eta.agent.site

import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 内置签名器：用配置描述怎么算，不用每个站点写代码。
 *
 * `sign` 的取值：
 * - 空：不签名；
 * - `page:<JS 表达式>`：交给页面自己的签名函数（见 SiteRequest）；
 * - 其它：本文件里的算法名，配合 `sign_source` 模板与 `sign_target` 决定往哪放。
 *
 * 算法只做"确定性哈希"，不碰网络；参数拼装由调用方按 [SignRule] 完成。
 */
internal object SiteSigners {
    /** 已知算法名：调用方按名字算，不会静默当作没签名。 */
    val knownNames: Set<String> = setOf(
        "md5", "md5_upper", "sha1", "sha256", "sha256_upper",
        "hmac_sha256", "hmac_sha1", "hmac_md5",
    )

    /**
     * 计算签名值。`secret` 只用于 hmac_* 系列；
     * 其它算法不需要 secret，传空即可。
     */
    fun sign(name: String, source: String, secret: String): String = when (name) {
        "md5" -> digest("MD5", source).lowercase()
        "md5_upper" -> digest("MD5", source).uppercase()
        "sha1" -> digest("SHA-1", source).lowercase()
        "sha256" -> digest("SHA-256", source).lowercase()
        "sha256_upper" -> digest("SHA-256", source).uppercase()
        "hmac_sha256" -> hmac("HmacSHA256", secret, source).lowercase()
        "hmac_sha1" -> hmac("HmacSHA1", secret, source).lowercase()
        "hmac_md5" -> hmac("HmacMD5", secret, source).lowercase()
        else -> throw SiteOperationException(
            "SIGNER_UNSUPPORTED",
            "不认识的签名算法「$name」；可用：${knownNames.joinToString("、")}，或写 page:<JS 表达式> 交给页面",
        )
    }

    /** URL 编码，签名用的 query 值默认按这个规则转义。 */
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun digest(algorithm: String, source: String): String =
        MessageDigest.getInstance(algorithm)
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    private fun hmac(algorithm: String, secret: String, source: String): String {
        if (secret.isEmpty()) {
            throw SiteOperationException("SIGN_SECRET_MISSING", "这个签名算法需要 secret，站点定义里没给")
        }
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), algorithm))
        return mac.doFinal(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}