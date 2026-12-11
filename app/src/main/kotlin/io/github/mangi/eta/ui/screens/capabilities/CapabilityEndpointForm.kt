package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.agent.web.ConfigurableWebBackends
import io.github.mangi.eta.agent.web.WebToolsConfigTools
import io.github.mangi.eta.agent.web.WebHttpTransport
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.model.WebHttpMethod
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import io.github.mangi.eta.data.repository.WebToolsCredentialsUnavailable
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 校验不过的原因按当前语言在界面层解析；校验函数本身不碰 Context，只带 string key 与实参。 */
internal class CapabilityEndpointInvalid(
    @StringRes val messageRes: Int,
    val args: List<Any> = emptyList(),
    /** 下层解析器的原始原因：只说"格式无效"没告诉用户错在哪一行。 */
    val detail: String? = null,
) : IllegalArgumentException(detail ?: "invalid capability endpoint: $messageRes")

// 与模型工具共用同一组上限：各抄一份迟早漂移，界面存得下、模型改不动。
private const val MAX_URL_CHARS = 8_192
private const val MAX_TEMPLATE_CHARS = WebToolsConfigTools.MAX_TEMPLATE_CHARS
private const val MAX_KEY_CHARS = WebToolsConfigTools.MAX_KEY_CHARS
private const val MAX_FIELD_NAME_CHARS = WebToolsConfigTools.MAX_FIELD_NAME_CHARS

/**
 * 名称就是列表里那一行的标题：太长会被省略号吃掉，也没法在提示里念出来。
 *
 * 取 64 与模型工具（WebToolsConfigTools.MAX_NAME_CHARS）一致：界面放行、工具拒收的配置，
 * 一旦被工具改写就报错，用户只能理解为"保存坏了"。
 */
private const val MAX_ENDPOINT_NAME_CHARS = WebToolsConfigTools.MAX_NAME_CHARS

/** 异常链最多顺着看几层：只为取一句能读的 message，再深就只是坏数据了。 */
private const val MAX_CAUSE_DEPTH = 8

/**
 * 数据层按这个字符串归档接口（`CustomEndpoint.capability`）。
 *
 * 值取 SiteCapabilities 的常量：名字写错的话，这一页读到的是一份没人用的接口。
 */
internal val CapabilityKind.dataCapabilityName: String
    get() = when (this) {
        CapabilityKind.Search -> SiteCapabilities.WEB_SEARCH
        CapabilityKind.Read -> SiteCapabilities.FETCH_URL
        CapabilityKind.Image -> SiteCapabilities.SEARCH_IMAGES
    }

/**
 * 「测试连接」被拦下的原因。
 *
 * 探针打的是磁盘上生效的那份：三种情况测出来都不是页面里这份，得分开告诉用户差在哪。
 */
internal enum class EndpointDraftTestBlock {
    /** 新建还没落盘：磁盘上没有这份。 */
    Unsaved,

    /** 有未保存修改：测到的是磁盘上的旧值。 */
    Dirty,

    /** 编辑的不是生效那份：运行时会走生效的那份。 */
    NotActive,
}

/**
 * 新建接口的初始值：除能力与请求方式外全部留空。
 *
 * 留空表示"用该能力的默认值"（数据层按 CustomWeb*Config 的默认值补齐），
 * 所以这里不抄默认值：抄一份就会两处漂移，改了一处另一处还是旧的。
 */
private fun newCustomEndpoint(capability: CapabilityKind): CustomEndpoint = CustomEndpoint(
    capability = capability.dataCapabilityName,
    // 搜图接口默认 GET：POST 在只想换一个图源时反而要手改。
    method = if (capability == CapabilityKind.Image) WebHttpMethod.GET else WebHttpMethod.POST,
)

/** 立即生效的写盘结果：接口状态与密钥一起回传，界面只认这一份。 */
private class EndpointSaveResult(
    val settings: WebToolsSettings,
    val credentials: WebToolsCredentials,
    val endpoint: CustomEndpoint,
    val apiKey: String,
)

private class EndpointDeleteResult(
    val settings: WebToolsSettings,
    /** 密钥清理失败时为 null：本地凭据没有落盘，不能拿一份没写下去的值覆盖界面状态。 */
    val credentials: WebToolsCredentials?,
    /** 非空 = 接口已经删掉、密钥没清干净；这是"删了一半"，不是"删除失败"。 */
    val keyFailure: String?,
)

/**
 * 设置已经落盘、密钥没写进去。
 *
 * 必须把落盘结果与已生成的 id 一起带出去：界面把 id 补回草稿，用户再点保存才是"改这一份"；
 * 补不回去就会走新建分支，磁盘上多出一份一模一样的接口。
 */
