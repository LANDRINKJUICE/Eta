package io.github.mangi.eta.ui.screens.backup

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.core.safeStackTrace
import io.github.mangi.eta.data.repository.backup.EtaBackupSummary
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DataBackupScreen(
    context: Context,
    onBack: () -> Unit,
    onExport: suspend (OutputStream) -> EtaBackupSummary,
    onImport: suspend (InputStream) -> EtaBackupSummary,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Pair<String, EtaInfoTone>?>(null) }

    fun showFailure(throwable: Throwable) {
        if (throwable is CancellationException) throw throwable
        AndroidAgentLogger.error("Agent backup UI failed: type=${throwable.safeLogType()}\n${throwable.safeStackTrace()}")
        // Toast 一闪而过：导出/导入失败必须留在页面上，用户才有机会看清并重试。
        feedback = (throwable.message ?: context.getString(R.string.data_backup_failed)) to EtaInfoTone.Danger
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        feedback = null
        scope.launch {
            busy = true
            try {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error(context.getString(R.string.data_backup_file_open_failed))
                val summary = output.use { onExport(it) }
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.data_backup_exported,
                        summary.conversationCount,
                        summary.providerCount,
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (throwable: Throwable) {
                showFailure(throwable)
            } finally {
                busy = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            showImportDialog = true
        }
    }

    val confirmImportText = if (busy) {
        stringResource(R.string.data_backup_working)
    } else {
        stringResource(R.string.action_import)
    }
    val onDismissImport: () -> Unit = {
        if (!busy) {
            showImportDialog = false
            pendingImportUri = null
        }
    }
    val onConfirmImport: () -> Unit = {
        val uri = pendingImportUri
        if (uri != null) {
            showImportDialog = false
            feedback = null
            scope.launch {
                busy = true
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error(context.getString(R.string.data_backup_file_open_failed))
                    val summary = input.use { onImport(it) }
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.data_backup_imported,
                            summary.conversationCount,
                            summary.providerCount,
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (throwable: Throwable) {
                    showFailure(throwable)
                } finally {
                    pendingImportUri = null
                    busy = false
                }
            }
        }
    }

    EtaScaffoldPage(
        title = stringResource(R.string.data_backup_title),
        onBack = onBack,
        overlay = {
            EtaConfirmDialog(
                show = showImportDialog,
                title = stringResource(R.string.data_backup_import_confirm_title),
                description = stringResource(R.string.data_backup_import_confirm_summary),
                confirmText = confirmImportText,
                confirmEnabled = !busy,
                confirmLoading = busy,
                destructive = true,
                onConfirm = onConfirmImport,
                onDismiss = onDismissImport,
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
        item(key = "warning") {
            // InfoBar 自带语义底 + 边框，不再套一层 EtaCard（卡片套卡片、线套线）。
            EtaInfoBar(
                text = stringResource(R.string.data_backup_warning_title) +
                    "\n" + stringResource(R.string.data_backup_warning_summary),
                tone = EtaInfoTone.Warning,
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
            )
        }
        item(key = "actions") {
            EtaSectionHeader(text = stringResource(R.string.data_backup_actions))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                Column(
                    modifier = Modifier.padding(EtaDimens.cardContentPadding),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                ) {
                    // 两个动作并排一行、各自等宽，不再是两块铺满整行的灰砖。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    ) {
                        EtaButton(
                            text = stringResource(R.string.data_backup_export),
                            onClick = { exportLauncher.launch(defaultBackupFileName()) },
                            enabled = !busy,
                            loading = busy,
                            loadingText = stringResource(R.string.data_backup_working),
                            variant = EtaButtonVariant.Primary,
                            fillWidth = true,
                            modifier = Modifier.weight(1f),
                        )
                        EtaButton(
                            text = stringResource(R.string.data_backup_import),
                            onClick = {
                                importLauncher.launch(arrayOf("application/json", "text/plain"))
                            },
                            enabled = !busy,
                            variant = EtaButtonVariant.Outline,
                            fillWidth = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            // 进度提示放在动作卡片外：InfoBar 自带底色+边框，套进卡片会线套线。
            if (busy) {
                EtaInfoBar(
                    text = stringResource(R.string.data_backup_working),
                    tone = EtaInfoTone.Info,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                )
            }
        }
    }
}

private fun defaultBackupFileName(): String =
    "Eta-backup-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.eta-backup.json"
