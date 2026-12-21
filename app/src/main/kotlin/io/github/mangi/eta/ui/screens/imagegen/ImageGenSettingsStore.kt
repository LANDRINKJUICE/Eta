package io.github.mangi.eta.ui.screens.imagegen

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.GeneratedImageRecord
import io.github.mangi.eta.agent.imagegen.GeneratedImageStore
import io.github.mangi.eta.agent.imagegen.ImageGenClient
import io.github.mangi.eta.agent.imagegen.ImageGenException
import io.github.mangi.eta.agent.imagegen.ImageGenRequest
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.ImageGenAspectRatio
import io.github.mangi.eta.data.model.ImageGenBackend
import io.github.mangi.eta.data.model.ImageGenCredentials
import io.github.mangi.eta.data.model.ImageGenSettings
import io.github.mangi.eta.data.repository.ImageGenCredentialsUnavailable
import io.github.mangi.eta.data.repository.ImageGenSettingsRepository
import io.github.mangi.eta.data.repository.LinkedImageProviderOption
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ImageGenCache(
    val settings: ImageGenSettings,
    val credentials: ImageGenCredentials,
    val linkedProviders: Map<ImageGenBackend, List<LinkedImageProviderOption>>,
    val galleryCount: Int,
    val galleryBytes: Long,
)