private class EndpointKeyWriteFailed(
    val endpoint: CustomEndpoint,
    val settings: WebToolsSettings,
    reason: String,
) : Exception(reason)

/**
 * 详情页里 DeepSeek / 自定义接口的读写。
 *
 * 一份接口一屏：进来时锁定 [initialEndpointId] 那一份（null = 新建），保存、测试、删除都只对它。
 * 列表页不再持有草稿，所以这里没有切行、没有"设为生效"——生效与否由列表页点行决定。
 */
internal class CapabilityEndpointFormState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
    /** 详情页要编辑的那一份；null 表示新建。 */
    private val initialEndpointId: String? = null,
    /** 表单一动，上一次测试连接的结果就作废。 */
    private val onEdited: () -> Unit = {},
) {
    var settings by mutableStateOf(WebToolsSettings())
        private set
    var credentials by mutableStateOf(WebToolsCredentials())
        private set
    /** 读盘失败时保持 false：表单不显示、保存按钮不出现，避免拿默认值把磁盘上的真配置盖掉。 */
    var loaded by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var messageIsError by mutableStateOf(false)
        private set
    /** 读盘失败的可见提示（设置读不到 / 凭据解不开）；成功重读后清空。 */
    var readFailure by mutableStateOf<String?>(null)
        private set
    /** 有未保存修改时磁盘配置在别处变了：保留草稿并提示，保存会覆盖磁盘上的新值。 */
    var conflict by mutableStateOf<String?>(null)
        private set

    /** 正在编辑的那份接口；id 为空表示还没保存的新接口。 */
    var draft by mutableStateOf(newCustomEndpoint(capability))
        private set

    /** 草稿里的密钥单独存：新建时还没有 id，塞不进 endpointApiKeys。 */
    var draftApiKey by mutableStateOf("")
        private set

    var deleteConfirmVisible by mutableStateOf(false)
        private set

    /** 删除只成功了一半时的结论：接口没了、密钥还在。界面把它当独立结果提示，然后回列表。 */
    var deletePartialNotice by mutableStateOf<String?>(null)
        private set

    /** 草稿上一次与磁盘对齐时的样子；与它不同就是有未保存修改。 */
    // 必须是 Compose state：它们参与 hasUnsavedChanges 的判定，普通 var 改了不会触发重组，
    // 返回拦截就会停在旧值（顶栏能走、侧滑却弹"未保存"）。
    private var endpointBaseline by mutableStateOf(draft)
    private var apiKeyBaseline by mutableStateOf("")

    /** 磁盘上这几段与凭据的最后一次读数。 */
    /** 模型提供商里是否配了 DeepSeek 密钥：留空会复用它，界面要讲清楚。 */
    var providerDeepSeekAvailable by mutableStateOf(false)
        private set

    private var savedSettings by mutableStateOf(WebToolsSettings())
    private var savedCredentials by mutableStateOf(WebToolsCredentials())

    /** 读盘与写盘共用一把锁：重读不能插在保存中间，否则草稿会被保存前的磁盘值盖回去。 */
    private val diskLock = Mutex()

    private val endpoints: List<CustomEndpoint>
        get() = WebToolsSettingsRepository.endpointsFor(settings, capability.dataCapabilityName)

    /** 磁盘上真的在生效的那份：详情页据此判断"测的是不是这一份"。 */
    val activeEndpointId: String
        get() = WebToolsSettingsRepository.activeEndpoint(settings, capability.dataCapabilityName)?.id.orEmpty()

    /** 有未保存的接口修改。 */
    val hasEndpointDraftChanges: Boolean
        get() = draft != endpointBaseline || draftApiKey != apiKeyBaseline

    /** 「测试连接」拦下的原因；null 表示页面里这份与磁盘上的生效配置一致，可以测。 */
    val draftTestBlock: EndpointDraftTestBlock?
        get() = when {
            draft.id.isEmpty() -> EndpointDraftTestBlock.Unsaved
            hasEndpointDraftChanges -> EndpointDraftTestBlock.Dirty
            draft.id != activeEndpointId -> EndpointDraftTestBlock.NotActive
            else -> null
        }

    val canDelete: Boolean
        get() = draft.id.isNotEmpty()

    val hasUnsavedChanges: Boolean
        get() = hasEndpointDraftChanges ||
            !settings.sameEndpointsAs(savedSettings) ||
            credentials != savedCredentials

    /**
     * 删除确认里的话。
     *
     * 名字走列表同一套 displayName：没起名时原始 name 是空串，对话框会变成「删除「」？」。
     * 删的正好是生效那份还要说清谁接上，否则用户以为这个能力会跟着断掉。
     */
    val deleteConfirmMessage: String
        get() {
            val name = WebToolsSettingsRepository.endpointName(draft)
            if (draft.id != activeEndpointId) {
                return context.getString(R.string.capability_endpoint_delete_confirm_message, name)
            }
            val next = endpoints.firstOrNull { it.id != draft.id }
                ?: return context.getString(
                    R.string.capability_endpoint_delete_confirm_active_builtin_message,
                    name,
                )
            return context.getString(
                R.string.capability_endpoint_delete_confirm_active_message,
                name,
                WebToolsSettingsRepository.endpointName(next),
            )
        }

    init {
        reload()
    }

    /** 回到前台时重读磁盘；有未保存编辑时只更新外部值，保留草稿。 */
    fun refresh() = reload()

    private fun reload() {
        scope.launch {
            diskLock.withLock { readDisk() }
        }
    }

    private suspend fun readDisk() {
        try {
            val diskSettings = WebToolsSettingsRepository.settings()
            // 提供商里有没有 DeepSeek 密钥：清空本页密钥后运行时会复用它，页面必须说明。
            providerDeepSeekAvailable = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
            val diskCredentials = try {
                WebToolsSettingsRepository.credentials(context)
            } catch (_: WebToolsCredentialsUnavailable) {
                // 密钥解不开时不能让页面卡在加载态：给空表单 + 可见提示，让用户重填后保存。
                readFailure = context.getString(R.string.web_tools_credentials_lost)
                null
            }
            if (hasUnsavedChanges) {
                // 草稿优先：磁盘在别处被改过就明说，别让保存时悄悄覆盖。
                val changedElsewhere = !diskSettings.sameEndpointsAs(savedSettings) ||
                    (diskCredentials ?: WebToolsCredentials()) != savedCredentials
                if (changedElsewhere) conflict = context.getString(R.string.capability_form_conflict)
            } else {
                settings = diskSettings
                credentials = diskCredentials ?: WebToolsCredentials()
                savedSettings = diskSettings
                savedCredentials = credentials
                conflict = null
                if (diskCredentials != null) readFailure = null
                if (!loaded) {
                    // 详情页只编辑进来时选定的那一份；找不到就按新建处理，不悄悄换成生效的那份。
                    val target = endpoints.firstOrNull { it.id == initialEndpointId }
                    if (target != null) {
                        applyDraft(target)
                    } else {
                        applyDraft(newCustomEndpoint(capability))
                        if (initialEndpointId != null) {
                            message = context.getString(R.string.capability_endpoint_missing)
                            messageIsError = true
                        }
                    }
                } else if (shouldFollowDisk() && endpoints.none { it.id == draft.id }) {
                    // 正在编辑的这份已被别处删掉：换成生效那份，不能让表单指向空处。
                    applyDraft(activeOrFirstEndpoint())
                }
            }
            loaded = true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            readFailure = context.getString(R.string.web_tools_load_failed)
        }
    }

    /**
     * 什么时候允许表单跟着磁盘走。
     *
     * 正在写盘时读磁盘会拿到写之前的值，表单会被拉回去；正在新建时那份草稿还没有 id，
     * 回前台重读不能把它换成别的接口——用户会以为自己刚敲的内容没了。
     */
    private fun shouldFollowDisk(): Boolean =
        !saving && (draft.id.isNotEmpty() || !loaded)

    private fun activeOrFirstEndpoint(): CustomEndpoint =
        WebToolsSettingsRepository.activeEndpoint(settings, capability.dataCapabilityName)
            ?: endpoints.firstOrNull()
            ?: newCustomEndpoint(capability)

    private fun applyDraft(endpoint: CustomEndpoint) {
        draft = endpoint
        endpointBaseline = endpoint
        // 只取这份接口自己的密钥：数据层读盘时已把老字段的密钥挂到老端点 id 上，这里再回落一次，
        // 清空密钥后界面就还会显示旧的那把，用户以为没清掉。新建的草稿还没 id，按"清空"处理。
        draftApiKey = if (endpoint.id.isEmpty()) {
            ""
        } else {
            WebToolsSettingsRepository.endpointApiKey(credentials, endpoint)
        }
        apiKeyBaseline = draftApiKey
    }

    fun edit(value: WebToolsSettings) {
        settings = value
        message = null
        onEdited()
    }

    fun editCredentials(value: WebToolsCredentials) {
        credentials = value
        message = null
        onEdited()
    }

    fun editEndpoint(transform: (CustomEndpoint) -> CustomEndpoint) {
        draft = transform(draft)
        message = null
        onEdited()
    }

    fun editEndpointApiKey(value: String) {
        draftApiKey = value
        message = null
        onEdited()
    }

    fun requestDelete() {
        if (draft.id.isEmpty()) return
        deleteConfirmVisible = true
    }

    fun cancelDelete() {
        deleteConfirmVisible = false
    }

    fun dismissDeletePartialNotice() {
        deletePartialNotice = null
    }

    /** 保存当前这份：有 id 就更新，没有就新建并立刻设为生效。 */
    fun saveEndpoint(onSaved: () -> Unit) {
        if (!loaded || saving) return
        val endpoint = draft.copy(name = draft.name.trim(), url = draft.url.trim())
        val apiKey = draftApiKey.trim()
        // 保存前先记快照：拿 trim 后的 endpoint 比，会把"名字/地址带首尾空格"误判成
        // "保存期间又改了草稿"，于是基线不更新、永远显示未保存。
        val draftSnapshot = draft
        val keySnapshot = draftApiKey
        saving = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    diskLock.withLock { persistEndpoint(endpoint, apiKey) }
                }
                savedSettings = result.settings
                savedCredentials = result.credentials
                settings = settings.withEndpointStateOf(result.settings)
                credentials = result.credentials
                // 保存期间又改了草稿：保留用户的新输入，但把 id 补上，否则下次保存会再建一份。
                // 密钥输入也算：只比对 CustomEndpoint 会让刚敲进去的 key 被打回旧值，还照样报"已保存"。
                val typedDuringSave = draft != draftSnapshot || draftApiKey != keySnapshot
                draft = if (typedDuringSave) draft.copy(id = result.endpoint.id) else result.endpoint
                endpointBaseline = result.endpoint
                if (!typedDuringSave) {
                    draftApiKey = result.apiKey
                    apiKeyBaseline = result.apiKey
                }
                conflict = null
                readFailure = null
                message = context.getString(
                    if (typedDuringSave) R.string.speech_saved_with_pending else R.string.speech_saved,
                )
                messageIsError = false
                onSaved()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (error is EndpointKeyWriteFailed) {
                    // 接口已经在盘上：先把 id 与落盘结果对齐，再报"密钥没写进去"。
                    // 不对齐的话，用户按提示再点一次保存就会走新建分支，磁盘上多出一份同名接口。
                    savedSettings = error.settings
                    settings = settings.withEndpointStateOf(error.settings)
                    draft = draft.copy(id = error.endpoint.id)
                    endpointBaseline = error.endpoint
                    // 密钥没写进去时基线保持旧值：让"未保存"提示如实反映还差一次保存，
                    // 否则用户以为已经完事，返回时又被拦一次。
                    apiKeyBaseline = WebToolsSettingsRepository.endpointApiKey(credentials, error.endpoint)
                    conflict = null
                    message = context.getString(
                        R.string.capability_endpoint_saved_key_failed,
                        error.message.orEmpty(),
                    )
                } else {
                    message = context.getString(R.string.speech_save_failed, describeInvalid(error))
                }
                messageIsError = true
            } finally {
                saving = false
            }
        }
    }

    fun saveDeepSeek(onSaved: () -> Unit) {
        if (!loaded || saving) return
        val draftSettings = settings
        val secrets = credentials
        saving = true
        scope.launch {
            try {
                val (written, writtenCredentials) = withContext(Dispatchers.IO) {
                    diskLock.withLock {
                        validateDeepSeekEndpoint(
                            capability = capability,
                            baseUrl = draftSettings.deepSeek.baseUrl,
                        )
                        // 先设置后凭据：设置写不进去时不要留下一个只在凭据里存在的密钥。
                        val writtenSettings = WebToolsSettingsRepository.updateSettings { disk ->
                            disk.copy(deepSeek = draftSettings.deepSeek)
                        }
                        // 只写这一个字段：整份凭据覆盖会抹掉别的接口刚存下的密钥。
                        val writtenSecrets = WebToolsSettingsRepository.updateCredentials(context) { current ->
                            current.copy(deepSeekApiKey = secrets.deepSeekApiKey)
                        }
                        writtenSettings to writtenSecrets
                    }
                }
                savedSettings = written
                savedCredentials = writtenCredentials
                // 不同步 settings 的话，下面的 hasUnsavedChanges 会一直为真。
                settings = settings.withEndpointStateOf(written)
                // 保存期间又改了密钥：保留用户的新输入，别把刚敲的字打回旧值，也别再报"已保存"。
                val typedDuringSave = credentials.deepSeekApiKey != secrets.deepSeekApiKey
                if (!typedDuringSave) credentials = writtenCredentials
                conflict = null
                readFailure = null
                message = context.getString(
                    if (typedDuringSave || settings !== draftSettings) {
                        R.string.speech_saved_with_pending
                    } else {
                        R.string.speech_saved
                    },
                )
                messageIsError = false
                onSaved()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message = context.getString(R.string.speech_save_failed, describeInvalid(error))
                messageIsError = true
            } finally {
                saving = false
            }
        }
    }

    /** 删除当前这份；删完由调用方离开这一页——列表会在重读后自己收敛到剩余的接口。 */
    fun confirmDelete(onDeleted: () -> Unit) {
        if (!deleteConfirmVisible) return
        deleteConfirmVisible = false
        val target = draft
        if (target.id.isEmpty() || !loaded || saving) return
        saving = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    diskLock.withLock { persistDelete(target) }
                }
                savedSettings = result.settings
                settings = settings.withEndpointStateOf(result.settings)
                result.credentials?.let {
                    savedCredentials = it
                    credentials = it
                }
                // 删掉的是这一页正在编辑的那份：表单已经不对应任何落盘记录，留着等于让人继续改一份不存在的接口。
                draft = newCustomEndpoint(capability)
                endpointBaseline = draft
                draftApiKey = ""
                apiKeyBaseline = ""
                messageIsError = false
                message = null
                val keyFailure = result.keyFailure
                if (keyFailure == null) {
                    onDeleted()
                } else {
                    // 接口已经没了、密钥还在：结论要单独说，页面也得回列表——数据已经不是这一页手里的样子。
                    deletePartialNotice = context.getString(
                        R.string.capability_endpoint_deleted_key_failed,
                        keyFailure,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message = context.getString(
                    R.string.capability_endpoint_delete_failed,
                    describeFailure(error),
                )
                messageIsError = true
            } finally {
                saving = false
            }
        }
    }

    private suspend fun persistEndpoint(endpoint: CustomEndpoint, apiKey: String): EndpointSaveResult {
        val capabilityName = capability.dataCapabilityName
        // 走事务式读改写：页面手里的 settings 可能比磁盘旧，整表覆盖会抹掉别处刚写进来的接口。
        var resolved: CustomEndpoint? = null
        val written = WebToolsSettingsRepository.updateSettings { disk ->
            val existing = WebToolsSettingsRepository.endpointsFor(disk, capabilityName)
            // 在事务里校验：重名只能按磁盘此刻的清单判，页面手里那份可能已经被别处改过。
            validateCustomEndpoint(capability, endpoint, apiKey, existing)
            val known = existing.map { it.id }.toSet()
            var next = WebToolsSettingsRepository.upsertEndpoint(disk, endpoint)
            val stored = WebToolsSettingsRepository.endpointsFor(next, capabilityName)
            // id 由数据层生成：新建时只能按"落盘后多出来的那一份"认领回来，否则界面拿不到它的 id。
            val saved = stored.firstOrNull { it.id.isNotEmpty() && it.id == endpoint.id }
                ?: stored.firstOrNull { it.id.isNotEmpty() && it.id !in known }
                ?: throw IllegalStateException("upsertEndpoint 没有返回保存后的接口：id=${endpoint.id}")
            resolved = saved
            if (endpoint.id.isEmpty()) {
                // 新建即生效：点「新建」就是为了换到这一份。
                next = WebToolsSettingsRepository.selectEndpoint(next, capabilityName, saved.id)
            }
            next
        }
        val savedEndpoint = resolved
            ?: throw IllegalStateException("保存后的接口没有认领回来：id=${endpoint.id}")
        // 密钥按 id 交给数据层写：legacy 端点要连老字段一起写，自己改 map 会留下清不掉的那份。
        val writtenCredentials = try {
            WebToolsSettingsRepository.updateCredentials(context) { current ->
                WebToolsSettingsRepository.withEndpointApiKey(current, savedEndpoint.id, capabilityName, apiKey)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 设置已经写入：把落盘结果与 id 一起带出去，否则界面重试会再建一份。
            throw EndpointKeyWriteFailed(savedEndpoint, written, describeFailure(error))
        }
        return EndpointSaveResult(written, writtenCredentials, savedEndpoint, apiKey)
    }

    private suspend fun persistDelete(target: CustomEndpoint): EndpointDeleteResult {
        val capabilityName = capability.dataCapabilityName
        // 删的正好是生效那份、以及一份不剩时退回内置，都由 deleteEndpoint 自己收敛。
        val written = WebToolsSettingsRepository.updateSettings { disk ->
            WebToolsSettingsRepository.deleteEndpoint(disk, capabilityName, target.id)
        }
        // 设置已经落盘：从这一行起接口就算删掉了。密钥清不掉只能算"没清干净"——
        // 报成"删除失败"会把用户推去重试一次已经不存在的删除（仓库侧会抛 WebToolsEndpointNotFound，重试会看到明确报错，只会一直报错）。
        val writtenCredentials = try {
            // 清空同样按 id 走数据层：legacy 端点的密钥在老字段里，自己减 map 只清掉一半。
            WebToolsSettingsRepository.updateCredentials(context) { current ->
                WebToolsSettingsRepository.withEndpointApiKey(current, target.id, capabilityName, "")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return EndpointDeleteResult(written, credentials = null, keyFailure = describeFailure(error))
        }
        return EndpointDeleteResult(written, writtenCredentials, keyFailure = null)
    }

    private fun describeInvalid(error: Throwable): String {
        val problem = error as? CapabilityEndpointInvalid
            ?: return describeFailure(error)
        val text = context.getString(problem.messageRes, *problem.args.toTypedArray())
        return if (problem.detail.isNullOrBlank()) text else "$text: ${problem.detail}"
    }
}

/**
 * 下层失败的诊断串。
 *
 * 只回 message：Release 混淆后 javaClass.simpleName 会变成 v57 这类名字，念给用户等于没说。
 * 包装异常常常自己没有 message，所以顺着 cause 找第一句能读的；类名只进日志。
 */
private fun describeFailure(error: Throwable): String {
    // 顺着 cause 找第一句能读的；层数设上限，坏掉的异常链不至于把界面卡在死循环里。
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        current.message?.takeIf { it.isNotBlank() }?.let { return it }
        current = current.cause
        depth++
    }
    AndroidAgentLogger.warn("capability_endpoint_failure_without_message: ${error.javaClass.name}")
    return ""
}

