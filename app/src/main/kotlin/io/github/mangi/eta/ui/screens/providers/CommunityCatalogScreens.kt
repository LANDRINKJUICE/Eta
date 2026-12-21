package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.data.provider.CommunityCatalog
import io.github.mangi.eta.data.provider.CommunityCatalogProvider
import io.github.mangi.eta.data.provider.CommunityCatalogSource
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaCheckbox
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.model.formatCompactTokenCount
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.state.CommunityCatalogStore
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CommunityCatalogScreen(
    store: CommunityCatalogStore,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val queryState = rememberDraftTextFieldState(query) { query = it }
    val providerSearchLabel = stringResource(R.string.catalog_i18n_search_providers)
    val catalog = store.catalog
    val providers = remember(catalog, query) {
        val term = query.trim()
        catalog?.providers.orEmpty().filter { provider ->
            term.isEmpty() ||
                provider.name.contains(term, ignoreCase = true) ||
                provider.id.contains(term, ignoreCase = true) ||
                provider.baseUrl.contains(term, ignoreCase = true)
        }
    }

    LaunchedEffect(Unit) { store.openCatalog() }

    EtaScaffoldPage(
        title = stringResource(R.string.catalog_i18n_title),
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.catalog_i18n_refresh),
                enabled = !store.loading && !store.refreshing,
                onClick = store::refresh,
            )
        },
    ) {
        item(key = "search") {
            EtaField(
                label = providerSearchLabel,
                modifier = Modifier.padding(
                    horizontal = EtaDimens.pageHorizontalPadding,
                    vertical = EtaSpacing.s,
                ),
            ) {
                EtaInputField(state = queryState, label = providerSearchLabel)
            }
        }

        item(key = "catalog_status") {
            ProviderSection(title = stringResource(R.string.catalog_i18n_status_section)) {
                EtaInfoItem(
                    title = stringResource(R.string.catalog_i18n_community_title),
                    summary = stringResource(R.string.catalog_i18n_community_privacy),
                )
                EtaInfoItem(
                    title = stringResource(R.string.catalog_i18n_candidate_title),
                    summary = stringResource(R.string.catalog_i18n_candidate_summary),
                )
                EtaInfoItem(
                    title = catalog?.sourceLabel() ?: stringResource(
                        if (store.loading) R.string.catalog_i18n_loading_local else R.string.catalog_i18n_unavailable,
                    ),
                    summary = catalog?.let { catalogSummary(it) },
                )
                if (store.refreshing) {
                    EtaInfoItem(title = stringResource(R.string.catalog_i18n_updating_online))
                }
                store.refreshError?.let { error ->
                    EtaInfoItem(
                        title = stringResource(R.string.catalog_i18n_update_failed),
                        summary = if (catalog != null) {
                            stringResource(R.string.catalog_i18n_update_failed_fallback, error)
                        } else {
                            error
                        },
                    )
                }
                if (store.loadError && catalog == null) {
                    EtaInfoItem(
                        title = stringResource(R.string.catalog_i18n_local_load_failed),
                        summary = stringResource(R.string.catalog_i18n_local_load_failed_summary),
                    )
                }
            }
        }

        item(key = "results_title") {
            EtaSectionHeader(text = stringResource(R.string.catalog_i18n_importable_providers, providers.size))
        }
        if (catalog == null && store.loading) {
            item(key = "loading") { CatalogLoadingState() }
        } else if (providers.isEmpty()) {
            item(key = "empty") {
                EtaEmptyState(
                    icon = if (catalog == null) Icons.Rounded.CloudOff else Icons.Rounded.SearchOff,
                    title = stringResource(
                        if (catalog == null) R.string.catalog_i18n_empty_no_catalog else R.string.catalog_i18n_empty_no_match,
                    ),
                    description = stringResource(
                        if (catalog == null) R.string.catalog_i18n_empty_no_catalog_summary else R.string.catalog_i18n_empty_no_match_summary,
                    ),
                )
            }
        } else {
            item(key = "provider_results") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    providers.forEach { provider ->
                        val modelsCountText = pluralStringResource(
                            R.plurals.catalog_i18n_importable_models_count,
                            provider.models.size,
                            provider.models.size,
                        )
                        EtaNavItem(
                            title = provider.name,
                            summary = "${provider.baseUrl}\n$modelsCountText",
                            onClick = { onNavigate(AppRoute.CommunityCatalogProvider(provider.id)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommunityCatalogProviderScreen(
    catalogId: String,
    store: CommunityCatalogStore,
    onImported: (String) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable(catalogId) { mutableStateOf("") }
    val queryState = rememberDraftTextFieldState(query) { query = it }
    val modelSearchLabel = stringResource(R.string.catalog_i18n_search_models)
    var selectedIds by rememberSaveable(catalogId) { mutableStateOf(arrayListOf<String>()) }
    var importErrorRes by remember { mutableStateOf<Int?>(null) }
    var importInFlight by remember { mutableStateOf(false) }
    var selection by remember(catalogId) { mutableStateOf<CommunityCatalogProvider?>(null) }
    val provider = selection ?: store.catalog?.providers?.firstOrNull { it.id == catalogId }
    val filteredModels = remember(provider, query) {
        val term = query.trim()
        provider?.models.orEmpty().filter { model ->
            term.isEmpty() ||
                model.displayName.contains(term, ignoreCase = true) ||
                model.modelId.contains(term, ignoreCase = true)
        }
    }

    LaunchedEffect(catalogId) { store.ensureLoaded() }
    LaunchedEffect(provider) {
        if (selection == null && provider != null) selection = provider
    }
    val canImport = provider != null && selectedIds.isNotEmpty() && !importInFlight && !store.importing
    val onImport: () -> Unit = {
        val chosen = provider
        if (chosen != null && !importInFlight) {
            importInFlight = true
            importErrorRes = null
            scope.launch {
                try {
                    val addedId = store.importProvider(chosen, selectedIds.toSet())
                    onImported(addedId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IllegalArgumentException) {
                    importErrorRes = R.string.catalog_i18n_selection_expired
                } catch (_: Throwable) {
                    importErrorRes = R.string.catalog_i18n_save_provider_failed
                } finally {
                    importInFlight = false
                }
            }
        }
    }

    EtaScaffoldPage(
        title = provider?.name ?: stringResource(R.string.catalog_i18n_select_models),
        onBack = onBack,
        actions = {
            EtaButton(
                text = stringResource(R.string.catalog_i18n_import_count, selectedIds.size),
                enabled = canImport,
                loading = importInFlight,
                loadingText = stringResource(R.string.ui_misc_saving),
                onClick = onImport,
            )
        },
    ) {
        if (provider == null) {
            item(key = "missing") {
                if (store.loading) {
                    CatalogLoadingState()
                } else {
                    EtaEmptyState(
                        icon = Icons.Rounded.CloudOff,
                        title = stringResource(R.string.catalog_i18n_provider_not_found),
                        description = stringResource(R.string.catalog_i18n_provider_not_found_summary),
                    )
                }
            }
            return@EtaScaffoldPage
        }

        item(key = "provider") {
            ProviderSection(title = stringResource(R.string.catalog_i18n_provider_section)) {
                EtaInfoItem(
                    title = stringResource(R.string.catalog_i18n_field_name),
                    summary = provider.name,
                )
                Column(
                    modifier = Modifier.padding(
                        horizontal = EtaSpacing.l,
                        vertical = EtaSpacing.m,
                    ),
                ) {
                    EtaText(
                        text = "Base URL",
                        style = Eta.typography.body1Strong,
                    )
                    SelectionContainer {
                        EtaText(
                            text = provider.baseUrl,
                            style = Eta.typography.body1,
                            color = Eta.colors.mutedForeground,
                            modifier = Modifier.padding(top = EtaSpacing.xxs),
                        )
                    }
                }
            }
        }
        importErrorRes?.let { errorRes ->
            item(key = "import_error") {
                EtaInfoBar(
                    text = stringResource(errorRes),
                    tone = EtaInfoTone.Danger,
                    modifier = Modifier.padding(
                        horizontal = EtaDimens.pageHorizontalPadding,
                        vertical = EtaSpacing.xs,
                    ),
                )
            }
        }
        item(key = "model_search") {
            EtaField(
                label = modelSearchLabel,
                modifier = Modifier.padding(
                    horizontal = EtaDimens.pageHorizontalPadding,
                    vertical = EtaSpacing.s,
                ),
            ) {
                EtaInputField(state = queryState, label = modelSearchLabel)
            }
        }
        item(key = "models_title") {
            val visibleIds = remember(filteredModels) { filteredModels.mapTo(mutableSetOf()) { it.modelId } }
            val allVisibleSelected = visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)
            val title = if (selectedIds.isEmpty()) {
                stringResource(R.string.catalog_i18n_models_count, filteredModels.size)
            } else {
                stringResource(R.string.catalog_i18n_models_selected, selectedIds.size, provider.models.size)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                EtaText(
                    text = title,
                    style = Eta.typography.caption1Strong,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = EtaSpacing.s),
                )
                if (filteredModels.isNotEmpty()) {
                    EtaTextButton(
                        text = stringResource(
                            if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2,
                        ),
                        enabled = !store.importing,
                        onClick = {
                            selectedIds = if (allVisibleSelected) {
                                ArrayList(selectedIds.filterNot { it in visibleIds })
                            } else {
                                ArrayList((selectedIds + visibleIds).distinct())
                            }
                        },
                    )
                }
            }
        }
        if (filteredModels.isEmpty()) {
            item(key = "empty_models") {
                EtaEmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.catalog_i18n_no_matching_models),
                )
            }
        } else {
            item(key = "model_results") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    filteredModels.forEach { model ->
                        val contextLabel = stringResource(
                            R.string.catalog_i18n_context_tokens,
                            formatCompactTokenCount(model.contextWindow),
                        )
                        val summary = buildString {
                            append(model.modelId)
                            append(" · ")
                            append(contextLabel)
                            model.releaseDate?.let { append(" · "); append(it) }
                        }
                        val checked = model.modelId in selectedIds
                        EtaInfoItem(
                            title = model.displayName,
                            summary = summary,
                            enabled = !store.importing,
                            endActions = {
                                EtaCheckbox(
                                    checked = checked,
                                    enabled = !store.importing,
                                    onCheckedChange = { value ->
                                        selectedIds = if (value) {
                                            ArrayList(selectedIds + model.modelId)
                                        } else {
                                            ArrayList(selectedIds.filterNot { it == model.modelId })
                                        }
                                    },
                                )
                            },
                            onClick = {
                                if (!store.importing) {
                                    selectedIds = if (checked) {
                                        ArrayList(selectedIds.filterNot { it == model.modelId })
                                    } else {
                                        ArrayList(selectedIds + model.modelId)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogLoadingState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = EtaSpacing.xxxl),
        contentAlignment = Alignment.Center,
    ) {
        EtaProgressIndicator()
    }
}

@Composable
private fun CommunityCatalog.sourceLabel(): String = stringResource(
    when (source) {
        CommunityCatalogSource.SNAPSHOT -> R.string.catalog_i18n_source_snapshot
        CommunityCatalogSource.CACHE -> R.string.catalog_i18n_source_cache
        CommunityCatalogSource.ONLINE -> R.string.catalog_i18n_source_online
    },
)

@Composable
private fun catalogSummary(catalog: CommunityCatalog): String {
    val updated = catalog.fetchedAt?.let { timestamp ->
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))
    }
    val providersCount = pluralStringResource(
        R.plurals.catalog_i18n_providers_count,
        catalog.providers.size,
        catalog.providers.size,
    )
    val updatedLabel = updated?.let { stringResource(R.string.catalog_i18n_updated_at, it) }
    return listOfNotNull(providersCount, updatedLabel).joinToString(" · ")
}