internal class ImageGenSettingsStore(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var settings by mutableStateOf(ImageGenSettings())
        private set
    var credentials by mutableStateOf(ImageGenCredentials())
        private set
    var linkedProviders by mutableStateOf<Map<ImageGenBackend, List<LinkedImageProviderOption>>>(emptyMap())
        private set
    var loading by mutableStateOf(true)
        private set
    var saving by mutableStateOf(false)
        private set
    var testing by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var testPreviewRecord by mutableStateOf<GeneratedImageRecord?>(null)
        private set
    var galleryCount by mutableIntStateOf(0)
        private set
    var galleryBytes by mutableLongStateOf(0L)
        private set

    private var activeTestController: AgentRunController? = null
    private var activeTestJob: Job? = null

    init {
        val cached = lastCache
        if (cached != null) {
            settings = cached.settings
            credentials = cached.credentials
            linkedProviders = cached.linkedProviders
            galleryCount = cached.galleryCount
            galleryBytes = cached.galleryBytes
            loading = false
        }
        reloadFromDisk(silent = cached != null)
    }

    fun reload() = reloadFromDisk(silent = false)

    /** silent：已有缓存时在后台重读，不切回 loading，否则内容会被 spinner 换掉。 */
    private fun reloadFromDisk(silent: Boolean) {
        scope.launch {
            if (!silent) loading = true
            errorMessage = null
            var next: ImageGenCache? = null
            try {
                val diskSettings = ImageGenSettingsRepository.settings()
                val diskCredentials = try {
                    ImageGenSettingsRepository.credentials(context)
                } catch (_: ImageGenCredentialsUnavailable) {
                    errorMessage = context.getString(R.string.imagegen_error_decrypt_failed)
                    ImageGenCredentials()
                }
                val diskLinked = ImageGenBackend.entries.associateWith { backend ->
                    ImageGenSettingsRepository.availableLinkedProviders(backend)
                }
                settings = diskSettings
                credentials = diskCredentials
                linkedProviders = diskLinked
                next = ImageGenCache(
                    settings = diskSettings,
                    credentials = diskCredentials,
                    linkedProviders = diskLinked,
                    galleryCount = galleryCount,
                    galleryBytes = galleryBytes,
                )
                refreshGalleryStats()
            } finally {
                // 读盘中途失败时不覆盖上次的好缓存，下次进来仍然先有内容。
                next?.let(::publishCache)
                loading = false
            }
        }
    }

    fun refreshGalleryStats() {
        scope.launch {
            val (count, bytes) = withContext(Dispatchers.IO) {
                val list = GeneratedImageStore.listRecords(context)
                list.size to GeneratedImageStore.totalStorageBytes(context)
            }
            galleryCount = count
            galleryBytes = bytes
            synchronized(cacheLock) {
                lastCache = lastCache?.copy(galleryCount = count, galleryBytes = bytes)
            }
        }
    }

    private fun publishCache(next: ImageGenCache) {
        synchronized(cacheLock) { lastCache = next }
    }

    fun edit(next: ImageGenSettings) {
        settings = next
        statusMessage = null
        errorMessage = null
    }

    fun editCredentials(next: ImageGenCredentials) {
        credentials = next
        statusMessage = null
        errorMessage = null
    }

    fun cancelActiveTest() {
        activeTestController?.cancel()
        activeTestController = null
        activeTestJob?.cancel()
        activeTestJob = null
        testing = false
    }

    fun resolvedLinkedProvider(backend: ImageGenBackend): LinkedImageProviderOption? {
        val options = linkedProviders[backend].orEmpty()
        val standaloneKey = currentApiKey(backend).trim()
        if (standaloneKey.isNotEmpty()) return null
        val selectedId = currentLinkId(backend).trim()
        if (selectedId == ImageGenSettings.STANDALONE_LINK_ID) return null
        if (selectedId.isNotEmpty()) {
            return options.firstOrNull { it.id == selectedId }
        }
        return options.firstOrNull { it.hasApiKey }
    }

    fun currentLinkId(backend: ImageGenBackend): String = when (backend) {
        ImageGenBackend.GEMINI -> settings.gemini.linkedProviderId
        ImageGenBackend.OPENAI_COMPATIBLE -> settings.openAi.linkedProviderId
        ImageGenBackend.XAI -> settings.xai.linkedProviderId
        ImageGenBackend.DOUBAO -> settings.doubao.linkedProviderId
        ImageGenBackend.QWEN -> settings.qwen.linkedProviderId
        ImageGenBackend.SILICONFLOW -> settings.siliconFlow.linkedProviderId
    }

    fun currentApiKey(backend: ImageGenBackend): String = when (backend) {
        ImageGenBackend.GEMINI -> credentials.geminiApiKey
        ImageGenBackend.OPENAI_COMPATIBLE -> credentials.openAiApiKey
        ImageGenBackend.XAI -> credentials.xaiApiKey
        ImageGenBackend.DOUBAO -> credentials.doubaoApiKey
        ImageGenBackend.QWEN -> credentials.qwenApiKey
        ImageGenBackend.SILICONFLOW -> credentials.siliconFlowApiKey
    }

    fun save() {
        if (saving) return
        val draftSettings = settings
        val draftCredentials = credentials
        scope.launch {
            saving = true
            statusMessage = null
            errorMessage = null
            try {
                val resolved = ImageGenSettingsRepository.resolveRuntimeConfig(
                    context = context,
                    settingsOverride = draftSettings,
                    credentialsOverride = draftCredentials,
                )
                val normalizedSettings = draftSettings.copy(
                    defaultResolution = resolved.effectiveDefaultResolution,
                )
                if (draftSettings.enabled) {
                    if (resolved.apiKey.isBlank()) {
                        errorMessage = context.getString(R.string.imagegen_error_enable_requires_api_key)
                        return@launch
                    }
                    if (resolved.model.isBlank()) {
                        errorMessage = context.getString(R.string.imagegen_error_model_id_empty)
                        return@launch
                    }
                    ImageGenSettingsRepository.validateEndpointUrl(resolved.baseUrl)?.let { err ->
                        errorMessage = err
                        return@launch
                    }
                }
                ImageGenSettingsRepository.saveCredentials(context, draftCredentials)
                ImageGenSettingsRepository.save(normalizedSettings)
                settings = normalizedSettings
                // 保存成功后同步静态缓存：否则重进页面 init 先用旧 lastCache 画一帧再被 reload 纠正。
                publishCache(
                    ImageGenCache(
                        settings = normalizedSettings,
                        credentials = draftCredentials,
                        linkedProviders = linkedProviders,
                        galleryCount = galleryCount,
                        galleryBytes = galleryBytes,
                    ),
                )
                statusMessage = context.getString(
                    if (normalizedSettings.enabled) {
                        R.string.imagegen_status_saved_enabled
                    } else {
                        R.string.imagegen_status_saved
                    },
                )
            } catch (throwable: Throwable) {
                errorMessage = throwable.message ?: context.getString(R.string.imagegen_error_save_failed)
            } finally {
                saving = false
            }
        }
    }

    companion object {
        /** 每次进页面都新建 store；有上次内容就先画它，后台重读后替换，避免首帧空着再整页出现。 */
        private val cacheLock = Any()

        @Volatile
        private var lastCache: ImageGenCache? = null
    }

    fun testGenerate() {
        if (testing) return
        val draftSettings = settings.copy(enabled = true)
        val draftCredentials = credentials
        val controller = AgentRunController()
        activeTestController = controller
        activeTestJob = scope.launch {
            testing = true
            statusMessage = null
            errorMessage = null
            testPreviewRecord = null
            try {
                val resolved = ImageGenSettingsRepository.resolveRuntimeConfig(
                    context = context,
                    settingsOverride = draftSettings,
                    credentialsOverride = draftCredentials,
                )
                if (resolved.apiKey.isBlank()) {
                    errorMessage = context.getString(R.string.imagegen_error_test_requires_api_key)
                    return@launch
                }
                ImageGenSettingsRepository.validateEndpointUrl(resolved.baseUrl)?.let { err ->
                    errorMessage = err
                    return@launch
                }
                val record = withContext(Dispatchers.IO) {
                    val outputs = ImageGenClient.generate(
                        config = resolved,
                        request = ImageGenRequest(
                            prompt = "A cute minimal flat illustration of a happy orange cat wearing a blue scarf, clean white background",
                            aspectRatio = ImageGenAspectRatio.RATIO_1_1,
                            // 使用与聊天一致的有效默认分辨率，避免试画掩盖高分辨率配置不兼容问题。
                            resolution = resolved.effectiveDefaultResolution,
                            count = 1,
                        ),
                        runController = controller,
                    )
                    controller.throwIfCancelled()
                    val first = outputs.first()
                    GeneratedImageStore.saveGeneratedImage(
                        context = context,
                        bytes = first.bytes,
                        mimeType = first.mimeType,
                        prompt = context.getString(R.string.imagegen_test_saved_prompt),
                        model = resolved.model,
                        backend = resolved.backend.wireValue,
                    )
                }
                testPreviewRecord = record
                statusMessage = context.getString(R.string.imagegen_status_test_success, record.width, record.height)
                refreshGalleryStats()
            } catch (_: AgentRunCancelledException) {
                // 页面离开或主动取消时不报错。
            } catch (_: CancellationException) {
                controller.cancel()
            } catch (e: ImageGenException) {
                errorMessage = e.message
            } catch (throwable: Throwable) {
                errorMessage = context.getString(
                    R.string.imagegen_error_test_failed,
                    throwable.javaClass.simpleName,
                )
            } finally {
                if (activeTestController === controller) {
                    activeTestController = null
                }
                testing = false
            }
        }
    }
}