/** 该页会落盘的字段：任何一项不同都算有未保存修改。 */
private fun WebToolsSettings.sameEndpointsAs(other: WebToolsSettings): Boolean =
    // 后端也是本页能改的状态：漏比较会让"别处切过后端"在本页判成干净。
    searchBackend == other.searchBackend &&
        fetchBackend == other.fetchBackend &&
        imageBackend == other.imageBackend &&
        deepSeek == other.deepSeek &&
        customSearch == other.customSearch &&
        customFetch == other.customFetch &&
        customImage == other.customImage &&
        endpoints == other.endpoints &&
        searchEndpointId == other.searchEndpointId &&
        fetchEndpointId == other.fetchEndpointId &&
        imageEndpointId == other.imageEndpointId

/**
 * 本页能编辑的状态整段取自磁盘结果。
 *
 * 写盘成功后用它把本地状态对齐到磁盘真相；保存飞行中用户又改的内容靠
 * [CapabilityEndpointFormState.hasEndpointDraftChanges] 继续标脏，不会被这里抹掉。
 */
private fun WebToolsSettings.withEndpointStateOf(other: WebToolsSettings): WebToolsSettings = copy(
    // deepSeek 也必须跟上：漏了它，DeepSeek 页保存后 settings 与 savedSettings 永远不相等，
    // 返回时就一直弹"有未保存的修改"。
    deepSeek = other.deepSeek,
    searchBackend = other.searchBackend,
    fetchBackend = other.fetchBackend,
    imageBackend = other.imageBackend,
    endpoints = other.endpoints,
    searchEndpointId = other.searchEndpointId,
    fetchEndpointId = other.fetchEndpointId,
    imageEndpointId = other.imageEndpointId,
    customSearch = other.customSearch,
    customFetch = other.customFetch,
    customImage = other.customImage,
)

