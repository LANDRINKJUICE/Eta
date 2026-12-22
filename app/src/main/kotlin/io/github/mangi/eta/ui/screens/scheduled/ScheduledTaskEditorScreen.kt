package io.github.mangi.eta.ui.screens.scheduled

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.scheduler.ScheduledTaskScheduleCalculator
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.ScheduledTask
import io.github.mangi.eta.data.model.ScheduledTaskCapabilities
import io.github.mangi.eta.data.model.ScheduledTaskDeliveryMode
import io.github.mangi.eta.data.model.ScheduledTaskMisfirePolicy
import io.github.mangi.eta.data.model.ScheduledTaskPresets
import io.github.mangi.eta.data.model.ScheduledTaskQuietHours
import io.github.mangi.eta.data.model.ScheduledTaskSchedule
import io.github.mangi.eta.data.model.ScheduledTaskSessionMode
import io.github.mangi.eta.data.model.ScheduledTaskTriggerKind
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.repository.ScheduledTaskRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaChip
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogFooter
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaModelPickerSheet
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun ScheduledTaskEditorScreen(
    taskId: String? = null,
    presetId: String? = null,
    onSaved: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val isEditing = !taskId.isNullOrBlank()
    val preset = remember(presetId) { ScheduledTaskPresets.find(presetId) }

    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)

    var loadedExisting by remember(taskId) { mutableStateOf<ScheduledTask?>(null) }
    var initialized by remember(taskId, presetId) { mutableStateOf(false) }

    val presetDefaultName = preset?.let { stringResource(it.defaultNameRes) }.orEmpty()
    val presetPrompt = preset?.let { stringResource(it.promptRes) }.orEmpty()
    val nameState = remember(taskId, presetId) { TextFieldState(presetDefaultName) }
    val promptState = remember(taskId, presetId) { TextFieldState(presetPrompt) }
    var triggerKind by remember { mutableStateOf(preset?.schedule?.kind ?: ScheduledTaskTriggerKind.DAILY) }
    var hour by remember { mutableIntStateOf(preset?.schedule?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(preset?.schedule?.minute ?: 0) }
    var daysOfWeek by remember { mutableStateOf(preset?.schedule?.daysOfWeek ?: setOf(1, 2, 3, 4, 5)) }
    var intervalMinutes by remember { mutableIntStateOf(preset?.schedule?.intervalMinutes ?: 120) }
    var onceDelayMinutes by remember { mutableIntStateOf(60) }
    var onceTriggerAtMs by remember { mutableLongStateOf(System.currentTimeMillis() + 60 * 60_000L) }
    val cronExpressionState = remember { TextFieldState("0 9 * * 1-5") }
    var deliveryMode by remember { mutableStateOf(preset?.deliveryMode ?: ScheduledTaskDeliveryMode.ALWAYS) }
    var showRunningNotification by remember { mutableStateOf(false) }
    var sessionMode by remember { mutableStateOf(preset?.sessionMode ?: ScheduledTaskSessionMode.ISOLATED) }
    var misfirePolicy by remember { mutableStateOf(ScheduledTaskMisfirePolicy.RUN_ONCE_WITHIN_WINDOW) }
    var quietHoursEnabled by remember { mutableStateOf(false) }
    var selectedModelId by remember { mutableStateOf<String?>(null) }
    var selectedReasoningEffort by remember { mutableStateOf<String?>(null) }
    var capabilities by remember { mutableStateOf(preset?.capabilities ?: ScheduledTaskCapabilities()) }
    var timeoutSeconds by remember { mutableIntStateOf(ScheduledTask.DEFAULT_TIMEOUT_SECONDS) }

    var showAdvanced by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    LaunchedEffect(taskId) {
        if (!taskId.isNullOrBlank()) {
            val existing = withContext(Dispatchers.IO) {
                ScheduledTaskRepository.getTask(taskId, context)
            }
            if (existing != null) {
                loadedExisting = existing
                nameState.setTextAndPlaceCursorAtEnd(existing.name)
                promptState.setTextAndPlaceCursorAtEnd(existing.prompt)
                triggerKind = existing.schedule.kind
                hour = existing.schedule.hour
                minute = existing.schedule.minute
                daysOfWeek = existing.schedule.daysOfWeek
                intervalMinutes = existing.schedule.intervalMinutes
                existing.schedule.triggerAtEpochMs?.let { onceTriggerAtMs = it }
                cronExpressionState.setTextAndPlaceCursorAtEnd(existing.schedule.cronExpression.ifBlank { "0 9 * * 1-5" })
                deliveryMode = existing.deliveryMode
                showRunningNotification = existing.showRunningNotification
                sessionMode = existing.sessionMode
                misfirePolicy = existing.misfirePolicy
                quietHoursEnabled = existing.quietHours.enabled
                selectedModelId = existing.modelId
                selectedReasoningEffort = existing.reasoningEffort
                capabilities = existing.capabilities
                timeoutSeconds = existing.timeoutSeconds
            }
        }
        initialized = true
    }

    val currentSchedule = remember(
        triggerKind, hour, minute, daysOfWeek, intervalMinutes, onceTriggerAtMs, cronExpressionState.text
    ) {
        ScheduledTaskSchedule(
            kind = triggerKind,
            triggerAtEpochMs = if (triggerKind == ScheduledTaskTriggerKind.ONCE) onceTriggerAtMs else null,
            hour = hour,
            minute = minute,
            daysOfWeek = daysOfWeek,
            intervalMinutes = intervalMinutes,
            cronExpression = cronExpressionState.text.toString().trim(),
        )
    }

    val previewNowMs = remember(currentSchedule, quietHoursEnabled) { System.currentTimeMillis() }
    val previewQuietHours = remember(quietHoursEnabled) { ScheduledTaskQuietHours(enabled = quietHoursEnabled) }
    val scheduleError = ScheduledTaskScheduleCalculator.validateSchedule(currentSchedule, previewNowMs)
    val nextRunTimestamp = remember(currentSchedule, previewNowMs, previewQuietHours, scheduleError) {
        if (scheduleError != null) {
            null
        } else {
            ScheduledTaskScheduleCalculator.computeNextRunAt(
                schedule = currentSchedule,
                afterMs = previewNowMs,
                quietHours = previewQuietHours,
            )
        }
    }
    val nextRunPreview = scheduleError
        ?: stringResource(
            R.string.scheduled_next_run_prefix,
            ScheduledTaskScheduleCalculator.formatNextRunLabel(nextRunTimestamp, previewNowMs),
        )

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedCustom = remember(providers, selectedModelId) {
        selectedModelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) }
    }
    val primaryModelName = pickerState.selectedModel?.displayName
    val followTitle = stringResource(R.string.scheduled_model_follow_default)
    val followSubtitle = if (primaryModelName != null) {
        stringResource(R.string.scheduled_model_current_default, primaryModelName)
    } else {
        stringResource(R.string.scheduled_model_use_global_default)
    }
    val modelSummary = when {
        resolvedCustom != null -> "${resolvedCustom.provider.name} / ${resolvedCustom.model.displayName}"
        !primaryModelName.isNullOrBlank() ->
            stringResource(R.string.scheduled_model_follow_default_named, primaryModelName)
        else -> followTitle
    }
    val effectiveCapabilities = remember(providers, resolvedCustom, primaryModelId) {
        val target = resolvedCustom ?: providers.enabledModel(primaryModelId)
        target?.let { (provider, model) -> RuntimeConfigRepository.reasoningCapabilities(provider, model) }
    }
    val effortOptions = remember(effectiveCapabilities) {
        listOf<ReasoningEffort?>(null) + effectiveCapabilities?.selectableEfforts.orEmpty()
    }
    val effortLabels = effortOptions.map { effort ->
        when (effort) {
            null -> stringResource(R.string.scheduled_effort_follow_default)
            ReasoningEffort.DEFAULT -> stringResource(R.string.scheduled_effort_model_default)
            else -> effort.displayName
        }
    }
    val selectedEffortIndex = remember(effortOptions, selectedReasoningEffort) {
        val current = selectedReasoningEffort?.let(ReasoningEffort::fromWireValue)
        effortOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    val canSave = initialized && !saving && nameState.text.isNotBlank() && promptState.text.isNotBlank() && scheduleError == null
    val onSaveClick: () -> Unit = {
        if (canSave) {
            saving = true
            scope.launch {
                val nowMs = System.currentTimeMillis()
                val existing = loadedExisting
                val finalSchedule = if (triggerKind == ScheduledTaskTriggerKind.ONCE && onceTriggerAtMs <= nowMs) {
                    currentSchedule.copy(triggerAtEpochMs = nowMs + onceDelayMinutes.coerceAtLeast(1) * 60_000L)
                } else {
                    currentSchedule
                }
                val taskToSave = (existing ?: ScheduledTask(
                    id = UUID.randomUUID().toString(),
                    name = nameState.text.toString().trim(),
                    prompt = promptState.text.toString().trim(),
                )).copy(
                    name = nameState.text.toString().trim(),
                    prompt = promptState.text.toString().trim(),
                    enabled = existing?.enabled ?: true,
                    schedule = finalSchedule,
                    misfirePolicy = misfirePolicy,
                    quietHours = ScheduledTaskQuietHours(enabled = quietHoursEnabled),
                    deliveryMode = deliveryMode,
                    showRunningNotification = showRunningNotification,
                    sessionMode = sessionMode,
                    modelId = selectedModelId,
                    reasoningEffort = selectedReasoningEffort,
                    capabilities = capabilities,
                    timeoutSeconds = timeoutSeconds,
                )
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        ScheduledTaskRepository.saveTask(
                            task = taskToSave,
                            nowMs = nowMs,
                            rescheduleAlarm = true,
                            context = context,
                        )
                    }
                }
                saving = false
                result.fold(
                    onSuccess = { saved -> onSaved(saved.id) },
                    onFailure = { failure ->
                        Toast.makeText(
                            context,
                            failure.message ?: resources.getString(R.string.scheduled_toast_save_failed),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }
    }

    val pageTitle = stringResource(
        if (isEditing) R.string.route_scheduled_task_edit else R.string.route_scheduled_task_new,
    )

    val triggerTabs = listOf(
        ScheduledTaskTriggerKind.DAILY to stringResource(R.string.scheduled_trigger_daily),
        ScheduledTaskTriggerKind.WEEKDAYS to stringResource(R.string.scheduled_trigger_weekdays),
        ScheduledTaskTriggerKind.WEEKLY to stringResource(R.string.scheduled_trigger_weekly),
        ScheduledTaskTriggerKind.INTERVAL to stringResource(R.string.scheduled_trigger_interval),
        ScheduledTaskTriggerKind.ONCE to stringResource(R.string.scheduled_trigger_once),
        ScheduledTaskTriggerKind.CRON to stringResource(R.string.scheduled_trigger_cron),
    )
    val deliveryOptions = listOf(
        ScheduledTaskDeliveryMode.ALWAYS to stringResource(R.string.scheduled_delivery_option_always),
        ScheduledTaskDeliveryMode.ON_CHANGE to stringResource(R.string.scheduled_delivery_option_on_change),
        ScheduledTaskDeliveryMode.SILENT to stringResource(R.string.scheduled_delivery_option_silent),
    )
    val sessionOptions = listOf(
        ScheduledTaskSessionMode.ISOLATED to stringResource(R.string.scheduled_session_option_isolated),
        ScheduledTaskSessionMode.DEDICATED to stringResource(R.string.scheduled_session_option_dedicated),
    )
    val misfireOptions = listOf(
        ScheduledTaskMisfirePolicy.RUN_ONCE_WITHIN_WINDOW to stringResource(R.string.scheduled_misfire_option_catchup),
        ScheduledTaskMisfirePolicy.SKIP to stringResource(R.string.scheduled_misfire_option_skip),
    )
    val timeoutChoices = remember { listOf(120, 300, 600, 900) }
    val timeoutLabels = listOf(
        stringResource(R.string.scheduled_timeout_2m),
        stringResource(R.string.scheduled_timeout_5m_recommended),
        stringResource(R.string.scheduled_timeout_10m),
        stringResource(R.string.scheduled_timeout_15m),
    )
    val intervalChoices = remember { listOf(15, 30, 60, 120, 240, 360, 720) }
    val onceDelayChoices = remember { listOf(15, 30, 60, 120, 360, 1440) }
    val onceDelayOptions = onceDelayChoices.map { mins ->
        mins to when {
            mins >= 1440 -> pluralStringResource(R.plurals.scheduled_delay_days, mins / 1440, mins / 1440)
            mins >= 60 -> pluralStringResource(R.plurals.scheduled_delay_hours, mins / 60, mins / 60)
            else -> pluralStringResource(R.plurals.scheduled_delay_minutes, mins, mins)
        }
    }

    var showTimePicker by remember { mutableStateOf(false) }
    var pickerDaysOfWeek by remember { mutableStateOf(daysOfWeek) }
    var pickerHour by remember { mutableIntStateOf(hour) }
    var pickerMinute by remember { mutableIntStateOf(minute) }

    EtaScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            EtaModelPickerSheet(
                show = showModelSheet,
                title = stringResource(R.string.scheduled_field_model),
                pickerState = pickerState,
                selectedModelId = resolvedCustom?.model?.id,
                followTitle = followTitle,
                followSubtitle = followSubtitle,
                onSelectModel = { id ->
                    showModelSheet = false
                    selectedModelId = id
                },
                onDismiss = { showModelSheet = false },
            )
                EtaDialog(onDismissRequest = { showTimePicker = false }, show = showTimePicker) {
                    EtaDialogTitle(text = stringResource(R.string.scheduled_editor_trigger_time))
                    EtaDialogContent {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = EtaSpacing.s),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NumberStepper(
                                value = pickerHour,
                                range = 0..23,
                                onValueChange = { pickerHour = it },
                                modifier = Modifier.weight(1f),
                            )
                            EtaText(
                                text = ":",
                                style = Eta.typography.subtitle1.copy(textAlign = TextAlign.Center),
                                modifier = Modifier.weight(0.3f),
                            )
                            NumberStepper(
                                value = pickerMinute,
                                range = 0..59,
                                onValueChange = { pickerMinute = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (triggerKind == ScheduledTaskTriggerKind.WEEKLY) {
                            WeekdaySelectorRow(
                                selectedDays = pickerDaysOfWeek,
                                onToggleDay = { day ->
                                    pickerDaysOfWeek = if (day in pickerDaysOfWeek && pickerDaysOfWeek.size > 1) {
                                        pickerDaysOfWeek - day
                                    } else {
                                        pickerDaysOfWeek + day
                                    }
                                },
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.action_confirm),
                        onCancel = { showTimePicker = false },
                        onConfirm = {
                            hour = pickerHour
                            minute = pickerMinute
                            if (triggerKind == ScheduledTaskTriggerKind.WEEKLY) {
                                daysOfWeek = pickerDaysOfWeek
                            }
                            showTimePicker = false
                        },
                    )
                }
        },
    ) {
        item(key = "basic_content") {
            EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_content))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
                ) {
                    EtaField(label = stringResource(R.string.scheduled_editor_name_label_with_example)) {
                        EtaInputField(
                            state = nameState,
                            label = stringResource(R.string.scheduled_editor_name_label_with_example),
                            inputTransformation = InputTransformation.maxLengthTrim(80),
                        )
                    }
                    EtaField(label = stringResource(R.string.scheduled_editor_prompt_label)) {
                        EtaInputField(
                            state = promptState,
                            label = stringResource(R.string.scheduled_editor_prompt_label),
                            singleLine = false,
                            inputTransformation = InputTransformation.maxLengthTrim(8000),
                        )
                    }
                }
            }
        }

        item(key = "schedule_section") {
            EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_schedule))
            if (scheduleError != null) {
                EtaInfoBar(
                    text = nextRunPreview,
                    tone = EtaInfoTone.Danger,
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
            } else {
                EtaText(
                    text = nextRunPreview,
                    style = Eta.typography.caption1.copy(textAlign = TextAlign.End),
                    color = Eta.colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
            }
            QuickOptionPillsRow(
                title = "",
                options = triggerTabs,
                selected = triggerKind,
                onSelect = { next ->
                    triggerKind = next
                    if (next == ScheduledTaskTriggerKind.ONCE && onceTriggerAtMs <= System.currentTimeMillis()) {
                        onceTriggerAtMs = System.currentTimeMillis() + onceDelayMinutes * 60_000L
                    }
                },
            )
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                when (triggerKind) {
                    ScheduledTaskTriggerKind.DAILY,
                    ScheduledTaskTriggerKind.WEEKDAYS -> {
                        EtaNavItem(
                            title = stringResource(R.string.scheduled_editor_trigger_time),
                            summary = ScheduledTaskScheduleCalculator.formatHourMinute(hour, minute),
                            onClick = {
                                pickerHour = hour
                                pickerMinute = minute
                                showTimePicker = true
                            },
                        )
                    }
                    ScheduledTaskTriggerKind.WEEKLY -> {
                        EtaNavItem(
                            title = stringResource(R.string.scheduled_editor_trigger_time),
                            summary = ScheduledTaskScheduleCalculator.describeSchedule(currentSchedule),
                            onClick = {
                                pickerHour = hour
                                pickerMinute = minute
                                pickerDaysOfWeek = daysOfWeek
                                showTimePicker = true
                            },
                        )
                    }
                    ScheduledTaskTriggerKind.INTERVAL -> {
                        QuickOptionPillsRow(
                            title = stringResource(R.string.scheduled_editor_interval_label),
                            options = intervalChoices.map { it to ScheduledTaskScheduleCalculator.formatInterval(it) },
                            selected = intervalMinutes,
                            onSelect = { intervalMinutes = it },
                        )
                    }
                    ScheduledTaskTriggerKind.ONCE -> {
                        QuickOptionPillsRow(
                            title = stringResource(R.string.scheduled_editor_once_delay_label),
                            options = onceDelayOptions,
                            selected = onceDelayMinutes,
                            onSelect = { mins ->
                                onceDelayMinutes = mins
                                onceTriggerAtMs = System.currentTimeMillis() + mins * 60_000L
                            },
                        )
                    }
                    ScheduledTaskTriggerKind.CRON -> {
                        EtaField(label = stringResource(R.string.scheduled_editor_cron_label)) {
                            EtaInputField(
                                state = cronExpressionState,
                                label = stringResource(R.string.scheduled_editor_cron_label),
                                isError = scheduleError != null,
                                inputTransformation = InputTransformation.maxLengthTrim(80),
                                modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                            )
                        }
                    }
                }
            }
        }

        item(key = "delivery_section") {
            EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_delivery))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaDropdownItem(
                    title = stringResource(R.string.scheduled_editor_result_notification),
                    items = deliveryOptions.map { it.second },
                    selectedIndex = deliveryOptions.indexOfFirst { it.first == deliveryMode }.coerceAtLeast(0),
                    onSelectedIndexChange = { idx -> deliveryMode = deliveryOptions[idx].first },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.scheduled_editor_show_progress_title),
                    summary = stringResource(R.string.scheduled_editor_show_progress_summary),
                    checked = showRunningNotification,
                    onCheckedChange = { showRunningNotification = it },
                )
            }
        }

        item(key = "advanced_toggle") {
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaNavItem(
                    title = stringResource(
                        if (showAdvanced) {
                            R.string.scheduled_editor_advanced_collapse
                        } else {
                            R.string.scheduled_editor_advanced_expand
                        },
                    ),
                    summary = if (showAdvanced) null else stringResource(R.string.scheduled_editor_advanced_summary),
                    onClick = { showAdvanced = !showAdvanced },
                )
            }
        }

        if (showAdvanced) {
            item(key = "advanced_model") {
                EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_model))
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaNavItem(
                        title = stringResource(R.string.scheduled_field_model),
                        summary = modelSummary,
                        onClick = { showModelSheet = true },
                    )
                    if (effortOptions.size > 1) {
                        EtaDropdownItem(
                            title = stringResource(R.string.scheduled_editor_reasoning_effort),
                            items = effortLabels,
                            selectedIndex = selectedEffortIndex,
                            onSelectedIndexChange = { idx ->
                                selectedReasoningEffort = effortOptions[idx]?.wireValue
                            },
                        )
                    }
                }
            }

            item(key = "advanced_caps") {
                EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_capabilities))
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_browser_title),
                        summary = stringResource(R.string.scheduled_cap_browser_summary),
                        checked = capabilities.browserTools,
                        onCheckedChange = { capabilities = capabilities.copy(browserTools = it) },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_device_read_title),
                        summary = stringResource(R.string.scheduled_cap_device_read_summary),
                        checked = capabilities.deviceReadTools,
                        onCheckedChange = { capabilities = capabilities.copy(deviceReadTools = it) },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_device_action_title),
                        summary = stringResource(R.string.scheduled_cap_device_action_summary),
                        checked = capabilities.deviceActionTools,
                        onCheckedChange = { capabilities = capabilities.copy(deviceActionTools = it) },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_terminal_title),
                        summary = stringResource(R.string.scheduled_cap_terminal_summary),
                        checked = capabilities.terminalTools,
                        onCheckedChange = { capabilities = capabilities.copy(terminalTools = it) },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_mcp_title),
                        summary = stringResource(R.string.scheduled_cap_mcp_summary),
                        checked = capabilities.mcpTools,
                        onCheckedChange = { capabilities = capabilities.copy(mcpTools = it) },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_cap_gui_title),
                        summary = stringResource(R.string.scheduled_cap_gui_summary),
                        checked = capabilities.guiTools,
                        onCheckedChange = { capabilities = capabilities.copy(guiTools = it) },
                    )
                }
            }

            item(key = "advanced_session") {
                EtaSectionHeader(text = stringResource(R.string.scheduled_editor_section_session_policy))
                EtaCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaDropdownItem(
                        title = stringResource(R.string.scheduled_editor_session_mode),
                        items = sessionOptions.map { it.second },
                        selectedIndex = sessionOptions.indexOfFirst { it.first == sessionMode }.coerceAtLeast(0),
                        onSelectedIndexChange = { idx -> sessionMode = sessionOptions[idx].first },
                    )
                    EtaDropdownItem(
                        title = stringResource(R.string.scheduled_editor_misfire_policy),
                        items = misfireOptions.map { it.second },
                        selectedIndex = misfireOptions.indexOfFirst { it.first == misfirePolicy }.coerceAtLeast(0),
                        onSelectedIndexChange = { idx -> misfirePolicy = misfireOptions[idx].first },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.scheduled_editor_quiet_hours_title),
                        summary = stringResource(R.string.scheduled_editor_quiet_hours_summary),
                        checked = quietHoursEnabled,
                        onCheckedChange = { quietHoursEnabled = it },
                    )
                    EtaDropdownItem(
                        title = stringResource(R.string.scheduled_editor_timeout),
                        items = timeoutLabels,
                        selectedIndex = timeoutChoices.indexOf(timeoutSeconds).coerceAtLeast(1),
                        onSelectedIndexChange = { idx -> timeoutSeconds = timeoutChoices[idx] },
                    )
                }
            }
        }
        item(key = "save") {
            EtaButton(
                text = stringResource(R.string.action_save),
                onClick = onSaveClick,
                enabled = canSave,
                variant = EtaButtonVariant.Primary,
                fillWidth = true,
                loading = saving,
                loadingText = stringResource(R.string.page_saving_a032e8),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            )
        }
    }
}

