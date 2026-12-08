package io.github.mangi.eta.agent.site

import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 签名表达式：把"怎么算签名"写成一行可读的式子，而不是给每个站点往源码里加算法。
 *
 * 为什么要这个：站点签名千奇百怪（md5 拼接、sha256 打表、hmac…），
 * 如果每个都硬编码，就得每次发版。这里给一个足够表达常见配方的小语言：
 *
 * ```
 * md5(path + ts + nonce + method + apiKey)
 * sha256("salt=" + token + "&t=" + ts)
 * hmac_sha256(secret, path + query_string)
 * ```
 *
 * 语法（刻意保持很小，只做字符串拼接与哈希，不做控制流）：
 * - `+` 拼接；括号分组
 * - 函数：md5 / md5_upper / sha1 / sha256 / sha256_upper /
 *        hmac_md5 / hmac_sha1 / hmac_sha256 /
 *        base64 / hex / upper / lower / urlencode / substr / replace
 * - 变量：任意标识符，从调用方给的 vars 里取（path、ts、nonce、apiKey…）
 * - 字符串：单引号或双引号
 *
 * 真正的复杂混淆（a_bogus、x-s）用 `mode=page` 调站点自己的 JS，不走这里。
 */
internal object SignExpression {

    fun evaluate(expression: String, vars: Map<String, String>): String =
        Parser(expression, vars).parse()

    /** 表达式里出现的变量名；用于提前校验"少传了哪个"，避免算出来一串空。 */
    fun referencedNames(expression: String): Set<String> =
        Regex("[A-Za-z_][A-Za-z0-9_]*")
            .findAll(expression.replace(Regex("'[^']*'|\"[^\"]*\""), " "))
            .map { it.value }
            .filter { it !in FUNCTIONS }
            .toSet()

    val FUNCTIONS: Set<String> = setOf(
        "md5", "md5_upper", "sha1", "sha256", "sha256_upper",
        "hmac_md5", "hmac_sha1", "hmac_sha256",
        "base64", "hex", "upper", "lower", "urlencode", "substr", "replace",
    )

    private class Parser(private val src: String, private val vars: Map<String, String>) {
        private var pos = 0

        fun parse(): String {
            val value = expr()
            skipSpace()
            if (pos < src.length) fail("多余的内容「${src.substring(pos).take(20)}」")
            return value
        }

        private fun expr(): String {
            var value = unary()
            while (true) {
                skipSpace()
                if (pos < src.length && src[pos] == '+') {
                    pos++
                    value += unary()
                } else {
                    return value
                }
            }
        }

        private fun unary(): String {
            skipSpace()
            if (pos >= src.length) fail("表达式意外结束")
            val c = src[pos]
            if (c == '\'' || c == '"') return stringLiteral(c)
            if (c == '(') {
                pos++
                val inner = expr()
                skipSpace()
                if (pos >= src.length || src[pos] != ')') fail("缺少右括号")
                pos++
                return inner
            }
            if (c.isDigit()) return numberLiteral()
            if (c.isLetter() || c == '_') return identifierOrCall()
            fail("无法识别的字符「$c」")
        }

        private fun identifierOrCall(): String {
            val start = pos
            while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) pos++
            val name = src.substring(start, pos)
            skipSpace()
            if (pos < src.length && src[pos] == '(') {
                if (name !in FUNCTIONS) fail("不认识的函数「$name」")
                pos++
                val args = mutableListOf<String>()
                skipSpace()
                if (pos < src.length && src[pos] == ')') {
                    pos++
                } else {
                    while (true) {
                        args += expr()
                        skipSpace()
                        if (pos < src.length && src[pos] == ',') {
                            pos++
                            continue
                        }
                        if (pos < src.length && src[pos] == ')') {
                            pos++
                            break
                        }
                        fail("函数「$name」的参数列表不完整")
                    }
                }
                return call(name, args)
            }
            return vars[name] ?: ""
        }

        private fun stringLiteral(quote: Char): String {
            pos++ // 开引号
            val sb = StringBuilder()
            while (pos < src.length && src[pos] != quote) {
                if (src[pos] == '\\' && pos + 1 < src.length) {
                    pos++
                    sb.append(
                        when (src[pos]) {
                            'n' -> '\n'
                            't' -> '\t'
                            else -> src[pos]
                        },
                    )
                } else {
                    sb.append(src[pos])
                }
                pos++
            }
            if (pos >= src.length) fail("字符串没有闭合")
            pos++ // 闭引号
            return sb.toString()
        }

        private fun numberLiteral(): String {
            val start = pos
            while (pos < src.length && src[pos].isDigit()) pos++
            return src.substring(start, pos)
        }

        private fun skipSpace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun fail(message: String): Nothing =
            throw SiteOperationException("SIGN_EXPR_INVALID", "签名表达式有误：$message")
    }

    private fun call(name: String, args: List<String>): String = when (name) {
        "md5" -> digest("MD5", args.arg(0, name)).lowercase()
        "md5_upper" -> digest("MD5", args.arg(0, name)).uppercase()
        "sha1" -> digest("SHA-1", args.arg(0, name)).lowercase()
        "sha256" -> digest("SHA-256", args.arg(0, name)).lowercase()
        "sha256_upper" -> digest("SHA-256", args.arg(0, name)).uppercase()
        "hmac_md5" -> hmac("HmacMD5", args.arg(0, name), args.arg(1, name))
        "hmac_sha1" -> hmac("HmacSHA1", args.arg(0, name), args.arg(1, name))
        "hmac_sha256" -> hmac("HmacSHA256", args.arg(0, name), args.arg(1, name))
        "base64" -> java.util.Base64.getEncoder()
            .encodeToString(args.arg(0, name).toByteArray(Charsets.UTF_8))
        "hex" -> args.arg(0, name).toByteArray(Charsets.UTF_8)
            .joinToString("") { "%02x".format(it) }
        "upper" -> args.arg(0, name).uppercase()
        "lower" -> args.arg(0, name).lowercase()
        "urlencode" -> URLEncoder.encode(args.arg(0, name), "UTF-8")
        "substr" -> {
            val text = args.arg(0, name)
            val start = args.arg(1, name).toIntOrNull()
                ?: throw SiteOperationException("SIGN_EXPR_INVALID", "substr 的第二个参数要是数字")
            val length = args.arg(2, name).toIntOrNull()
                ?: throw SiteOperationException("SIGN_EXPR_INVALID", "substr 的第三个参数要是数字")
            text.substring(start.coerceIn(0, text.length))
                .take(length.coerceAtLeast(0))
        }
        "replace" -> args.arg(0, name).replace(args.arg(1, name), args.arg(2, name))
        else -> throw SiteOperationException("SIGN_EXPR_INVALID", "不认识的函数「$name」")
    }

    private fun List<String>.arg(index: Int, name: String): String =
        getOrNull(index) ?: throw SiteOperationException(
            "SIGN_EXPR_INVALID",
            "函数「$name」缺少第 ${index + 1} 个参数",
        )

    private fun digest(algorithm: String, source: String): String =
        MessageDigest.getInstance(algorithm)
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun hmac(algorithm: String, key: String, source: String): String {
        if (key.isEmpty()) {
            throw SiteOperationException("SIGN_SECRET_MISSING", "hmac 需要密钥，但传进来是空的")
        }
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), algorithm))
        return mac.doFinal(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