/**
 * 与运行时同一套判定：地址按占位符代入探针值后再校验，请求头走引擎自己的解析器。
 *
 * [existing] 是该能力已保存的其它接口，重名判定只信这份清单：同一个能力存两份同名接口时，
 * 列表里就是两行一模一样的字，用户分不出谁是谁（模型工具那边也拒收显式重名）。
 */
internal fun validateCustomEndpoint(
    capability: CapabilityKind,
    endpoint: CustomEndpoint,
    apiKey: String,
    existing: List<CustomEndpoint>,
) {
    val rawUrl = endpoint.url.trim()
    checkCustomText(endpoint, apiKey, endpointFields(capability, endpoint))
    if (rawUrl.isEmpty()) {
        throw CapabilityEndpointInvalid(
            when (capability) {
                CapabilityKind.Search -> R.string.ui_misc_web_custom_search_url_required
                CapabilityKind.Read -> R.string.ui_misc_web_custom_fetch_url_required
                CapabilityKind.Image -> R.string.ui_misc_web_custom_image_url_required
            },
        )
    }
    rejectUnknownPlaceholders(capability, "url", rawUrl, body = false)
    rejectUnknownPlaceholders(capability, "body_template", endpoint.bodyTemplate, body = true)
    // 先代入该能力真正会替换的占位符，剩下的（{{page}} / {{query_json}}）也必须换掉：
    // 留着花括号会让地址校验失败，界面于是拒掉一份运行时其实能用的配置。
    val probeUrl = PLACEHOLDER_REGEX.replace(
        when (capability) {
            CapabilityKind.Search, CapabilityKind.Image -> rawUrl
                .replace("{{query}}", "eta")
                .replace("{{raw_query}}", "eta")
                .replace("{{count}}", "5")
            CapabilityKind.Read -> rawUrl
                .replace("{{url}}", "https%3A%2F%2Fexample.com")
                .replace("{{raw_url}}", "https://example.com")
        },
        "eta",
    )
    runCatching { WebHttpTransport.validateUrl(probeUrl) }.getOrElse {
        throw CapabilityEndpointInvalid(
            when (capability) {
                CapabilityKind.Search -> R.string.ui_misc_web_custom_search_url_invalid
                CapabilityKind.Read -> R.string.ui_misc_web_custom_fetch_url_invalid
                CapabilityKind.Image -> R.string.ui_misc_web_custom_image_url_invalid
            },
        )
    }
    runCatching { ConfigurableWebBackends.parseCustomHeaders(endpoint.headersText, apiKey) }.getOrElse {
        throw CapabilityEndpointInvalid(
            when (capability) {
                CapabilityKind.Search -> R.string.ui_misc_web_custom_search_headers_invalid
                CapabilityKind.Read -> R.string.ui_misc_web_custom_fetch_headers_invalid
                CapabilityKind.Image -> R.string.ui_misc_web_custom_image_headers_invalid
            },
            detail = it.message,
        )
    }
    rejectDuplicateName(endpoint, existing)
}

