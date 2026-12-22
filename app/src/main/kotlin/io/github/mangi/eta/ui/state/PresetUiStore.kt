package io.github.mangi.eta.ui.state

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetAudit
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetHistory
import io.github.mangi.eta.agent.preset.PresetTemplates
import io.github.mangi.eta.agent.preset.PresetVersion
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.ui.model.PresetEditorUi
import io.github.mangi.eta.ui.model.PresetNotice
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 会话预设页的状态与文件读写；与会话持久化无共享状态。
 *
 * 绑定关系（哪个会话用哪个预设）只存在预设目录里，这里只是缓存，用于渲染开关状态。
 */
internal class PresetUiStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    var state by mutableStateOf(PresetUiState())
        private set

    fun refresh() {
        // 开关是本地偏好，同步读一次，进入页面时不会先显示错的值。
        val allowModelEdit = runCatching {
            Prefs.isEnabled(Prefs.Keys.AGENT_PRESET_TOOLS)
        }.getOrDefault(false)
        // 同步置"正在读"：列表要区分 loading / 空 / 有内容三态，
        // 否则每次进页面都会先闪一句「还没有任何预设」。
        state = state.copy(isLoadingList = true)
        scope.launch(Dispatchers.IO) {
            // 读失败不能吞成空表：空表在界面上等于"一份都没有"，那是假话。
            val presets = runCatching { PresetStore.index(appContext) }.getOrElse { failure ->
                AndroidAgentLogger.warnThrottled("preset_list_unreadable") {
                    "Preset list unreadable: stage=index type=${failure.javaClass.simpleName}" +
                        " message=${failure.message}"
                }
                null
            }
            val bindings = runCatching { PresetStore.bindings(appContext) }.getOrDefault(emptyMap())
            // 空正文集合与列表读盘同一个批次：它只依赖已读到的 meta，
            // 另开一次 index() 等于把同一份目录再遍历一遍（文件系统在低端机上并不便宜）。
            val emptyBodyIds = runCatching {
                presets.orEmpty()
                    .filterNot { PresetStore.hasInjectableContent(appContext, it.id) }
                    .mapTo(mutableSetOf()) { it.id }
            }.getOrDefault(emptySet())
            val defaultId = runCatching { PresetStore.defaultPreset(appContext) }.getOrNull()
            withContext(Dispatchers.Main) {
                state = state.copy(
                    // 读失败时保留上一次的列表：一次瞬时 IO 失败不该让整页内容消失，
                    // 失败本身由 presetsLoadFailed 那一行说出来。
                    presets = presets ?: state.presets,
                    presetsLoadFailed = presets == null,
                    isLoadingList = false,
                    listLoadAttempted = true,
                    bindings = bindings,
                    emptyBodyIds = emptyBodyIds,
                    defaultId = defaultId,
                    allowModelEdit = allowModelEdit,
                )
            }
        }
    }

    fun bind(conversationId: String?, presetId: String?) {
        // 选中的是"一份预设"才提示切换；关掉/清空绑定不是切换，不能弹"已切换"。
        val switched = !presetId.isNullOrBlank() && presetId != PresetStore.OFF_ID
        val nextNotice = if (switched) PresetNotice.Switched else state.notice
        // 没有打开的会话时，选的是"新会话默认"，不再静默失败。
        val target = conversationId?.takeIf { it.isNotBlank() }
        if (target == null) {
            state = state.copy(
                defaultId = presetId?.takeIf { it.isNotBlank() },
                notice = nextNotice,
            )
            PresetStore.setDefaultPreset(appContext, presetId)
            return
        }
        val next = LinkedHashMap(state.bindings)
        // 关掉时写哨兵而不是删键：有默认预设的情况下，"删键"会回落成默认，等于关不掉。
        val value = presetId?.takeIf { it.isNotBlank() } ?: PresetStore.OFF_ID
        next[target] = value
        state = state.copy(bindings = next, notice = nextNotice)
        // 绑定是一行 JSON：同步写入，保证"选完立刻发送"这一条也生效。
        PresetStore.setBinding(appContext, target, value)
    }

    fun openEditor(presetId: String) {
        state = state.copy(isLoadingDetail = true, detailLoadAttempted = false, detailLoadFailed = false)
        scope.launch(Dispatchers.IO) {
            val meta = runCatching { PresetStore.index(appContext).firstOrNull { it.id == presetId } }.getOrNull()
            if (meta == null) {
                withContext(Dispatchers.Main) {
                    // 读完了、确实没有 → 这才允许界面说「这个预设已不存在」。
                    state = state.copy(editor = null, isLoadingDetail = false, detailLoadAttempted = true)
                }
                return@launch
            }
            // 正文/强化段必须区分"文件不存在"和"读失败"：
            // 读失败时按空正文打开编辑器，用户随手改一个字保存就把磁盘上的原内容覆盖成空，
            // 全程没有任何提示。所以这里用 `readXOrNull`，null 就直接给"读失败"状态、不打开编辑器。
            val main = PresetStore.readMainOrNull(appContext, presetId)
            val boost = PresetStore.readBoostOrNull(appContext, presetId)
            if (main == null || boost == null) {
                withContext(Dispatchers.Main) {
                    state = state.copy(
                        editor = null,
                        isLoadingDetail = false,
                        detailLoadAttempted = true,
                        detailLoadFailed = true,
                    )
                }
                return@launch
            }
            val policy = runCatching { PresetStore.readPolicy(appContext, presetId) }
                .getOrDefault(PresetStore.policyFallback())
            val arms = runCatching { PresetStore.readArms(appContext, presetId) }.getOrDefault(emptyList())
                .let { stored -> List(PresetStore.ARM_COUNT) { stored.getOrElse(it) { "" } } }
            val frame = runCatching { PresetStore.readFrame(appContext, presetId) }
                .getOrDefault(PresetFrame.DEFAULT)
            withContext(Dispatchers.Main) {
                state = state.copy(
                    editor = PresetEditorUi(
                        id = meta.id,
                        name = meta.name,
                        builtin = meta.builtin,
                        customized = meta.customized,
                        main = main,
                        boost = boost,
                        policy = policy,
                        arms = arms,
                        savedName = meta.name,
                        savedMain = main,
                        savedBoost = boost,
                        savedPolicy = policy,
                        savedArms = arms,
                        frame = frame,
                        savedFrame = frame,
                    ),
                    isLoadingDetail = false,
                    detailLoadAttempted = true,
                    detailLoadFailed = false,
                )
            }
        }
    }

    fun closeEditor() {
        state = state.copy(
            editor = null,
            isLoadingDetail = false,
            detailLoadAttempted = false,
            detailLoadFailed = false,
        )
    }

    fun updateName(value: String) = updateEditor { it.copy(name = value.take(PresetStore.MAX_NAME_CHARS)) }

    // 不在输入时截断：超限由 PresetEditorUi.overLimit 显示并挡住保存，避免"打了却存不进去"。
    fun updateMain(value: String) = updateEditor { it.copy(main = value) }

    fun updateBoost(value: String) = updateEditor { it.copy(boost = value) }

    fun updatePolicy(value: PresetPolicy) = updateEditor { it.copy(policy = value) }

    private fun updateEditor(transform: (PresetEditorUi) -> PresetEditorUi) {
        val editor = state.editor ?: return
        state = state.copy(editor = transform(editor))
    }

    /** 放弃编辑器里未保存的改动：把草稿整体退回上次保存的值。 */
    fun discardEditorChanges() {
        updateEditor { editor ->
            editor.copy(
                name = editor.savedName,
                main = editor.savedMain,
                boost = editor.savedBoost,
                policy = editor.savedPolicy,
                arms = editor.savedArms,
                frame = editor.savedFrame,
            )
        }
    }

    fun updateFrame(transform: (PresetFrame) -> PresetFrame) {
        val editor = state.editor ?: return
        state = state.copy(editor = editor.copy(frame = transform(editor.frame)))
    }

    /**
     * 恢复机制文本。
     *
     * 内置预设自带出厂值（比如破甲的身份声明/收尾/重申），恢复应当回到**它自己的**出厂值；
     * 清成全局默认等于把它降级成一份普通预设。自定义预设没有出厂值，才回到全空。
     */
    fun resetFrame() {
        val id = state.editor?.id ?: return
        updateFrame { PresetStore.seedFrame(id) }
    }

    fun updateArm(index: Int, text: String) {
        val editor = state.editor ?: return
        if (index !in 0 until PresetStore.ARM_COUNT) return
        val next = editor.arms.toMutableList()
        next[index] = text
        state = state.copy(editor = editor.copy(arms = next))
    }

    /** 把四臂恢复成内置默认文案（不落盘，保存后才生效）。 */
    fun resetArms() {
        val editor = state.editor ?: return
        val seeded = PresetStore.seedArms(editor.id)
        state = state.copy(
            editor = editor.copy(arms = seeded.ifEmpty { PresetTexts.defaultArms() }),
        )
    }

    fun saveEditor() {
        val editor = state.editor ?: return
        if (!editor.canSave) return
        state = state.copy(isSaving = true)
        scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                PresetStore.save(
                    context = appContext,
                    id = editor.id,
                    name = editor.name,
                    main = editor.main,
                    boost = editor.boost,
                    policy = editor.policy,
                    arms = editor.arms,
                    frame = editor.frame,
                )
            }.getOrDefault(false)
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    isSaving = false,
                    notice = if (ok) PresetNotice.Saved else PresetNotice.SaveFailed,
                    editor = if (ok) {
                        state.editor?.copy(
                            savedName = editor.name,
                            savedMain = editor.main,
                            savedBoost = editor.boost,
                            savedPolicy = editor.policy,
                            savedArms = editor.arms,
                            savedFrame = editor.frame,
                        )
                    } else {
                        state.editor
                    },
                )
            }
        }
    }

    /**
     * 新建或复制预设。复制时名字带上"副本"，避免列表里出现两个同名条目分不清。
     */
    fun create(fromId: String?, onCreated: (String?) -> Unit = {}) {
        val sourceName = fromId?.let { id ->
            state.presets.firstOrNull { it.id == id }?.name
        }
        val presetId = if (sourceName != null) {
            AppStrings.get(R.string.preset_name_copy, "%1\$s 副本", sourceName)
        } else {
            AppStrings.get(R.string.preset_new, "新建预设")
        }
        scope.launch(Dispatchers.IO) {
            val created = runCatching { PresetStore.create(appContext, presetId, fromId) }.getOrNull()
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    notice = if (created != null) PresetNotice.Created else PresetNotice.CreateFailed,
                )
                onCreated(created)
            }
        }
    }

    /** 删除成功后回调；失败时留在页面并提示，避免"界面退了但没删掉"。 */
    fun delete(presetId: String, onDeleted: (Boolean) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val ok = runCatching { PresetStore.delete(appContext, presetId) }.getOrDefault(false)
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            val bindings = runCatching { PresetStore.bindings(appContext) }.getOrDefault(emptyMap())
            // 删除可能顺带清掉默认预设，界面必须同步，否则选中态指向一个不存在的 id。
            val defaultId = runCatching { PresetStore.defaultPreset(appContext) }.getOrNull()
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    bindings = bindings,
                    defaultId = defaultId,
                    editor = if (state.editor?.id == presetId) null else state.editor,
                    notice = if (ok) PresetNotice.Deleted else PresetNotice.DeleteFailed,
                )
                onDeleted(ok)
            }
        }
    }

    fun restoreBuiltin(presetId: String) {
        scope.launch(Dispatchers.IO) {
            val ok = runCatching { PresetStore.restoreBuiltin(appContext, presetId) }.getOrDefault(false)
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    notice = if (ok) PresetNotice.Restored else PresetNotice.RestoreFailed,
                )
            }
            if (ok) openEditor(presetId)
        }
    }

    /** 从内置模板克隆一份可编辑预设。 */
    fun createFromTemplate(templateId: String, onCreated: (String?) -> Unit = {}) {
        val template = PresetTemplates.ALL.firstOrNull { it.id == templateId }
        if (template == null) {
            onCreated(null)
            return
        }
        scope.launch(Dispatchers.IO) {
            val id = PresetStore.newId(appContext)
            val ok = runCatching {
                PresetStore.save(
                    context = appContext,
                    id = id,
                    // 名称走界面资源，克隆出来的预设名与模板页所见一致，不把中文名带进英文界面。
                    name = AppStrings.get(template.nameRes, template.name),
                    main = template.main,
                    boost = template.boost,
                    policy = template.policy,
                )
            }.getOrDefault(false)
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    notice = if (ok) PresetNotice.Created else PresetNotice.CreateFailed,
                )
                onCreated(if (ok) id else null)
            }
        }
    }

    /** 打开编辑历史；只读，回滚要显式点。 */
    fun openHistory(presetId: String) {
        state = state.copy(isLoadingDetail = true)
        scope.launch(Dispatchers.IO) {
            val versions = runCatching { PresetHistory.list(appContext, presetId) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    history = versions,
                    historyPresetId = presetId,
                    isLoadingDetail = false,
                )
            }
        }
    }

    /** 回滚到某一版：把该版写回，同时保留当前版本（回滚本身可撤销）。 */
    fun restoreVersion(presetId: String, version: PresetVersion, onDone: (Boolean) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                PresetStore.save(
                    context = appContext,
                    id = presetId,
                    name = version.name,
                    main = version.main,
                    boost = version.boost,
                    policy = version.policy,
                    arms = version.arms,
                    frame = version.frame,
                )
            }.getOrDefault(false)
            val versions = runCatching { PresetHistory.list(appContext, presetId) }.getOrDefault(emptyList())
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    history = versions,
                    presets = presets,
                    notice = if (ok) PresetNotice.Restored else PresetNotice.RestoreFailed,
                )
                onDone(ok)
            }
            if (ok) openEditor(presetId)
        }
    }

    /** 全量导出：所有预设打成一个文件。 */
    fun exportAllToUri(uri: Uri, onDone: (Boolean) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val text = runCatching { PresetStore.exportAll(appContext) }.getOrNull()
            val written = text != null && runCatching {
                appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(text.toByteArray(Charsets.UTF_8))
                } ?: error("no stream")
            }.isSuccess
            withContext(Dispatchers.Main) {
                state = state.copy(notice = if (written) PresetNotice.Exported else PresetNotice.ExportFailed)
                onDone(written)
            }
        }
    }

    /** 全量导入：逐条校验，内置回填、自定义新建。 */
    fun importAllFromUri(uri: Uri, onDone: (Int) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val size = runCatching {
                appContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull() ?: -1L
            val text = if (size <= MAX_BULK_IMPORT_BYTES) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        if (size < 0L) {
                            stream.readNBytes(MAX_BULK_IMPORT_BYTES.toInt()).toString(Charsets.UTF_8)
                        } else {
                            stream.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                }.getOrNull()
            } else {
                null
            }
            val count = text?.let { runCatching { PresetStore.importAll(appContext, it) }.getOrNull() } ?: 0
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    notice = if (count > 0) PresetNotice.Imported else PresetNotice.ImportFailed,
                )
                onDone(count)
            }
        }
    }

    /** 允许模型用工具读写预设；关掉时请求里不会出现任何预设工具。 */
    fun setAllowModelEdit(enabled: Boolean) {
        val prefs = Prefs.localAgentPreferences()
        val written = runCatching {
            prefs?.edit()?.putBoolean(Prefs.Keys.AGENT_PRESET_TOOLS, enabled)?.commit() == true
        }.getOrDefault(false)
        state = state.copy(
            allowModelEdit = if (written) enabled else state.allowModelEdit,
            notice = if (written) state.notice else PresetNotice.SaveFailed,
        )
    }

    fun refreshAudit() {
        // 不重置 auditLoadAttempted：初值就是 false，首进自然走延迟 spinner；
        // 重进保留上一份 audit 直接渲染，读盘在后台完成，避免先清状态→转圈→再回填的闪屏。
        scope.launch(Dispatchers.IO) {
            val entries = runCatching { PresetAudit.recent(appContext, 50) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                // 即使记录为空也必须置位：空记录和「还没读完」长得一样，只看 audit 是否变化会永远转圈。
                state = state.copy(audit = entries, auditLoadAttempted = true)
            }
        }
    }

    /** 从 SAF 选中的文件导入；成功后刷新列表并回调新 id。 */
    fun importFromUri(uri: Uri, onDone: (String?) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val size = runCatching {
                appContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull() ?: -1L
            val text = if (size <= MAX_IMPORT_BYTES) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        // 大小未知（-1）的来源也走有界读取，避免一次读进超大文件。
                        if (size < 0L) {
                            stream.readNBytes(MAX_IMPORT_BYTES.toInt()).toString(Charsets.UTF_8)
                        } else {
                            stream.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                }.getOrNull()
            } else {
                null
            }
            val before = state.presets.mapTo(mutableSetOf()) { it.id }
            val created = text?.let { runCatching { PresetStore.importJson(appContext, it) }.getOrNull() }
            val presets = runCatching { PresetStore.index(appContext) }.getOrDefault(emptyList())
            // 认领了既有内置（内容完全一致）不算"导入"：不能把用户丢进内置编辑器——
            // 他在里面点一次保存，这份内置就写了 `.custom`，从此不再跟随升级。
            val alreadyThere = created != null && created in before
            withContext(Dispatchers.Main) {
                state = state.copy(
                    presets = presets,
                    notice = when {
                        created == null -> PresetNotice.ImportFailed
                        alreadyThere -> PresetNotice.ImportedExisting
                        else -> PresetNotice.Imported
                    },
                )
                onDone(if (alreadyThere) null else created)
            }
        }
    }

    /** 把预设写成单个 JSON 文件；写入失败只提示，不动已有内容。 */
    fun exportToUri(uri: Uri, presetId: String, onDone: (Boolean) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val text = runCatching { PresetStore.exportJson(appContext, presetId) }.getOrNull()
            val written = text != null && runCatching {
                appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(text.toByteArray(Charsets.UTF_8))
                } ?: error("no stream")
            }.isSuccess
            withContext(Dispatchers.Main) {
                state = state.copy(notice = if (written) PresetNotice.Exported else PresetNotice.ExportFailed)
                onDone(written)
            }
        }
    }

    /** 输入框 Chip 用：当前会话绑定的预设名；没绑定返回 null。 */
    fun labelFor(conversationId: String?): String? =
        state.nameOf(state.effectiveId(conversationId))

    /**
     * 绑定指向的那份预设已经不存在（被删 / 改名 / 跨进程写坏）。
     *
     * 必须能让输入框看见：`labelFor` 在找不到名字时返回 null，chip 会整块消失，
     * 用户看到的只是"没有预设"，而运行时其实带着一份失效的绑定在跑
     * （`PresetResolver` 给的是 `Missing`，不是"没开"）。这两件事在用户侧完全不同：
     * 前者要他去重选，后者什么都不用做。
     */
    fun isBindingMissing(conversationId: String?): Boolean {
        val id = state.effectiveId(conversationId) ?: return false
        if (state.isOff(conversationId)) return false
        return state.nameOf(id) == null
    }

    /**
     * 绑定指向的那份预设还在，但注入不了任何字节。
     *
     * 和 [isBindingMissing] 是同一件事的两种形态：前者名字都找不到，后者名字在、内容是空的。
     * 用户侧都表现成"我选了预设却没生效"，所以界面必须能把它们分开说清楚——
     * "重新选一份"和"把这份填上内容"是两个动作。
     */
    fun isBindingEmpty(conversationId: String?): Boolean {
        val id = state.effectiveId(conversationId) ?: return false
        if (state.isOff(conversationId)) return false
        return id in state.emptyBodyIds
    }

    private companion object {
        /** 单份导入上限：正文本身有 40k 字符上限，1 MiB 足够。 */
        const val MAX_IMPORT_BYTES = 1L * 1024 * 1024

        /** 整包导入上限：一份文件可能含几十份 40k 正文，必须比单份宽。 */
        const val MAX_BULK_IMPORT_BYTES = 32L * 1024 * 1024
    }

    fun clearNotice() {
        state = state.copy(notice = null)
    }
}
