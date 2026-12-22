package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.preset.PresetAuditEntry
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetMeta
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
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
    /**
     * 在索引里、却注入不了任何字节的预设 id（正文与强化段都空，开头声明也没开）。
     *
     * 与"绑定指向已删 id"并列的第二种失效：解析侧给的是 `PresetResolution.Empty`，
     * 运行时照样零注入，但名字还在列表里，`nameOf` 找得到——只看"名字在不在"
     * 永远发现不了它。放在状态里是因为它和 [presets] 同一次读盘就能算出来。
     */
    val emptyBodyIds: Set<String> = emptySet(),
    /** 新会话的默认预设；没有会话时页面上选的就是它。 */
    val defaultId: String? = null,
    val editor: PresetEditorUi? = null,
    /** 编辑历史页的数据；为空表示还没加载或该预设没有历史。 */
    val history: List<PresetVersion> = emptyList(),
    val historyPresetId: String? = null,
    /** 是否允许模型用工具读写预设；默认关闭，减少请求里的元信息。 */
    val allowModelEdit: Boolean = false,
    val isSaving: Boolean = false,
    /**
     * 列表正在读盘。
     *
     * 没有它的时候"还没读到"与"一份都没有"长得一样：进页面第一帧先闪一句
     * 「还没有任何预设」，一秒后才变成真正的列表。
     */
    val isLoadingList: Boolean = false,
    /**
     * 列表至少完成过一次读盘。
     *
     * 首帧 `refresh()` 还没被 `LaunchedEffect` 触发，`isLoadingList` 也是 false 初值，
     * 只看它仍会把"没试过"当成"真的没有"。三态必须是"没试过 / 正在试 / 试过但没有"。
     */
    val listLoadAttempted: Boolean = false,
    /**
     * 列表读盘失败。
     *
     * 读不出来时 `presets` 是空的，但那不代表"没有预设"——空态必须说实话，
     * 否则用户会去到处找自己那份预设，而真相是一次 IO 失败。
     */
    val presetsLoadFailed: Boolean = false,
    /** 详情类页面（编辑器 / 诊断 / 历史）正在读盘；用来区分"还没加载"和"真的不存在"。 */
    val isLoadingDetail: Boolean = false,
    /**
     * 详情至少尝试过一次读盘。
     *
     * `isLoadingDetail` 初值是 false，而 `openEditor` 在首帧之后才由 `LaunchedEffect` 触发：
     * 只看 `editor == null && !isLoadingDetail` 会在首帧误报「这个预设已不存在」。
     * 三态必须是"没试过 / 正在试 / 试过但没有"。
     */
    val detailLoadAttempted: Boolean = false,
    /**
     * 详情读盘**失败**（不是"不存在"）。
     *
     * 与 [detailLoadAttempted] 分开是因为处置完全不同：不存在要给"新建"的出路，
     * 读失败要让人再试一次。更要紧的是——[PresetStore.readMainOrNull] 返回 null 时
     * 绝不能把编辑器当成"空正文"打开：用户随手改一个字保存，磁盘上的原内容就被覆盖成空了。
     */
    val detailLoadFailed: Boolean = false,
    /** 审计记录至少尝试读过一次盘。没有它时"记录为空"与"还没读"一样，转圈会永远停着。 */
    val auditLoadAttempted: Boolean = false,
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

/** 页内一次性提示，展示后由界面清除；`Switched` 表示切换成功，让用户知道下一条消息已换人格。 */
internal enum class PresetNotice {
    Switched,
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