/**
 * 同名接口在列表里显示成同一行字，用户没法区分；工具侧对显式重名也是直接拒收。
 *
 * 比的是列表上显示的名字（没起名时按地址 host 兜底）而不是原始 name：
 * 两行都被兜底成同一个名字，用户看到的就是重复项。
 */
private fun rejectDuplicateName(endpoint: CustomEndpoint, existing: List<CustomEndpoint>) {
    val name = WebToolsSettingsRepository.endpointName(endpoint.copy(name = endpoint.name.trim()))
    val clash = existing.any { saved ->
        saved.id != endpoint.id && WebToolsSettingsRepository.endpointName(saved) == name
    }
    if (!clash) return
    throw CapabilityEndpointInvalid(
        R.string.capability_error_endpoint_name_duplicate,
        args = listOf(name),
    )
}

/**
 * DeepSeek 只校验地址能解析成端点。
 *
 * 密钥不在这里拦：空密钥是合法的"清除"动作，清掉后这条后端就是未配置，运行时会明确报需要密钥；
 * 模型提供商里配了 DeepSeek 时运行时会自动复用那一把。以前这里拒绝空密钥，用户永远清不掉自己的 key。
 */
internal fun validateDeepSeekEndpoint(
    capability: CapabilityKind,
    baseUrl: String,
) {
    val tool = if (capability == CapabilityKind.Read) "fetch" else "search"
    runCatching {
        ConfigurableWebBackends.deepSeekEndpoint(baseUrl, tool)
    }.getOrElse {
        throw CapabilityEndpointInvalid(R.string.ui_misc_web_deepseek_url_invalid)
    }
}

