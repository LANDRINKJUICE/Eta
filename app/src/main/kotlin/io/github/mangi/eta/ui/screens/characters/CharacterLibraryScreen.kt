package io.github.mangi.eta.ui.screens.characters

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SportsBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.roleplay.CharacterProfile
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSkeleton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.EtaTextField
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.state.CharacterLibraryStore

internal val CharacterCardPadding = EtaSpacing.m
private val CharacterGridSpacing = EtaSpacing.m

@Composable
internal fun CharacterLibraryScreen(
    store: CharacterLibraryStore,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) store.importCard(uri) { onNavigate(AppRoute.CharacterDetail(it)) }
    }
    val importCard = {
        importer.launch(arrayOf("image/png", "application/json", "text/plain", "application/octet-stream"))
    }
    val createCharacter = {
        store.prepareEditor(null)
        onNavigate(AppRoute.CharacterEditor())
    }
    val rows = remember(store.characters, store.query) {
        val showAddTile = store.query.isBlank() && store.characters.isNotEmpty()
        val tiles: List<CharacterProfile?> = store.filteredCharacters + if (showAddTile) listOf(null) else emptyList()
        tiles.chunked(2)
    }
    val searchState = rememberDraftTextFieldState(store.query) { store.query = it }

    val libraryTitle = stringResource(R.string.character_library_title)
    val importCardDesc = stringResource(R.string.character_action_import_card)
    val createCharacterText = stringResource(R.string.character_action_create)
    val searchHint = stringResource(R.string.character_library_search_hint)
    val emptyTitle = stringResource(R.string.character_library_empty_title)
    val emptySummary = stringResource(R.string.character_library_empty_summary)
    val restoreDefaultText = stringResource(R.string.character_action_restore_default)
    val noResultsTitle = stringResource(R.string.character_library_no_results_title)
    val noResultsSummary = stringResource(R.string.character_library_no_results_summary)
    val mineSectionTitle = stringResource(R.string.character_library_section_mine)
    val personaTitle = stringResource(R.string.character_persona_title)
    val personaSummary = stringResource(R.string.character_persona_entry_summary)

    EtaScaffoldPage(
        title = libraryTitle,
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.FileUpload,
                contentDescription = importCardDesc,
                enabled = !store.busy,
                onClick = importCard,
            )
            Spacer(Modifier.width(EtaSpacing.s))
            EtaIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = createCharacterText,
                enabled = !store.busy,
                onClick = createCharacter,
            )
        },
    ) {
        item(key = "search") {
            EtaTextField(
                state = searchState,
                label = searchHint,
                placeholder = searchHint,
                imeAction = ImeAction.Search,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CharacterCardPadding)
                    .padding(top = EtaSpacing.xs, bottom = EtaSpacing.m),
            )
        }
        when {
            (store.isLoadingLibrary || store.busy) && store.characters.isEmpty() -> {
                item(key = "loading") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CharacterCardPadding),
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    ) {
                        repeat(3) {
                            EtaSkeleton(
                                modifier = Modifier.fillMaxWidth().height(EtaDimens.itemMinHeightTwoLine),
                                shape = EtaShapes.large,
                            )
                        }
                    }
                }
            }
            store.characters.isEmpty() -> {
                item(key = "empty-library") {
                    EtaEmptyState(
                        title = emptyTitle,
                        description = emptySummary,
                        icon = Icons.Rounded.SportsBar,
                        action = {
                            Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m)) {
                                EtaTextButton(
                                    text = restoreDefaultText,
                                    onClick = { store.restoreDefaultCharacter() },
                                    enabled = !store.busy,
                                )
                                EtaButton(
                                    text = createCharacterText,
                                    onClick = createCharacter,
                                )
                            }
                        },
                    )
                }
            }
            store.filteredCharacters.isEmpty() -> {
                item(key = "empty-search") {
                    EtaEmptyState(
                        title = noResultsTitle,
                        description = noResultsSummary,
                        icon = Icons.Rounded.SearchOff,
                    )
                }
            }
        }
        items(rows, key = { row -> row.joinToString("|") { it?.id ?: "add" } }) { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CharacterCardPadding)
                    .padding(bottom = CharacterGridSpacing),
                horizontalArrangement = Arrangement.spacedBy(CharacterGridSpacing),
            ) {
                row.forEach { profile ->
                    if (profile == null) {
                        CharacterAddTile(
                            enabled = !store.busy,
                            onCreate = createCharacter,
                            onImport = importCard,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        CharacterPortraitCard(
                            profile = profile,
                            onClick = { if (!store.busy) onNavigate(AppRoute.CharacterDetail(profile.id)) },
                            onToggleFavorite = { store.toggleFavorite(profile.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item(key = "persona") {
            EtaSectionHeader(mineSectionTitle)
            EtaCard(modifier = Modifier.padding(horizontal = EtaSpacing.m).padding(bottom = EtaSpacing.m)) {
                EtaNavItem(
                    title = personaTitle,
                    summary = personaSummary,
                    onClick = { onNavigate(AppRoute.CharacterPersona) },
                )
            }
        }
    }
}

@Composable
internal fun CharacterPageMessage(text: String) {
    EtaText(
        text = text,
        style = Eta.typography.body1,
        modifier = Modifier.fillMaxWidth().padding(horizontal = EtaSpacing.l).padding(bottom = EtaSpacing.m),
        color = Eta.colors.mutedForeground,
    )
}
