package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.preset.PresetAuditEntry
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetMeta
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.agent.preset.PresetVersion

/** 预设编辑页的草稿状态；保存前所有改动只在这里。 */
@Immutable
internal data class PresetEditorUi(
    val id: String,
    val name: String,
    val builtin: Boolean,
    /** 内置且已被改过：后续内置升级不会再覆盖它。 */
    val customized: Boolean = false,
    val main: String,
    val boost: String,
    val policy: PresetPolicy,
    val arms: List<String>,
    val savedName: String,
    val savedMain: String,
    val savedBoost: String,
    val savedPolicy: PresetPolicy,
    val savedArms: List<String>,
    val frame: PresetFrame,
    val savedFrame: PresetFrame,
) {
    val hasUnsavedChanges: Boolean
        get() = name != savedName || main != savedMain || boost != savedBoost ||
            policy != savedPolicy || arms != savedArms || frame != savedFrame

    /** 超限时不允许保存：后端会拒绝，界面要提前说清楚。 */
    val overLimit: Boolean
        get() = main.length > PresetStore.MAX_TEXT_CHARS ||
            boost.length > PresetStore.MAX_TEXT_CHARS ||
            arms.any { it.length > PresetStore.MAX_TEXT_CHARS } ||
            frame.opening.length > PresetStore.MAX_TEXT_CHARS ||
            frame.envelope.length > PresetStore.MAX_TEXT_CHARS ||
            frame.tail.length > PresetStore.MAX_TEXT_CHARS ||
            frame.assertion.length > PresetStore.MAX_TEXT_CHARS

    val canSave: Boolean get() = hasUnsavedChanges && name.isNotBlank() && !overLimit
}

/** 会话预设页的状态；绑定关系是唯一开关。 */
@Immutable
internal data class PresetUiState(
    val presets: List<PresetMeta> = emptyList(),
    val audit: List<PresetAuditEntry> = emptyList(),
    val bindings: Map<String, String> = emptyMap(),
    /** 新会话的默认预设；没有会话时页面上选的就是它。 */
    val defaultId: String? = null,
    val editor: PresetEditorUi? = null,
    val diagnostics: PresetDiagnosticsUi? = null,
    /** 编辑历史页的数据；为空表示还没加载或该预设没有历史。 */
    val history: List<PresetVersion> = emptyList(),
    val historyPresetId: String? = null,
    /** 是否允许模型用工具读写预设；默认关闭，减少请求里的元信息。 */
    val allowModelEdit: Boolean = false,
    val isSaving: Boolean = false,
    /** 详情类页面（编辑器 / 诊断 / 历史）正在读盘；用来区分"还没加载"和"真的不存在"。 */
    val isLoadingDetail: Boolean = false,
    val notice: PresetNotice? = null,
) {
    fun bindingOf(conversationId: String?): String? =
        conversationId?.let { bindings[it] }

    /** 当前显示的选中项：有会话看绑定，没有会话看默认。 */
    fun effectiveId(conversationId: String?): String? =
        conversationId?.let { bindings[it] } ?: defaultId

    /** 当前是否处于"不使用预设"：没有绑定也没默认，或绑定的是关闭哨兵。 */
    fun isOff(conversationId: String?): Boolean {
        val id = effectiveId(conversationId) ?: return true
        return id == PresetStore.OFF_ID
    }

    fun nameOf(presetId: String?): String? =
        presetId?.let { id -> presets.firstOrNull { it.id == id }?.name }
}

/** 诊断页数据：预览用的正文与强化段，判定规则表是常量。 */
@Immutable
internal data class PresetDiagnosticsUi(
    val presetId: String,
    val name: String,
    val main: String,
    val boost: String,
    val policy: PresetPolicy = PresetPolicy.DEFAULT,
    val frame: PresetFrame = PresetFrame.DEFAULT,
) {
    /** 与真实请求一致的解析结果，供预览直接展示（与 PresetRun 共用同一个入口）。 */
    fun injectedMain(): String =
        if (main.isBlank() && frame.opening.isBlank()) {
            ""
        } else {
            PresetTexts.injectedMain(main, frame.opening, policy.envelope, frame.envelope)
        }

    fun injectedTail(): String = PresetTexts.injectedTail(boost, policy.envelope, frame.tail)
}

/** 页内一次性提示，展示后由界面清除。 */
internal enum class PresetNotice {
    Saved,
    SaveFailed,
    Created,
    CreateFailed,
    Deleted,
    DeleteFailed,
    Restored,
    RestoreFailed,
    Imported,
    ImportedExisting,
    ImportFailed,
    Exported,
    ExportFailed,
}