@Composable
private fun NumberStepper(
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        EtaIconButton(
            icon = androidx.compose.material.icons.Icons.Rounded.Remove,
            contentDescription = null,
            enabled = value > range.first,
            onClick = { onValueChange((value - 1).coerceIn(range)) },
        )
        EtaText(
            text = value.toString().padStart(2, '0'),
            style = Eta.typography.subtitle1.copy(textAlign = TextAlign.Center),
            modifier = Modifier.weight(1f),
        )
        EtaIconButton(
            icon = androidx.compose.material.icons.Icons.Rounded.Add,
            contentDescription = null,
            enabled = value < range.last,
            onClick = { onValueChange((value + 1).coerceIn(range)) },
        )
    }
}

@Composable
private fun WeekdaySelectorRow(
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
) {
    val labels = listOf(
        1 to stringResource(R.string.scheduled_weekday_narrow_mon),
        2 to stringResource(R.string.scheduled_weekday_narrow_tue),
        3 to stringResource(R.string.scheduled_weekday_narrow_wed),
        4 to stringResource(R.string.scheduled_weekday_narrow_thu),
        5 to stringResource(R.string.scheduled_weekday_narrow_fri),
        6 to stringResource(R.string.scheduled_weekday_narrow_sat),
        7 to stringResource(R.string.scheduled_weekday_narrow_sun),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = EtaSpacing.m),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        labels.forEach { (day, label) ->
            EtaChip(
                text = label,
                selected = day in selectedDays,
                onClick = { onToggleDay(day) },
            )
        }
    }
}

@Composable
private fun <T> QuickOptionPillsRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        if (title.isNotBlank()) {
            EtaText(
                text = title,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        ) {
            options.forEach { (value, label) ->
                EtaChip(
                    text = label,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}
