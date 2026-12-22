package io.github.mangi.eta.ui.screens.imagegen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.GeneratedImageRecord
import io.github.mangi.eta.agent.imagegen.GeneratedImageStore
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.chat.rememberChatImageBitmap
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ImageGenGalleryScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val previewer = LocalChatImagePreviewer.current
    var records by remember { mutableStateOf<List<GeneratedImageRecord>>(emptyList()) }
    var totalBytes by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var feedback by remember { mutableStateOf<Pair<String, EtaInfoTone>?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<GeneratedImageRecord?>(null) }
    var retainedDelete by remember { mutableStateOf<GeneratedImageRecord?>(null) }
    if (pendingDelete != null) retainedDelete = pendingDelete
    val itemBounds = remember { mutableStateMapOf<Int, Rect>() }

    fun reload() {
        scope.launch {
            loading = true
            try {
                val (list, bytes) = withContext(Dispatchers.IO) {
                    GeneratedImageStore.listRecords(context) to GeneratedImageStore.totalStorageBytes(context)
                }
                records = list
                totalBytes = bytes
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    val imagePaths = remember(records) { records.map { it.filePath } }
    val openAt: (Int) -> Unit = { idx ->
        previewer?.open(
            images = imagePaths,
            initialIndex = idx,
            groupKey = "image_gen_gallery",
            sourceBoundsProvider = { page -> itemBounds[page] },
            sourceCornerRadius = EtaDimens.checkboxSize,
        )
    }

    val deleteSingle: (GeneratedImageRecord) -> Unit = { rec ->
        feedback = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) { GeneratedImageStore.deleteRecord(context, rec.filePath) }
            pendingDelete = null
            reload()
            val msg = resources.getString(
                if (ok) R.string.imagegen_gallery_deleted else R.string.imagegen_gallery_delete_failed,
            )
            // 删除结果与失败原因留在页面上，Toast 一闪而过无法复核。
            feedback = msg to if (ok) EtaInfoTone.Success else EtaInfoTone.Danger
        }
    }

    val clearAll: () -> Unit = {
        feedback = null
        scope.launch {
            val count = withContext(Dispatchers.IO) { GeneratedImageStore.clearAll(context) }
            confirmClearAll = false
            reload()
            val msg = if (count > 0) {
                resources.getQuantityString(R.plurals.imagegen_gallery_cleared, count, count)
            } else {
                resources.getString(R.string.imagegen_gallery_nothing_to_clear)
            }
            feedback = msg to if (count > 0) EtaInfoTone.Success else EtaInfoTone.Info
        }
    }

    val rows = remember(records) { records.chunked(2) }
    val loadingVisible = rememberEtaDelayedLoading(loading)

    EtaScaffoldPage(
        title = stringResource(R.string.image_gen_gallery_title),
        onBack = onBack,
        actions = {
            if (records.isNotEmpty()) {
                EtaIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.imagegen_gallery_clear_all_desc),
                    onClick = { confirmClearAll = true },
                )
            }
        },
        overlay = {
            EtaConfirmDialog(
                show = confirmClearAll,
                title = stringResource(R.string.imagegen_gallery_clear_title),
                description = pluralStringResource(
                    R.plurals.imagegen_gallery_clear_message,
                    records.size,
                    records.size,
                    formatImageStorageSize(totalBytes),
                ),
                confirmText = stringResource(R.string.imagegen_action_clear),
                destructive = true,
                onConfirm = clearAll,
                onDismiss = { confirmClearAll = false },
            )
            val activeDelete = pendingDelete ?: retainedDelete
            EtaConfirmDialog(
                show = pendingDelete != null,
                title = stringResource(R.string.imagegen_gallery_delete_title),
                description = stringResource(R.string.imagegen_gallery_delete_message),
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                confirmEnabled = activeDelete != null,
                onConfirm = { activeDelete?.let(deleteSingle) },
                onDismiss = { pendingDelete = null },
            )
        },
    ) {
        feedback?.let { (message, tone) ->
            item(key = "feedback") {
                EtaInfoBar(
                    text = message,
                    tone = tone,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(top = EtaSpacing.s),
                )
            }
        }
        when {
            loading -> if (loadingVisible) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = EtaSpacing.xxxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator()
                    }
                }
            }
            records.isEmpty() -> {
                item(key = "empty") {
                    EtaEmptyState(
                        icon = Icons.Rounded.PhotoLibrary,
                        title = stringResource(R.string.imagegen_gallery_empty_title),
                        description = stringResource(R.string.imagegen_gallery_empty_summary),
                    )
                }
            }
            else -> {
                item(key = "summary") {
                    EtaText(
                        text = pluralStringResource(
                            R.plurals.imagegen_gallery_header_summary,
                            records.size,
                            records.size,
                            formatImageStorageSize(totalBytes),
                        ),
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                    )
                }
                items(rows.size, key = { idx -> rows[idx].first().id }) { rowIdx ->
                    val rowItems = rows[rowIdx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    ) {
                        rowItems.forEachIndexed { colIdx, item ->
                            val globalIdx = rowIdx * 2 + colIdx
                            GalleryImageTile(
                                record = item,
                                index = globalIdx,
                                modifier = Modifier.weight(1f),
                                onBoundsChanged = { itemBounds[globalIdx] = it },
                                onClick = { openAt(globalIdx) },
                                onDelete = { pendingDelete = item },
                            )
                        }
                        if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryImageTile(
    record: GeneratedImageRecord,
    index: Int,
    modifier: Modifier = Modifier,
    onBoundsChanged: (Rect) -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val previewer = LocalChatImagePreviewer.current
    val bitmap = rememberChatImageBitmap(record.filePath, maxDimensionPx = 560)
    val tileInteraction = remember { MutableInteractionSource() }
    val tilePressed by tileInteraction.collectIsPressedAsState()
    val tileScale = rememberEtaPressScale(tilePressed)
    val deleteInteraction = remember { MutableInteractionSource() }
    val deletePressed by deleteInteraction.collectIsPressedAsState()
    val deleteScale = rememberEtaPressScale(deletePressed)
    val deleteBackground = rememberEtaPressedColor(
        pressed = deletePressed,
        resting = Eta.colors.popover.copy(alpha = 0.85f),
        pressedColor = Eta.colors.accent,
    )
    val dateLabel = remember(record.createdAt) {
        SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(record.createdAt))
    }
    Column(
        modifier = modifier
            .clip(EtaShapes.large)
            .background(Eta.colors.card),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) onBoundsChanged(coords.boundsInWindow())
                }
                .clickable(
                    interactionSource = tileInteraction,
                    indication = null,
                    onClick = onClick,
                )
                .graphicsLayer {
                    alpha = if (previewer?.isPresenting("image_gen_gallery", index) == true) 0f else 1f
                    scaleX = tileScale
                    scaleY = tileScale
                },
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = record.prompt.ifBlank { stringResource(R.string.imagegen_generated_image_desc) },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(EtaSpacing.s)
                    .size(EtaDimens.touchTarget)
                    .clickable(
                        interactionSource = deleteInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onDelete,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaDimens.touchTarget)
                        .graphicsLayer { scaleX = deleteScale; scaleY = deleteScale }
                        .clip(EtaShapes.full)
                        .background(deleteBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    val deleteImageDesc = stringResource(R.string.imagegen_gallery_delete_image_desc)
                    EtaIcon(
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = deleteImageDesc,
                        tint = Eta.colors.primaryForeground,
                        size = EtaDimens.iconSmall,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.s),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
        ) {
            EtaText(
                text = record.prompt.ifBlank { stringResource(R.string.imagegen_gallery_no_prompt) },
                style = Eta.typography.caption1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            EtaText(
                text = listOfNotNull(
                    record.model.takeIf { it.isNotBlank() },
                    dateLabel,
                ).joinToString(" · "),
                style = Eta.typography.caption2,
                color = Eta.colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
