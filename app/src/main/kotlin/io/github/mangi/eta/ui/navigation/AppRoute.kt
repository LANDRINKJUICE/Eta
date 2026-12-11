package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.Serializable
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.ui.screens.capabilities.CapabilityKind
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable
    data object Home : AppRoute

    @Serializable
    data class Browser(val sessionKey: String = BrowserSessionRegistry.MANUAL_SESSION_KEY) : AppRoute

    @Serializable
    data object Terminal : AppRoute

    @Serializable
    data object Tools : AppRoute

    @Serializable
    data object Sites : AppRoute

    @Serializable
    data class SiteDetail(val siteId: String) : AppRoute

    /** 联网能力：null 是一级宫格，带 capability 时是三张二级页之一。 */
    @Serializable
    data class Capabilities(val capability: CapabilityKind? = null) : AppRoute

    /** 一份自定义接口的详情；endpointId 为空是新建。 */
    @Serializable
    data class CapabilityEndpoint(val capability: CapabilityKind, val endpointId: String = "") : AppRoute

    /** DeepSeek 后端的地址与密钥。 */
    @Serializable
    data class CapabilityDeepSeek(val capability: CapabilityKind) : AppRoute

    @Serializable
    data object ImageGenSettings : AppRoute

    @Serializable
    data object ImageGenGallery : AppRoute

    @Serializable
    data object Skills : AppRoute

    @Serializable
    data object ScheduledTasks : AppRoute

    @Serializable
    data class ScheduledTaskDetail(val taskId: String) : AppRoute

    @Serializable
    data class ScheduledTaskEditor(
        val taskId: String? = null,
        val presetId: String? = null,
    ) : AppRoute

    @Serializable
    data object Subagents : AppRoute

    @Serializable
    data object ConversationTitleSettings : AppRoute

    @Serializable
    data object AssistantOverlaySettings : AppRoute

    @Serializable
    data object Characters : AppRoute

    @Serializable
    data class CharacterDetail(val characterId: String) : AppRoute

    @Serializable
    data class CharacterEditor(val characterId: String? = null) : AppRoute

    @Serializable
    data object CharacterPersona : AppRoute

    @Serializable
    data class CharacterMemory(val characterId: String) : AppRoute

    @Serializable
    data object Permissions : AppRoute

    @Serializable
    data object SystemEnhance : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object AppearanceSettings : AppRoute

    @Serializable
    data object SpeechSettings : AppRoute

    @Serializable
    data object SpeechRecognition : AppRoute

    @Serializable
    data object SpeechSynthesis : AppRoute

    @Serializable
    data object SpeechOss : AppRoute

    @Serializable
    data object DataBackup : AppRoute

    @Serializable
    data object Memory : AppRoute

    @Serializable
    data object Presets : AppRoute

    @Serializable
    data class PresetEditor(val presetId: String) : AppRoute

    @Serializable
    data object PresetAudit : AppRoute

    /** 预设模板库：从内置模板克隆一份可编辑预设。 */
    @Serializable
    data object PresetTemplates : AppRoute

    /** 预设编辑历史：查看与回滚旧版本。 */
    @Serializable
    data class PresetVersionHistory(val presetId: String) : AppRoute

    /** 预设诊断：本地预览注入内容与判定规则。 */
    @Serializable
    data class PresetDiagnostics(val presetId: String) : AppRoute

    @Serializable
    data object LinuxEnvironment : AppRoute

    @Serializable
    data object SharedFolders : AppRoute

    @Serializable
    data object Workspace : AppRoute

    @Serializable
    data class LinuxFiles(val distribution: String) : AppRoute

    @Serializable
    data object ModelProviders : AppRoute

    @Serializable
    data object CommunityCatalog : AppRoute

    @Serializable
    data class CommunityCatalogProvider(val catalogId: String) : AppRoute

    @Serializable
    data object McpServers : AppRoute

    @Serializable
    data class McpServerDetail(val serverId: String) : AppRoute

    @Serializable
    data class ModelProviderDetail(val providerId: String) : AppRoute

    @Serializable
    data class ModelProviderNew(val providerType: NewProviderType) : AppRoute
}

@Serializable
enum class NewProviderType { OpenAiCompatible, Anthropic, Gemini }
