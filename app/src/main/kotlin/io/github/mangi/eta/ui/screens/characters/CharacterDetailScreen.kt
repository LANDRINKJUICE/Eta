package io.github.mangi.eta.ui.screens.characters

import androidx.compose.foundation.layout.padding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.roleplay.CharacterCardFormat
import io.github.mangi.eta.agent.roleplay.CharacterMacros
import io.github.mangi.eta.agent.roleplay.RoleplayBinding
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.state.CharacterLibraryStore

@Composable
internal fun greetingTitle(index: Int): String =
    if (index == 0) stringResource(R.string.character_greeting_default)
    else stringResource(R.string.character_greeting_numbered, index + 1)

private sealed interface CharacterPreviewTitle {
    data object Description : CharacterPreviewTitle
    data class Greeting(val index: Int) : CharacterPreviewTitle
}

@Composable
private fun CharacterPreviewTitle.resolve(): String = when (this) {
    CharacterPreviewTitle.Description -> stringResource(R.string.character_section_description)
    is CharacterPreviewTitle.Greeting -> greetingTitle(index)
}

private data class CharacterTextPreview(val title: CharacterPreviewTitle, val text: String)

@Composable
internal fun CharacterDetailScreen(
    id: String,
    store: CharacterLibraryStore,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    onStart: (RoleplayBinding, String) -> Unit,
) {
    var showCompatibility by rememberSaveable(id) { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable(id) { mutableStateOf(false) }
    var preview by remember(id) { mutableStateOf<CharacterTextPreview?>(null) }
    var retainedPreview by remember(id) { mutableStateOf<CharacterTextPreview?>(null) }
    LaunchedEffect(preview) { retainedPreview = preview }
    val pngExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        if (it != null) store.export(id, CharacterCardFormat.PNG, it)
    }
    val jsonExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) store.export(id, CharacterCardFormat.JSON, it)
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) store.changeAvatar(id, uri)
    }
    val profile = store.profileFor(id)
    val defaultUserName = stringResource(R.string.character_default_user_name)
    val userName = if (store.usePersona) store.persona.name.ifBlank { defaultUserName } else defaultUserName
    val exportFallbackName = stringResource(R.string.character_export_default_basename)
    val loadStateText = stringResource(
        if (store.isLoadingDetail) R.string.character_detail_loading else R.string.character_detail_load_failed,
    )
    val usePersonaTitle = stringResource(R.string.character_detail_use_persona)
    val personaNameSummary = store.persona.name.ifBlank { stringResource(R.string.character_persona_name_unset) }
    val editPersonaTitle = stringResource(R.string.character_detail_edit_persona)
    val greetingsSectionTitle = stringResource(R.string.character_section_greetings)
    val manageSectionTitle = stringResource(R.string.character_detail_section_manage)
    val editCharacterTitle = stringResource(R.string.character_action_edit)
    val memoryTitle = stringResource(R.string.character_memory_title)
    val memorySummary = stringResource(R.string.character_detail_memory_summary)
    val duplicateTitle = stringResource(R.string.character_action_duplicate)
    val exportPngTitle = stringResource(R.string.character_action_export_png)
    val exportJsonTitle = stringResource(R.string.character_action_export_json)
    val compatibilityTitle = stringResource(R.string.character_detail_compatibility_title)
    val compatibilitySummary = if (store.compatibilityWarnings.isNotEmpty()) {
        pluralStringResource(
            R.plurals.character_detail_compatibility_summary,
            store.compatibilityWarnings.size,
            store.compatibilityWarnings.size,
        )
    } else ""
    val deleteCharacterTitle = stringResource(R.string.character_action_delete)
    val deleteConfirmText = stringResource(R.string.action_delete)
    val closeText = stringResource(R.string.action_close)
    val deleteMessage = profile?.let {
        stringResource(R.string.character_delete_confirm_message, it.card.name)
    }.orEmpty()
    val activePreview = preview ?: retainedPreview
    val activePreviewTitle = activePreview?.title?.resolve().orEmpty()

    EtaScaffoldPage(
        title = "",
        onBack = onBack,
        overlay = {
            EtaConfirmDialog(
                show = showDeleteConfirm && profile != null,
                title = deleteCharacterTitle,
                description = deleteMessage,
                confirmText = deleteConfirmText,
                onConfirm = {
                    showDeleteConfirm = false
                    store.delete(id) { onBack() }
                },
                onDismiss = { showDeleteConfirm = false },
                confirmEnabled = !store.busy && profile != null,
                destructive = true,
            )
            EtaNoticeDialog(
                show = preview != null,
                title = activePreviewTitle,
                description = activePreview?.text.orEmpty(),
                confirmText = closeText,
                onConfirm = { preview = null },
                onDismiss = { preview = null },
            )
        },
    ) {
        if (profile == null) {
            item { CharacterPageMessage(loadStateText) }
            return@EtaScaffoldPage
        }
        item(key = "hero") {
            CharacterHero(
                profile = profile,
                busy = store.busy,
                onChangeAvatar = { avatarPicker.launch("image/*") },
                onToggleFavorite = { store.toggleFavorite(id) },
                onStart = { store.startConversation(id, onStart) },
                onReadDescription = {
                    preview = CharacterTextPreview(
                        CharacterPreviewTitle.Description,
                        CharacterMacros.expand(profile.card.description, profile.card, userName),
                    )
                },
                userName = userName,
            )
        }
        item(key = "persona") {
            EtaCard(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m)) {
                EtaSwitchItem(
                    title = usePersonaTitle,
                    summary = personaNameSummary,
                    checked = store.usePersona,
                    onCheckedChange = { store.usePersona = it },
                )
                EtaNavItem(title = editPersonaTitle, onClick = { onNavigate(AppRoute.CharacterPersona) })
            }
        }
        item(key = "greetings") {
            EtaSectionHeader(greetingsSectionTitle)
            val greetings = remember(profile.card, userName) {
                (listOf(profile.card.firstMessage) + profile.card.alternateGreetings)
                    .map { CharacterMacros.expand(it, profile.card, userName) }
            }
            GreetingPager(
                greetings = greetings,
                selected = store.greetingIndex,
                onSelect = { store.greetingIndex = it },
                onRead = { index -> preview = CharacterTextPreview(CharacterPreviewTitle.Greeting(index), greetings[index]) },
            )
        }
        item(key = "management") {
            EtaSectionHeader(manageSectionTitle)
            EtaCard(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m)) {
                EtaNavItem(title = editCharacterTitle, enabled = !store.busy, onClick = {
                    store.prepareEditor(id)
                    onNavigate(AppRoute.CharacterEditor(id))
                })
                EtaNavItem(title = memoryTitle, summary = memorySummary, onClick = {
                    onNavigate(AppRoute.CharacterMemory(id))
                })
                EtaNavItem(title = duplicateTitle, enabled = !store.busy, onClick = {
                    store.duplicate(id) { onNavigate(AppRoute.CharacterDetail(it)) }
                })
                EtaNavItem(
                    title = exportPngTitle,
                    enabled = !store.busy,
                    onClick = { pngExporter.launch(characterExportName(profile.card.name, "png", exportFallbackName)) },
                )
                EtaNavItem(
                    title = exportJsonTitle,
                    enabled = !store.busy,
                    onClick = { jsonExporter.launch(characterExportName(profile.card.name, "json", exportFallbackName)) },
                )
            }
        }
        if (store.compatibilityWarnings.isNotEmpty()) {
            item(key = "compatibility") {
                EtaCard(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m)) {
                    EtaNavItem(
                        title = compatibilityTitle,
                        summary = compatibilitySummary,
                        onClick = { showCompatibility = !showCompatibility },
                    )
                    if (showCompatibility) {
                        store.compatibilityWarnings.forEach { warning ->
                            EtaText(
                                text = warning,
                                style = Eta.typography.body1,
                                color = Eta.colors.mutedForeground,
                                modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                            )
                        }
                    }
                }
            }
        }
        item(key = "danger") {
            EtaCard(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m)) {
                EtaButton(
                    text = stringResource(R.string.character_action_delete),
                    onClick = { showDeleteConfirm = true },
                    enabled = !store.busy,
                    variant = EtaButtonVariant.Destructive,
                    fillWidth = true,
                )
            }
        }
    }
}

private fun characterExportName(name: String, extension: String, fallbackBaseName: String): String {
    val basename = name.map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }
        .joinToString("").trim().trimEnd('.').take(64).ifBlank { fallbackBaseName }
    return "$basename.$extension"
}
