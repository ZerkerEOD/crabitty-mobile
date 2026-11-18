package io.zerkersec.hermitty.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.core.Osc52Policy
import io.zerkersec.hermitty.core.Settings
import io.zerkersec.hermitty.ui.app.BackButton
import io.zerkersec.hermitty.ui.app.Loading
import io.zerkersec.hermitty.ui.app.PrivateInput
import io.zerkersec.hermitty.ui.app.Problem
import io.zerkersec.hermitty.ui.app.SecureWhileShown
import io.zerkersec.hermitty.ui.app.Route
import androidx.compose.ui.platform.LocalContext
import io.zerkersec.hermitty.platform.lock.AppLock
import io.zerkersec.hermitty.platform.lock.LockAvailability

private enum class SettingsDialog { THEME, LOCK_AFTER, OSC52, FORGET_ALL }

/**
 * Settings (5.8). The relay field says "Relay URL" and how to put an access code into it, and
 * nothing else about services (section 16). The relay URL, the sync join link and the sync
 * server URL may carry secrets: they are [PrivateInput] fields, and the window is secure while
 * one of them holds text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onForgotten: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }

    // Back from the key row editor (its own view model): read the settings again.
    LaunchedEffect(Unit) { viewModel.refreshOnReturn() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.forgotten) {
        if (state.forgotten) {
            viewModel.forgottenHandled()
            onForgotten()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(onBack) },
                title = { Text(stringResource(R.string.settings_title), modifier = Modifier.semantics { heading() }) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val settings = state.settings
        val problem = state.problem
        when {
            state.loading -> Loading(Modifier.padding(padding))
            settings == null -> Column(Modifier.padding(padding)) {
                Problem(problem ?: stringResource(R.string.settings_unavailable), onRetry = viewModel::reload, modifier = Modifier.weight(1f))
                // About stays reachable even when the core is not.
                ValueRow(stringResource(R.string.about_title), null, onClick = { onOpen(Route.About.pattern) })
            }
            else -> SettingsList(
                state = state,
                settings = settings,
                viewModel = viewModel,
                onOpen = onOpen,
                onDialog = { dialog = it },
                modifier = Modifier.padding(padding),
            )
        }
    }

    val settings = state.settings
    when (dialog) {
        SettingsDialog.THEME -> ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = state.themes,
            selected = state.themes.firstOrNull { it.name == settings?.theme },
            label = SettingsTexts::theme,
            onPick = { viewModel.setTheme(it.name); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingsDialog.LOCK_AFTER -> ChoiceDialog(
            title = stringResource(R.string.settings_app_lock_after),
            options = SettingsViewModel.LOCK_AFTER_SECONDS,
            selected = settings?.appLockAfterS?.toInt(),
            label = SettingsTexts::lockAfter,
            onPick = { viewModel.setAppLockAfter(it); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingsDialog.OSC52 -> ChoiceDialog(
            title = stringResource(R.string.settings_osc52),
            options = Osc52Policy.entries,
            selected = settings?.osc52,
            label = SettingsTexts::osc52,
            onPick = { viewModel.setOsc52(it); dialog = null },
            onDismiss = { dialog = null },
        )
        SettingsDialog.FORGET_ALL -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.settings_forget_all)) },
            text = { Text(stringResource(R.string.settings_forget_all_body)) },
            confirmButton = {
                TextButton(onClick = { viewModel.forgetEverything(); dialog = null }) {
                    Text(stringResource(R.string.settings_forget_all_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        null -> Unit
    }
}

@Composable
private fun SettingsList(
    state: SettingsUiState,
    settings: Settings,
    viewModel: SettingsViewModel,
    onOpen: (String) -> Unit,
    onDialog: (SettingsDialog) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        // ---------------------------------------------------------------- relay URL
        SectionHeader(stringResource(R.string.settings_relay_section))
        RelaySection(settings.relayUrlRedacted, state.busy, viewModel::saveRelayUrl, viewModel::removeRelayUrl)

        // ---------------------------------------------------------------- appearance
        SectionHeader(stringResource(R.string.settings_appearance))
        ValueRow(
            title = stringResource(R.string.settings_theme),
            value = state.themes.firstOrNull { it.name == settings.theme }?.let(SettingsTexts::theme) ?: settings.theme,
            onClick = { onDialog(SettingsDialog.THEME) },
            enabled = state.themes.isNotEmpty(),
        )
        FontSizeRow(settings.fontSize, viewModel::setFontSize)
        SwitchRow(
            title = stringResource(R.string.settings_cursor_block),
            summary = stringResource(R.string.settings_cursor_block_summary),
            checked = settings.cursorBlock,
            onChange = viewModel::setCursorBlock,
        )
        ValueRow(
            title = stringResource(R.string.settings_key_row),
            value = settings.keyRow.joinToString(" ") { KeyRows.caption(it) },
            onClick = { onOpen(Route.SettingsKeyRow.pattern) },
        )
        SwitchRow(
            title = stringResource(R.string.settings_read_new_output),
            summary = stringResource(R.string.settings_read_new_output_summary),
            checked = settings.readNewOutput,
            onChange = viewModel::setReadNewOutput,
        )

        // ---------------------------------------------------------------- privacy
        SectionHeader(stringResource(R.string.settings_privacy))
        SwitchRow(
            title = stringResource(R.string.settings_secure_screen),
            checked = settings.secureScreen,
            onChange = viewModel::setSecureScreen,
        )
        // ANDPLAT: the lock can be turned on only when the phone can authenticate (5.8).
        val context = LocalContext.current
        val lockAvailability = remember(context) { AppLock.availability(context) }
        SwitchRow(
            title = stringResource(R.string.settings_app_lock),
            summary = AppLock.sentence(lockAvailability) ?: stringResource(R.string.settings_app_lock_summary),
            checked = settings.appLock,
            onChange = viewModel::setAppLock,
            enabled = settings.appLock || lockAvailability == LockAvailability.READY,
        )
        ValueRow(
            title = stringResource(R.string.settings_app_lock_after),
            value = SettingsTexts.lockAfter(settings.appLockAfterS.toInt()),
            onClick = { onDialog(SettingsDialog.LOCK_AFTER) },
            enabled = settings.appLock,
        )
        SwitchRow(
            title = stringResource(R.string.settings_lockscreen_details),
            checked = settings.lockscreenDetails,
            onChange = viewModel::setLockscreenDetails,
        )
        SwitchRow(
            title = stringResource(R.string.settings_clipboard_clear),
            checked = settings.clipboardClear,
            onChange = viewModel::setClipboardClear,
        )
        ValueRow(
            title = stringResource(R.string.settings_osc52),
            value = SettingsTexts.osc52(settings.osc52),
            onClick = { onDialog(SettingsDialog.OSC52) },
        )

        // ---------------------------------------------------------------- notifications
        SectionHeader(stringResource(R.string.settings_notifications))
        SwitchRow(
            title = stringResource(R.string.settings_push_enabled),
            checked = settings.pushEnabled,
            onChange = viewModel::setPushEnabled,
        )
        if (settings.pushEnabled) PushDeliverySection()

        // ---------------------------------------------------------------- theme sync (10)
        SectionHeader(stringResource(R.string.settings_sync))
        SyncSection(state, settings, viewModel)

        // ---------------------------------------------------------------- this device
        SectionHeader(stringResource(R.string.settings_device))
        DeviceSection(state, settings, viewModel, onForgetAll = { onDialog(SettingsDialog.FORGET_ALL) })

        // ---------------------------------------------------------------- about
        HorizontalDivider(Modifier.padding(top = 16.dp))
        ValueRow(stringResource(R.string.about_title), null, onClick = { onOpen(Route.About.pattern) })
    }
}

@Composable
private fun RelaySection(redacted: String?, busy: Boolean, onSave: (String) -> Unit, onRemove: () -> Unit) {
    // The typed URL is never kept beyond this field: it is not saved state of the screen.
    var draft by remember { mutableStateOf("") }
    SecureWhileShown(draft.isNotEmpty())
    PrivateInput { Column(Modifier.padding(horizontal = 16.dp)) {
        if (redacted != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(redacted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onRemove, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.settings_relay_remove))
                }
            }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            enabled = !busy,
            label = { Text(stringResource(R.string.settings_relay_url)) },
            supportingText = { Text(stringResource(R.string.settings_relay_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        TextButton(
            onClick = { onSave(draft); draft = "" },
            enabled = !busy && draft.isNotBlank(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_save)) }
    } }
}

@Composable
private fun FontSizeRow(points: Float, onChange: (Float) -> Unit) {
    var value by remember(points) { mutableFloatStateOf(points) }
    val title = stringResource(R.string.settings_font_size)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$title: ${SettingsTexts.fontSize(value)}", style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onChange(value) },
            valueRange = SettingsViewModel.FONT_MIN..SettingsViewModel.FONT_MAX,
            steps = (SettingsViewModel.FONT_MAX - SettingsViewModel.FONT_MIN).toInt() - 1,
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = SettingsTexts.fontSize(value)
            },
        )
    }
}

@Composable
private fun SyncSection(state: SettingsUiState, settings: Settings, viewModel: SettingsViewModel) {
    val joined = state.sync?.joined == true
    var code by remember { mutableStateOf("") }
    var syncUrl by remember { mutableStateOf("") }
    SecureWhileShown(code.isNotEmpty() || syncUrl.isNotEmpty())
    PrivateInput { Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            SettingsTexts.sync(state.sync, System.currentTimeMillis()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (joined) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = viewModel::syncNow, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.settings_sync_now))
                }
                OutlinedButton(onClick = viewModel::leaveSync, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.settings_sync_leave))
                }
            }
        } else {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                singleLine = true,
                enabled = !state.busy,
                label = { Text(stringResource(R.string.settings_sync_code)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            TextButton(
                onClick = { viewModel.joinSync(code); code = "" },
                enabled = !state.busy && code.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.settings_sync_join)) }
        }
        // 10: one optional field for the sync service URL.
        settings.syncUrlRedacted?.let {
            Text(stringResource(R.string.settings_sync_url_current, it), style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(
            value = syncUrl,
            onValueChange = { syncUrl = it },
            singleLine = true,
            enabled = !state.busy,
            label = { Text(stringResource(R.string.settings_sync_url)) },
            supportingText = { Text(stringResource(R.string.settings_sync_url_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { viewModel.saveSyncUrl(syncUrl); syncUrl = "" },
                enabled = !state.busy && syncUrl.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.action_save)) }
            if (settings.syncUrlRedacted != null) {
                TextButton(
                    onClick = { viewModel.saveSyncUrl("") },
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.settings_relay_remove)) }
            }
        }
    } }
}

@Composable
private fun DeviceSection(state: SettingsUiState, settings: Settings, viewModel: SettingsViewModel, onForgetAll: () -> Unit) {
    var name by rememberSaveable(settings.deviceName) { mutableStateOf(settings.deviceName) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = SettingsViewModel.trimToBytes(it, 64) },
            singleLine = true,
            label = { Text(stringResource(R.string.settings_device_name)) },
            supportingText = { Text(stringResource(R.string.settings_device_name_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = { viewModel.setDeviceName(name) },
            enabled = name.trim() != settings.deviceName,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_save)) }

        Text(stringResource(R.string.settings_device_key), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
        SettingsTexts.hardware(state.hardware, state.keyExists)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val fingerprint = state.fingerprint
        if (fingerprint != null) {
            Text(
                fingerprint,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            TextButton(onClick = viewModel::showFingerprint, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_device_fingerprint_show))
            }
        }
        OutlinedButton(
            onClick = onForgetAll,
            enabled = !state.busy,
            modifier = Modifier
                .padding(top = 16.dp)
                .heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_forget_all)) }
    }
}
