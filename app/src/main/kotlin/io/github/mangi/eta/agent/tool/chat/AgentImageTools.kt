package io.github.mangi.eta.agent.tool.chat

import android.content.Context
import android.net.Uri
import io.github.mangi.eta.agent.device.BoundedFileCopy
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.media.AgentImageCodec
import io.github.mangi.eta.agent.media.ModelImageBudget
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import org.json.JSONObject

/** 读取用户已明确指定的单张图片，流式采样并按当前渠道预算编码后作为临时视觉附件交给模型。 */
internal class AgentImageTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
    private val imageBudgetProvider: () -> ModelImageBudget = { ModelImageBudget.DEFAULT },
) {
    fun readImage(args: JSONObject): AgentModelClient.ToolResult {
        val source = args.getString("path").removePrefix("file://")
        val sourceKind = when {
            source.startsWith("content://") -> ImageSourceKind.ContentUri
            source.startsWith("/") && !source.contains('\u0000') -> ImageSourceKind.File
            else -> return sensitive(error("IMAGE_PATH_DENIED", "图片路径必须是绝对路径、file URI 或已授权的 content URI"))
        }
        val budget = imageBudgetProvider()

        // 应用可直接读取的本地图片零拷贝流式解码，不落地额外副本、不设原图体积上限。
        if (sourceKind == ImageSourceKind.File) {
            val directFile = File(source)
            if (directFile.isFile && directFile.canRead()) {
                val image = AgentImageCodec.fromToolFile(
                    file = directFile,
                    source = "tool_read_image",
                    budget = budget,
                ) ?: return sensitive(error("IMAGE_UNSUPPORTED", "文件不是可识别的图片"))
                return successResult(source, image)
            }
        }

        val cacheDir = imageCacheDirectory()
        val temporaryFile = runCatching {
            File.createTempFile("eta-read-image-", ".img", cacheDir)
        }.getOrElse {
            return sensitive(error("IMAGE_TEMPORARY_FILE_FAILED", "无法创建图片临时文件"))
        }
        return try {
            val staged = copyAsApp(source, sourceKind, temporaryFile, cacheDir)
            if (!staged) {
                if (!rootAvailable()) {
                    return sensitive(error("IMAGE_ACCESS_DENIED", "Eta 无法读取此图片；请先通过文件选择器导入或授予读取权限"))
                }
                val copyAllowance = BoundedFileCopy.availableWriteAllowance(cacheDir)
                if (copyAllowance != null && copyAllowance <= 0L) {
                    return sensitive(error("IMAGE_INSUFFICIENT_STORAGE", "设备可用存储空间不足，无法暂存图片"))
                }
                val copyResult = root.execute(
                    imageCopyCommand(source, sourceKind, temporaryFile, copyAllowance),
                    timeoutMillis = READ_TIMEOUT_MS,
                    maxOutputBytes = 8 * 1024,
                )
                if (!copyResult.ok) return sensitive(copyFailure(copyResult))
            }
            val image = AgentImageCodec.fromToolFile(
                file = temporaryFile,
                source = "tool_read_image",
                budget = budget,
            ) ?: return sensitive(error("IMAGE_UNSUPPORTED", "文件不是可识别的图片"))
            successResult(source, image)
        } catch (_: BoundedFileCopy.InsufficientStorageException) {
            sensitive(error("IMAGE_INSUFFICIENT_STORAGE", "设备可用存储空间不足，无法暂存图片"))
        } finally {
            temporaryFile.delete()
        }
    }

    private fun successResult(
        source: String,
        image: AgentModelClient.ModelImage,
    ): AgentModelClient.ToolResult = sensitive(
        content = JSONObject()
            .put("ok", true)
            .put("tool", "read_image")
            .put("path", source)
            .put("image_attached", true)
            .toString(),
        images = listOf(image),
    ).let { result ->
        // 顺手给会话留一份可显示的副本：模型看图走 images，用户看图走 command 卡片。
        // 原图可读就直接用原图（不损失清晰度），否则退回模型看到的那份编码图。
        val display = displayCardFor(source) ?: persistForDisplay(image)
        if (display != null) result.copy(command = display) else result
    }

    /** 本地原图可读时直接引用原路径，省一次解码+写盘。 */
    private fun displayCardFor(source: String): String? {
        if (!source.startsWith("/")) return null
        val file = File(source)
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            io.github.mangi.eta.agent.site.SiteCardEnvelope.encode(
                "read_image",
                JSONObject()
                    .put("kind", "gallery")
                    .put("title", "查看图片")
                    .put("item", JSONObject().put("image", file.absolutePath)),
            )
        }.getOrNull()
    }

    /**
     * 把编码后的图写到 filesDir 下一份，供会话卡片显示。
     *
     * 只在 `reference` 是 data URI（即这张图确实被编码过）时才落盘；写失败就放弃显示，
     * 不影响模型看到图。文件名用时间戳，避免同名覆盖。
     */
    private fun persistForDisplay(image: AgentModelClient.ModelImage): String? {
        val reference = image.reference
        if (!reference.startsWith("data:", ignoreCase = true)) return null
        val base64 = reference.substringAfter("base64,", "")
        if (base64.isBlank()) return null
        return runCatching {
            val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            val directory = java.io.File(context.filesDir, "tool-images").apply { mkdirs() }
            val file = java.io.File(directory, "read_${System.currentTimeMillis()}.jpg")
            file.writeBytes(bytes)
            val card = JSONObject()
                .put("kind", "gallery")
                .put("title", "查看图片")
                .put(
                    "item",
                    JSONObject().put("image", file.absolutePath),
                )
            io.github.mangi.eta.agent.site.SiteCardEnvelope.encode("read_image", card)
        }.getOrElse { error ->
            io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("read_image_display_failed") {
                "read_image 落盘显示副本失败：${error.javaClass.simpleName}"
            }
            null
        }
    }

    private fun copyAsApp(
        source: String,
        sourceKind: ImageSourceKind,
        destination: File,
        cacheDir: File,
    ): Boolean = try {
        val input = when (sourceKind) {
            ImageSourceKind.File -> File(source).takeIf { it.isFile && it.canRead() }?.inputStream()
            ImageSourceKind.ContentUri -> context.contentResolver.openInputStream(Uri.parse(source))
        }
        if (input == null) {
            false
        } else {
            val declaredBytes = if (sourceKind == ImageSourceKind.File) File(source).length() else -1L
            input.use { sourceStream ->
                destination.outputStream().use { target ->
                    BoundedFileCopy.copyWithStorageReserve(
                        input = sourceStream,
                        output = target,
                        targetDirectory = cacheDir,
                        declaredBytes = declaredBytes,
                    )
                }
            }
            true
        }
    } catch (storage: BoundedFileCopy.InsufficientStorageException) {
        throw storage
    } catch (interrupted: InterruptedIOException) {
        throw interrupted
    } catch (_: SecurityException) {
        false
    } catch (_: IOException) {
        false
    }

    private fun imageCopyCommand(
        source: String,
        sourceKind: ImageSourceKind,
        destination: File,
        maxCopyBytes: Long?,
    ): String = when (sourceKind) {
        ImageSourceKind.File -> buildString {
            append("[ -f ").append(shellQuote(source)).append(" ] || exit 21; ")
            if (maxCopyBytes != null) {
                append("[ \"$(stat -c %s ").append(shellQuote(source)).append(")\" -le ")
                    .append(maxCopyBytes).append(" ] || exit 22; ")
            }
            append("cp ").append(shellQuote(source)).append(' ')
                .append(shellQuote(destination.absolutePath)).append(" || exit 23")
        }
        ImageSourceKind.ContentUri -> if (maxCopyBytes != null) {
            "content read --uri ${shellQuote(source)} 2>/dev/null | " +
                "head -c ${maxCopyBytes + 1L} > ${shellQuote(destination.absolutePath)} && " +
                "([ \"$(stat -c %s ${shellQuote(destination.absolutePath)})\" -le $maxCopyBytes ] || exit 22)"
        } else {
            "content read --uri ${shellQuote(source)} 2>/dev/null > ${shellQuote(destination.absolutePath)} || exit 23"
        }
    }

    private fun imageCacheDirectory(): File =
        context.externalCacheDir
            ?.takeIf { it.isDirectory || it.mkdirs() }
            ?: context.cacheDir

    private fun copyFailure(result: BoundedRootCommandExecutor.Result): String = when (result.exitCode) {
        21 -> error("IMAGE_SOURCE_UNAVAILABLE", "图片源文件不存在或当前不可读")
        22 -> error("IMAGE_INSUFFICIENT_STORAGE", "设备可用存储空间不足，无法暂存图片")
        23 -> error("IMAGE_STAGE_FAILED", "Root 无法将图片复制到 Eta 临时缓存")
        else -> error("IMAGE_UNAVAILABLE", "图片读取失败")
    }

    private fun error(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()

    private fun sensitive(
        content: String,
        images: List<AgentModelClient.ModelImage> = emptyList(),
    ) = AgentModelClient.ToolResult(content = content, images = images, sensitive = true)

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private enum class ImageSourceKind {
        File,
        ContentUri,
    }

    private companion object {
        const val READ_TIMEOUT_MS = 15_000L
    }
}
