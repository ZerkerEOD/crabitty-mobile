package io.zerkersec.crabitty.ui.hosts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.crabitty.R
import io.zerkersec.crabitty.brand.Brand
import io.zerkersec.crabitty.core.RoutePref
import io.zerkersec.crabitty.ui.app.Loading
import io.zerkersec.crabitty.ui.app.Marker
import io.zerkersec.crabitty.ui.app.Problem
import io.zerkersec.crabitty.ui.app.Route

/** Which row dialog is open. */
private sealed interface HostDialog {
    data class Rename(val row: HostRow) : HostDialog
    data class RouteChoice(val row: HostRow) : HostDialog
    data class Forget(val row: HostRow) : HostDialog
}

/**
 * The host list (5.2), the app's home. [onOpen] opens a route ([Route]): a host's session
 * list, a pairing screen or the settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostsScreen(onOpen: (String) -> Unit, viewModel: HostsViewModel = viewModel { HostsViewModel() }) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<HostDialog?>(null) }
    var pairMenu by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Brand.PRODUCT_NAME, modifier = Modifier.semantics { heading() }) },
                actions = {
                    IconButton(onClick = { pairMenu = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.hosts_pair_action))
                    }
                    PairMenu(expanded = pairMenu, onDismiss = { pairMenu = false }, onOpen = onOpen)
                    IconButton(onClick = { onOpen(Route.Settings.pattern) }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val problem = state.problem
            when {
                state.loading -> Loading()
                problem != null && state.rows.isEmpty() -> Problem(problem, onRetry = viewModel::refresh)
                state.rows.isEmpty() -> EmptyHosts(onOpen)
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.rows, key = { it.id }) { row ->
                        HostItem(
                            row = row,
                            busy = state.forgetting == row.id,
                            onOpen = { onOpen(Route.Sessions.of(row.id)) },
                            onRename = { dialog = HostDialog.Rename(row) },
                            onRoute = { dialog = HostDialog.RouteChoice(row) },
                            onNotifications = { viewModel.setNotifications(row.id, !row.pushWanted) },
                            onForget = { dialog = HostDialog.Forget(row) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        is HostDialog.Rename -> RenameDialog(
            row = d.row,
            onDismiss = { dialog = null },
            onSave = { viewModel.rename(d.row.id, it); dialog = null },
        )
        is HostDialog.RouteChoice -> RouteDialog(
            row = d.row,
            onDismiss = { dialog = null },
            onPick = { viewModel.setRoutePref(d.row.id, it); dialog = null },
        )
        is HostDialog.Forget -> ForgetDialog(
            row = d.row,
            onDismiss = { dialog = null },
            onForget = { tell -> viewModel.forget(d.row.id, tell); dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun PairMenu(expanded: Boolean, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pair_scan)) },
            onClick = { onDismiss(); onOpen(Route.PairScan.pattern) },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pair_paste)) },
            onClick = { onDismiss(); onOpen(Route.PairPaste.pattern) },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pair_short_code)) },
            onClick = { onDismiss(); onOpen(Route.PairShortCode.pattern) },
        )
    }
}

/** Empty state (5.2): "Pair with a host" with the pairing entries. */
@Composable
private fun EmptyHosts(onOpen: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.hosts_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.hosts_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
        Button(
            onClick = { onOpen(Route.PairScan.pattern) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.pair_scan)) }
        OutlinedButton(
            onClick = { onOpen(Route.PairShortCode.pattern) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(top = 8.dp),
        ) { Text(stringResource(R.string.pair_short_code)) }
        TextButton(
            onClick = { onOpen(Route.PairPaste.pattern) },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(top = 8.dp),
        ) { Text(stringResource(R.string.pair_paste)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostItem(
    row: HostRow,
    busy: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onRoute: () -> Unit,
    onNotifications: () -> Unit,
    onForget: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val openLabel = stringResource(R.string.hosts_open_action)
    ListItem(
        modifier = Modifier.clickable(enabled = !busy, onClickLabel = openLabel, role = Role.Button, onClick = onOpen),
        headlineContent = { Text(row.title) },
        supportingContent = {
            Column {
                row.subtitle?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Marker(routeText(row.route))
                    // A host that no longer knows this phone grants no access: no role to show.
                    if (!row.revoked) Marker(roleText(row.role))
                    row.warnings.forEach { Marker(warningText(it), warning = true) }
                    if (busy) Marker(stringResource(R.string.hosts_forgetting))
                }
            }
        },
        trailingContent = {
            Row {
                IconButton(onClick = { menu = true }, enabled = !busy) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.hosts_actions_for, row.title),
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.hosts_rename)) },
                        onClick = { menu = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.hosts_route_pref)) },
                        onClick = { menu = false; onRoute() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (row.pushWanted) R.string.hosts_notifications_off
                                    else R.string.hosts_notifications_on,
                                ),
                            )
                        },
                        onClick = { menu = false; onNotifications() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.hosts_forget)) },
                        onClick = { menu = false; onForget() },
                    )
                }
            }
        },
    )
}

@Composable
private fun RenameDialog(row: HostRow, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(row.label ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hosts_rename)) },
        text = {
            Column {
                Text(stringResource(R.string.hosts_rename_hint, row.subtitle ?: row.title))
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 64) text = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.hosts_label_field)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RouteDialog(row: HostRow, onDismiss: () -> Unit, onPick: (RoutePref) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hosts_route_pref)) },
        text = {
            Column(Modifier.selectableGroup()) {
                RoutePref.entries.forEach { pref ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = row.routePref == pref,
                                onClick = { onPick(pref) },
                                role = Role.RadioButton,
                            ),
                    ) {
                        RadioButton(selected = row.routePref == pref, onClick = null)
                        Text(routePrefText(pref), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ForgetDialog(row: HostRow, onDismiss: () -> Unit, onForget: (Boolean) -> Unit) {
    var tell by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hosts_forget_title, row.title)) },
        text = {
            Column {
                Text(stringResource(R.string.hosts_forget_body))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(top = 8.dp)
                        .toggleable(value = tell, onValueChange = { tell = it }, role = Role.Checkbox),
                ) {
                    Checkbox(checked = tell, onCheckedChange = null)
                    Text(stringResource(R.string.hosts_forget_tell), modifier = Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onForget(tell) }) { Text(stringResource(R.string.hosts_forget)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
