package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.agent.web.ConfigurableWebBackends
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

/** 与模型侧配置工具的 schema 对齐；那边的常量是 private，这里只能同值重声明。 */
private const val MAX_URL_CHARS = 8_192
private const val MAX_TEMPLATE_CHARS = 16_000
private const val MAX_KEY_CHARS = 2_048
private const val MAX_FIELD_NAME_CHARS = 128

/** 名称就是列表里那一行的标题：太长会被省略号吃掉，也没法在提示里念出来。 */
private const val MAX_ENDPOINT_NAME_CHARS = 128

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
 * 有未保存的接口草稿时，用户点了「切到某份」「新建」或「返回」：先记下来等确认，不静默丢掉草稿。
 */
internal sealed interface PendingEndpointAction {
    data class Switch(val endpointId: String) : PendingEndpointAction

    data object Create : PendingEndpointAction

    /** 返回键或顶栏返回：同样是丢弃草稿，只是走的是"离开这一页"。 */
    data object Leave : PendingEndpointAction
}

/**
 * 「测试连接」被拦下的原因。
 *
 * 探针打的是磁盘上生效的那份：三种情况测出来都不是表单里这份，得分开告诉用户差在哪。
 */
internal enum class EndpointDraftTestBlock {
    /** 新建还没落盘：磁盘上没有这份。 */
    Unsaved,

    /** 有未保存修改：测到的是磁盘上的旧值。 */
    Dirty,

    /** 正在编辑另一份：运行时会走生效的那份。 */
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
    val credentials: WebToolsCredentials,
    val remaining: List<CustomEndpoint>,
)

private class DeepSeekSaveResult(
    val settings: WebToolsSettings,
    val credentials: WebToolsCredentials,
    val hasProviderKey: Boolean,
)

/**
 * 二级页里 DeepSeek / 自定义接口的读写。
 *
 * 自定义接口从「一份」变成「多份可命名保存 + 选一份生效」：列表与生效 id 走数据层，
 * 表单只编辑当前这一份草稿。点行只是载入表单，行尾「设为生效」才写盘，
 * 所以这条写盘路径和保存、删除共用一把锁。
 */