/** 每种能力真正会读的字段：填了别的能力那几行，存下来也不会被解析。 */
private fun endpointFields(
    capability: CapabilityKind,
    endpoint: CustomEndpoint,
): List<Pair<String, String>> = when (capability) {
    CapabilityKind.Search -> listOf(
        "results_path" to endpoint.resultsPath,
        "title_field" to endpoint.titleField,
        "url_field" to endpoint.urlField,
        "snippet_field" to endpoint.snippetField,
    )
    CapabilityKind.Read -> listOf(
        "content_field" to endpoint.contentField,
        "title_field" to endpoint.titleField,
    )
    CapabilityKind.Image -> listOf(
        "results_path" to endpoint.resultsPath,
        "image_field" to endpoint.imageField,
        "thumb_field" to endpoint.thumbField,
        "page_field" to endpoint.pageField,
        "title_field" to endpoint.titleField,
    )
}

/** 字段名与文本长度按模型侧配置工具的 schema 拦一遍：同一份配置，UI 和工具不能有松有紧。 */
private fun checkCustomText(
    endpoint: CustomEndpoint,
    apiKey: String,
    fields: List<Pair<String, String>>,
) {
    checkTextLimit("name", endpoint.name, MAX_ENDPOINT_NAME_CHARS)
    checkTextLimit("url", endpoint.url, MAX_URL_CHARS)
    checkTextLimit("headers_text", endpoint.headersText, MAX_TEMPLATE_CHARS)
    checkTextLimit("body_template", endpoint.bodyTemplate, MAX_TEMPLATE_CHARS)
    checkTextLimit("api_key", apiKey, MAX_KEY_CHARS)
    // 原图与缩略图都留空时运行时会判 IMAGE_CONFIG_INVALID：界面先拦住，别让用户存进一份跑不起来的配置。
    if (endpoint.capability == SiteCapabilities.SEARCH_IMAGES &&
        endpoint.imageField.isBlank() && endpoint.thumbField.isBlank()
    ) {
        throw CapabilityEndpointInvalid(R.string.ui_misc_web_custom_image_field_required)
    }
    // 留空表示"用该能力的默认值"，只有真填了才校验能不能当 JSON 路径用。
    fields.forEach { (name, value) ->
        if (value.isNotBlank()) checkFieldName(name, value)
    }
}