@Composable
internal fun ImageGenBackend.displayName(): String = stringResource(
    when (this) {
        ImageGenBackend.GEMINI -> R.string.imagegen_backend_gemini
        ImageGenBackend.OPENAI_COMPATIBLE -> R.string.imagegen_backend_openai
        ImageGenBackend.XAI -> R.string.imagegen_backend_xai
        ImageGenBackend.DOUBAO -> R.string.imagegen_backend_doubao
        ImageGenBackend.QWEN -> R.string.imagegen_backend_qwen
        ImageGenBackend.SILICONFLOW -> R.string.imagegen_backend_siliconflow
    },
)

@Composable
internal fun ImageGenBackend.shortName(): String = stringResource(
    when (this) {
        ImageGenBackend.GEMINI -> R.string.imagegen_backend_short_gemini
        ImageGenBackend.OPENAI_COMPATIBLE -> R.string.imagegen_backend_short_openai
        ImageGenBackend.XAI -> R.string.imagegen_backend_short_xai
        ImageGenBackend.DOUBAO -> R.string.imagegen_backend_short_doubao
        ImageGenBackend.QWEN -> R.string.imagegen_backend_short_qwen
        ImageGenBackend.SILICONFLOW -> R.string.imagegen_backend_short_siliconflow
    },
)

internal fun formatImageStorageSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