internal class CapabilityEndpointFormState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
    /** 表单一动，上一次测试连接的结果就作废。 */
    private val onEdited: () -> Unit = {},
    /** 生效接口被立刻改动后叫一声：来源快照要重读，否则页面还显示旧的生效状态。 */
    private val onEndpointCommitted: () -> Unit = {},
) {
    var settings by mutableStateOf(WebToolsSettings())
        private set
    var credentials by mutableStateOf(WebToolsCredentials())
        private set
    var hasProviderDeepSeekKey by mutableStateOf(false)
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

    /** 待确认的切换 / 新建 / 返回：有未保存修改时点下去不立刻执行。 */
    var pendingAction by mutableStateOf<PendingEndpointAction?>(null)
        private set
    var deleteConfirmVisible by mutableStateOf(false)
        private set

    /** 已点下去还没落盘的生效项：高亮立刻跟上，写盘结果回来再收敛。 */
    private var pendingActiveId by mutableStateOf<String?>(null)

    /** 连点不同行的写盘序号：只有最后一次点击的结果能改界面，先回来的旧结果整条丢掉。 */
    private var activateEpoch = 0

    /** 草稿上一次与磁盘对齐时的样子；与它不同就是有未保存修改。 */
    private var endpointBaseline = draft
    private var apiKeyBaseline = ""

    /** 磁盘上这几段与凭据的最后一次读数。 */
    private var savedSettings = WebToolsSettings()
    private var savedCredentials = WebToolsCredentials()

    /** 读盘与写盘共用一把锁：重读不能插在保存中间，否则草稿会被保存前的磁盘值盖回去。 */
    private val diskLock = Mutex()

    val endpoints: List<CustomEndpoint>
        get() = WebToolsSettingsRepository.endpointsFor(settings, capability.dataCapabilityName)

    /**
     * 列表里高亮哪一行：永远是磁盘上真的在生效的那份。
     *
     * 以前新建时返回空串，列表全不亮，而磁盘上旧接口还在生效——用户会以为没有接口在用。
     */
    val activeEndpointId: String
        get() = pendingActiveId
            ?: WebToolsSettingsRepository.activeEndpoint(settings, capability.dataCapabilityName)?.id.orEmpty()

    /** 正在编辑没落盘的那份：列表末尾要给它留一行，否则"正在新建"在列表上看不见。 */
    val isCreatingEndpoint: Boolean
        get() = draft.id.isEmpty()

    /** 草稿这份有没有在跑：不是它就意味着表单里的东西不影响运行时。 */
    val draftIsActive: Boolean
        get() = draft.id.isNotEmpty() && draft.id == activeEndpointId

    /** 有未保存的接口修改：切行 / 新建前必须先问，否则草稿会被静默覆盖。 */
    val hasEndpointDraftChanges: Boolean
        get() = draft != endpointBaseline || draftApiKey != apiKeyBaseline

    /** 「测试连接」拦下的原因；null 表示表单与磁盘一致，可以测。 */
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
            val providerKey = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
            val diskCredentials = try {
                WebToolsSettingsRepository.credentials(context)
            } catch (_: WebToolsCredentialsUnavailable) {
                // 密钥解不开时不能让页面卡在加载态：给空表单 + 可见提示，让用户重填后保存。
                readFailure = context.getString(R.string.web_tools_credentials_lost)
                null
            }
            hasProviderDeepSeekKey = providerKey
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
                // 只有正在编辑的这份已经不在磁盘上（别处删过）才换一份：
                // 点开备用接口编辑、走开再回来，表单不该被悄悄换成生效的那份。
                if (shouldFollowDisk() && endpoints.none { it.id == draft.id }) {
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
     * 回前台重读不能把它换成别的接口——用户会以为自己刚点的「新建」白点了。
     */
    private fun shouldFollowDisk(): Boolean =
        !saving && pendingActiveId == null && (draft.id.isNotEmpty() || !loaded)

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

    /** 还原：草稿退回该份已保存的值（新建时就是清空），只动表单，不碰磁盘。 */
    fun revertDraft() {
        draft = endpointBaseline
        draftApiKey = apiKeyBaseline
        message = null
        onEdited()
    }

    /**
     * 点某一行 = 把这一份载入表单，不写盘。
     *
     * 只想看一眼备用接口就把它切上去，是最容易误触的写法：生效与否交给行尾的「设为生效」。
     */
    fun requestEdit(endpointId: String) {
        if (pendingAction != null || endpointId == draft.id) return
        if (hasEndpointDraftChanges) {
            pendingAction = PendingEndpointAction.Switch(endpointId)
            return
        }
        loadDraft(endpointId)
    }

    fun requestCreate() {
        if (pendingAction != null) return
        if (hasEndpointDraftChanges) {
            pendingAction = PendingEndpointAction.Create
            return
        }
        startNewEndpoint()
    }

    /** 返回键 / 顶栏返回：有未保存草稿先问一句，确认后再真的走。 */
    fun requestLeave() {
        if (pendingAction != null) return
        pendingAction = PendingEndpointAction.Leave
    }

    /** 确认后返回 true 表示"放弃草稿并离开"，由界面自己调 onBack；其余动作在这里就执行完。 */
    fun confirmPendingAction(): Boolean {
        val action = pendingAction ?: return false
        pendingAction = null
        return when (action) {
            is PendingEndpointAction.Switch -> {
                loadDraft(action.endpointId)
                false
            }
            PendingEndpointAction.Create -> {
                startNewEndpoint()
                false
            }
            PendingEndpointAction.Leave -> true
        }
    }

    fun cancelPendingAction() {
        pendingAction = null
    }

    fun requestDelete() {
        if (draft.id.isEmpty()) return
        deleteConfirmVisible = true
    }

    fun cancelDelete() {
        deleteConfirmVisible = false
    }

    private fun startNewEndpoint() {
        applyDraft(newCustomEndpoint(capability))
        message = null
        onEdited()
    }

    /** 把列表里的某一份载入表单；生效与否由 [setActive] 负责，这里不碰磁盘。 */
    private fun loadDraft(endpointId: String) {
        val target = endpoints.firstOrNull { it.id == endpointId }
        // 渲染与点击之间这一份被别处删了：表单回到生效的那份，不留一份指向空处的草稿。
        applyDraft(target ?: activeOrFirstEndpoint())
        message = null
        onEdited()
    }

    /**
     * 行尾「设为生效」：把某一份设为生效，乐观高亮先走，落盘结果回来再收敛或回滚。
     *
     * 只换"这份能力用哪一份接口"，不动表单也不动来源后端：后端切换由 CapabilityDetailState.select
     * 统一落盘，那里还要解除站点接管；这里再写一遍就成了两处真相。
     */
    fun setActive(endpointId: String) {
        if (endpointId == activeEndpointId) return
        val capabilityName = capability.dataCapabilityName
        val epoch = ++activateEpoch
        pendingActiveId = endpointId
        scope.launch {
            try {
                val written = withContext(Dispatchers.IO) {
                    diskLock.withLock {
                        // 事务式：只改"生效的是哪一份"，不拿页面手里的整份快照去覆盖磁盘。
                        WebToolsSettingsRepository.updateSettings { disk ->
                            WebToolsSettingsRepository.selectEndpoint(disk, capabilityName, endpointId)
                        }
                    }
                }
                // 写盘是串行的，成功就一定真的落到了磁盘：过期点击的结果也照实收下，
                // 后一次点击失败时回滚才有正确的基准。只有界面动作归最新一次点击所有。
                savedSettings = written
                settings = settings.withEndpointStateOf(written)
                if (epoch != activateEpoch) {
                    AndroidAgentLogger.warnThrottled("capability_endpoint_activate_stale") {
                        "过期生效结果只落本地基准，界面交给后一次点击：$capabilityName / $endpointId"
                    }
                    return@launch
                }
                // 成功不需要一句话：行尾的「已生效」就是回执；留着上一条红字反而自相矛盾。
                message = null
                messageIsError = false
                onEndpointCommitted()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 过期失败没有动过磁盘，界面归后一次点击；回滚反而会把它刚写好的状态踩掉。
                if (epoch != activateEpoch) {
                    AndroidAgentLogger.warnThrottled("capability_endpoint_activate_failed_stale") {
                        "过期的生效失败已丢弃：$capabilityName / $endpointId: ${describeFailure(error)}"
                    }
                    return@launch
                }
                // 回滚高亮：本地接口状态退回上次落盘的，同时留下可见的红条。
                settings = settings.withEndpointStateOf(savedSettings)
                message = context.getString(
                    R.string.capability_endpoint_select_failed,
                    describeFailure(error),
                )
                messageIsError = true
            } finally {
                // 只由最后一次点击收高亮：连点 A→B 时 A 的完成会把 B 的高亮当场抹掉。
                if (epoch == activateEpoch) pendingActiveId = null
            }
        }
    }

    /** 保存当前这份：有 id 就更新，没有就新建并立刻设为生效。 */
    fun saveEndpoint(onSaved: () -> Unit) {
        if (!loaded || saving) return
        val endpoint = draft.copy(name = draft.name.trim(), url = draft.url.trim())
        val apiKey = draftApiKey.trim()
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
                val typedDuringSave = draft != endpoint || draftApiKey.trim() != apiKey
                draft = if (typedDuringSave) draft.copy(id = result.endpoint.id) else result.endpoint
                endpointBaseline = result.endpoint
                if (!typedDuringSave) {
                    draftApiKey = result.apiKey
                    apiKeyBaseline = result.apiKey
                }
                pendingActiveId = null
                conflict = null
                readFailure = null
                message = context.getString(
                    if (typedDuringSave) R.string.speech_saved_with_pending else R.string.speech_saved,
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

    fun saveDeepSeek(onSaved: () -> Unit) {
        if (!loaded || saving) return
        val draftSettings = settings
        val secrets = credentials
        saving = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    diskLock.withLock {
                        val latestProviderKey = WebToolsSettingsRepository.deepSeekProviderCredentials() != null
                        validateDeepSeekEndpoint(
                            capability = capability,
                            baseUrl = draftSettings.deepSeek.baseUrl,
                            apiKey = secrets.deepSeekApiKey,
                            hasProviderDeepSeekKey = latestProviderKey,
                        )
                        // 先设置后凭据：设置写不进去时不要留下一个只在凭据里存在的密钥。
                        val written = WebToolsSettingsRepository.updateSettings { disk ->
                            disk.copy(deepSeek = draftSettings.deepSeek)
                        }
                        // 只写这一个字段：整份凭据覆盖会抹掉别的接口刚存下的密钥。
                        val writtenCredentials = WebToolsSettingsRepository.updateCredentials(context) { current ->
                            current.copy(deepSeekApiKey = secrets.deepSeekApiKey)
                        }
                        DeepSeekSaveResult(written, writtenCredentials, latestProviderKey)
                    }
                }
                hasProviderDeepSeekKey = saved.hasProviderKey
                savedSettings = saved.settings
                savedCredentials = saved.credentials
                // 保存期间又改了密钥：保留用户的新输入，别把刚敲的字打回旧值，也别再报"已保存"。
                val typedDuringSave = credentials.deepSeekApiKey != secrets.deepSeekApiKey
                if (!typedDuringSave) credentials = saved.credentials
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

    /** 删除当前这份；删完自动接上剩余第一份，没有了就退回内置。 */
    fun confirmDelete() {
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
                savedCredentials = result.credentials
                settings = settings.withEndpointStateOf(result.settings)
                credentials = result.credentials
                // 在飞的那次「设为生效」目标可能刚被删掉：作废它，别让高亮停在已经不存在的行上。
                activateEpoch++
                pendingActiveId = null
                val active = WebToolsSettingsRepository
                    .activeEndpoint(result.settings, capability.dataCapabilityName)
                applyDraft(active ?: result.remaining.firstOrNull() ?: newCustomEndpoint(capability))
                message = if (result.remaining.isEmpty()) {
                    context.getString(R.string.capability_endpoint_deleted_builtin)
                } else {
                    context.getString(
                        R.string.capability_endpoint_deleted_next,
                        WebToolsSettingsRepository.endpointName(active ?: result.remaining.first()),
                    )
                }
                messageIsError = false
                onEndpointCommitted()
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
        validateCustomEndpoint(capability, endpoint, apiKey)
        val capabilityName = capability.dataCapabilityName
        // 走事务式读改写：页面手里的 settings 可能比磁盘旧，整表覆盖会抹掉别处刚写进来的接口。
        var resolved: CustomEndpoint? = null
        val written = WebToolsSettingsRepository.updateSettings { disk ->
            val known = WebToolsSettingsRepository.endpointsFor(disk, capabilityName)
                .map { it.id }
                .toSet()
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
        val writtenCredentials = WebToolsSettingsRepository.updateCredentials(context) { current ->
            WebToolsSettingsRepository.withEndpointApiKey(current, savedEndpoint.id, capabilityName, apiKey)
        }
        return EndpointSaveResult(written, writtenCredentials, savedEndpoint, apiKey)
    }

    private suspend fun persistDelete(target: CustomEndpoint): EndpointDeleteResult {
        val capabilityName = capability.dataCapabilityName
        // 删的正好是生效那份、以及一份不剩时退回内置，都由 deleteEndpoint 自己收敛。
        val written = WebToolsSettingsRepository.updateSettings { disk ->
            WebToolsSettingsRepository.deleteEndpoint(disk, capabilityName, target.id)
        }
        // 清空同样按 id 走数据层：legacy 端点的密钥在老字段里，自己减 map 只清掉一半。
        val writtenCredentials = WebToolsSettingsRepository.updateCredentials(context) { current ->
            WebToolsSettingsRepository.withEndpointApiKey(current, target.id, capabilityName, "")
        }
        val remaining = WebToolsSettingsRepository.endpointsFor(written, capabilityName)
        return EndpointDeleteResult(written, writtenCredentials, remaining)
    }

    private fun describeInvalid(error: Throwable): String {
        val problem = error as? CapabilityEndpointInvalid
            ?: return describeFailure(error)
        val text = context.getString(problem.messageRes, *problem.args.toTypedArray())
        return if (problem.detail.isNullOrBlank()) text else "$text: ${problem.detail}"
    }
}

private fun describeFailure(error: Throwable): String =
    error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName

/** 该页会落盘的字段：任何一项不同都算有未保存修改。 */
private fun WebToolsSettings.sameEndpointsAs(other: WebToolsSettings): Boolean =
    deepSeek == other.deepSeek &&
        customSearch == other.customSearch &&
        customFetch == other.customFetch &&
        customImage == other.customImage &&
        endpoints == other.endpoints &&
        searchEndpointId == other.searchEndpointId &&
        fetchEndpointId == other.fetchEndpointId &&
        imageEndpointId == other.imageEndpointId

/**
 * 接口这段状态整段取自磁盘结果。
 *
 * 立刻生效的写盘成功后用它对齐本地草稿：只换接口，不碰用户还没保存的 DeepSeek 草稿。
 */
private fun WebToolsSettings.withEndpointStateOf(other: WebToolsSettings): WebToolsSettings = copy(
    endpoints = other.endpoints,
    searchEndpointId = other.searchEndpointId,
    fetchEndpointId = other.fetchEndpointId,
    imageEndpointId = other.imageEndpointId,
    customSearch = other.customSearch,
    customFetch = other.customFetch,
    customImage = other.customImage,
)

/** 与运行时同一套判定：地址按占位符代入探针值后再校验，请求头走引擎自己的解析器。 */
internal fun validateCustomEndpoint(
    capability: CapabilityKind,
    endpoint: CustomEndpoint,
    apiKey: String,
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
    val probeUrl = when (capability) {
        CapabilityKind.Search, CapabilityKind.Image -> rawUrl
            .replace("{{query}}", "eta")
            .replace("{{raw_query}}", "eta")
            .replace("{{count}}", "5")
        CapabilityKind.Read -> rawUrl
            .replace("{{url}}", "https%3A%2F%2Fexample.com")
            .replace("{{raw_url}}", "https://example.com")
    }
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
}

/** DeepSeek 只要地址能解析成端点，且不是"既没页面密钥也没有模型侧密钥"。 */
internal fun validateDeepSeekEndpoint(
    capability: CapabilityKind,
    baseUrl: String,
    apiKey: String,
    hasProviderDeepSeekKey: Boolean,
) {
    if (apiKey.isBlank() && !hasProviderDeepSeekKey) {
        throw CapabilityEndpointInvalid(R.string.ui_misc_web_deepseek_key_required)
    }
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
    CapabilityKind.Image to setOf("query", "raw_query", "query_json", "count"),
)

private val BODY_PLACEHOLDERS: Map<CapabilityKind, Set<String>> = mapOf(
    CapabilityKind.Search to setOf("query", "query_json", "count"),
    CapabilityKind.Read to setOf("url", "url_json"),
    CapabilityKind.Image to setOf("query", "query_json", "count"),
)

private val PLACEHOLDER_REGEX = Regex("""\{\{([a-zA-Z0-9_]+)\}\}""")

private fun rejectUnknownPlaceholders(
    kind: CapabilityKind,
    field: String,
    raw: String,
    body: Boolean,
) {
    val allowed = if (body) BODY_PLACEHOLDERS.getValue(kind) else URL_PLACEHOLDERS.getValue(kind)
    val unknown = PLACEHOLDER_REGEX.findAll(raw)
        .map { it.groupValues[1] }
        .filter { it !in allowed }
        .distinct()
        .toList()
    if (unknown.isEmpty()) return
    throw CapabilityEndpointInvalid(
        R.string.capability_error_unknown_placeholder,
        args = listOf(
            field,
            unknown.joinToString(", ") { "{{$it}}" },
            allowed.joinToString(", ") { "{{$it}}" },
        ),
    )
}