private fun checkTextLimit(name: String, raw: String, max: Int) {
    if (raw.length > max) throw tooLong(name, max, raw.length)
}

/** 运行时的 JSON 路径按点分段：下标写法不会被解析，空白与控制字符也进不了键名。 */
private fun checkFieldName(name: String, raw: String) {
    val value = raw.trim()
    when {
        value.isEmpty() -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_empty,
            listOf(name),
        )
        value.length > MAX_FIELD_NAME_CHARS -> throw tooLong(name, MAX_FIELD_NAME_CHARS, value.length)
        '[' in value || ']' in value -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_subscript,
            listOf(name),
        )
        value.any { it.isWhitespace() || it.isISOControl() } -> throw CapabilityEndpointInvalid(
            R.string.ui_misc_web_field_name_whitespace,
            listOf(name),
        )
    }
}

private fun tooLong(name: String, max: Int, actual: Int) =
    CapabilityEndpointInvalid(R.string.ui_misc_web_text_too_long, listOf(name, max, actual))

/**
 * 运行时不会替换的占位符会原样发给接口，存进去就是死配置；
 * 这里按各能力 URL/body 实际渲染规则拦下，和模型工具的校验保持一致。
 */
private val URL_PLACEHOLDERS: Map<CapabilityKind, Set<String>> = mapOf(
    CapabilityKind.Search to setOf("query", "raw_query", "count"),
    CapabilityKind.Read to setOf("url", "raw_url"),
    CapabilityKind.Image to setOf("query", "raw_query", "query_json", "count", "page"),
)

private val BODY_PLACEHOLDERS: Map<CapabilityKind, Set<String>> = mapOf(
    CapabilityKind.Search to setOf("query", "query_json", "count"),
    CapabilityKind.Read to setOf("url", "url_json"),
    CapabilityKind.Image to setOf("query", "query_json", "count", "page"),
)

/**
 * 模板里的 {{…}}，与模型工具同一个正则（WebToolsConfigTools.PLACEHOLDER）。
 *
 * 必须比"字母数字下划线"宽：`{{foo bar}}`、`{{}}` 这类写法运行时同样不会被替换，
 * 窄正则直接看不见它们，校验就会放行一份"界面存进去、运行时原样发出去"的死配置。
 */
private val PLACEHOLDER_REGEX = Regex("""\{\{[^{}]*\}\}""")

/** 与工具同一把严格正则：`{{ query }}`、`{{查询}}` 这类写法运行时不会被替换，必须在这里就拦住。 */
private val PLACEHOLDER_STRICT = Regex("""\{\{([A-Za-z0-9_]+)\}\}""")

private fun rejectUnknownPlaceholders(
    kind: CapabilityKind,
    field: String,
    raw: String,
    body: Boolean,
) {
    val allowed = if (body) BODY_PLACEHOLDERS.getValue(kind) else URL_PLACEHOLDERS.getValue(kind)
    val names = mutableListOf<String>()
    val malformed = mutableListOf<String>()
    PLACEHOLDER_REGEX.findAll(raw).forEach { match ->
        val strict = PLACEHOLDER_STRICT.matchEntire(match.value)
        if (strict == null) malformed += match.value else names += strict.groupValues[1]
    }
    if (malformed.isNotEmpty()) {
        throw CapabilityEndpointInvalid(
            R.string.capability_error_unknown_placeholder,
            args = listOf(
                field,
                malformed.distinct().joinToString(", ") { "{{x}}" },
                allowed.joinToString(", ") { "{{$it}}" },
            ),
            detail = malformed.distinct().joinToString(", "),
        )
    }
    val unknown = names.filter { it !in allowed }.distinct()
    if (unknown.isEmpty()) return
    throw CapabilityEndpointInvalid(
        R.string.capability_error_unknown_placeholder,
        args = listOf(
            field,
            unknown.joinToString(", ") { "{{" + it + "}}" },
            allowed.joinToString(", ") { "{{" + it + "}}" },
        ),
    )
}
