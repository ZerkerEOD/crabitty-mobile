package io.zerkersec.hermitty.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.ui.app.BackButton
import io.zerkersec.hermitty.ui.app.Loading
import io.zerkersec.hermitty.ui.app.Marker
import io.zerkersec.hermitty.ui.app.Problem
import io.zerkersec.hermitty.ui.app.Route
import io.zerkersec.hermitty.ui.hosts.roleText

/**
 * The session list of [host] (5.4): tap attaches (the terminal screen, ANDTERM), "New
 * session" creates one (read-write and admin only), "Agents" opens the agents screens
 * (ANDAGENTS). A host whose key changed refuses to connect and explains how to pair again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    host: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    openName: String? = null,
    viewModel: SessionsViewModel = viewModel(key = "sessions-$host") { SessionsViewModel(host) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var newDialog by remember { mutableStateOf(false) }
    // A notification named a session (5.7): open it once, when the first read finished and
    // it still exists; otherwise stay on the list.
    var openPending by rememberSaveable(openName) { mutableStateOf(openName != null) }

    // Back from a terminal (or from the background): sizes, clients and "last attached" changed.
    // The first resume is the screen's own start, which the view model already reads.
    var resumedBefore by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (resumedBefore) viewModel.refresh() else resumedBefore = true
    }

    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    LaunchedEffect(openPending, state.loading, state.sessions) {
        if (!openPending || state.loading) return@LaunchedEffect
        openPending = false
        sessionNamed(state.sessions, openName)?.let { onOpen(Route.Terminal.of(host, it.id)) }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(onBack) },
                title = { Text(state.hostTitle, modifier = Modifier.semantics { heading() }) },
                actions = {
                    if (!state.keyChanged && !state.revoked) {
                        TextButton(
                            onClick = { onOpen(Route.Agents.of(host)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.sessions_agents)) }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.canCreate) {
                ExtendedFloatingActionButton(
                    onClick = { newDialog = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.sessions_new)) },
                )
            }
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
                state.keyChanged -> KeyChanged(onForget = viewModel::forgetHost)
                state.revoked -> Revoked(
                    hostTitle = state.hostTitle,
                    onPairAgain = { onOpen(Route.PairScan.pattern) },
                    onRemove = viewModel::forgetHost,
                )
                state.loading -> Loading()
                problem != null && state.sessions.isEmpty() -> Problem(problem, onRetry = viewModel::refresh)
                state.sessions.isEmpty() -> Problem(
                    stringResource(
                        if (state.canCreate) R.string.sessions_empty else R.string.sessions_empty_view_only,
                    ),
                    onRetry = null,
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    state.role?.let { role ->
                        item(key = "role") {
                            Text(
                                text = stringResource(R.string.sessions_role, roleText(role)),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    items(state.sessions, key = { it.id }) { row ->
                        SessionItem(row, onAttach = { onOpen(Route.Terminal.of(host, row.id)) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (newDialog) {
        NewSessionDialog(
            onDismiss = { newDialog = false },
            onCreate = { name ->
                newDialog = false
                onOpen(Route.TerminalNew.of(host, name))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionItem(row: SessionRow, onAttach: () -> Unit) {
    val attachLabel = stringResource(R.string.sessions_attach_action)
    ListItem(
        modifier = Modifier.clickable(onClickLabel = attachLabel, role = Role.Button, onClick = onAttach),
        headlineContent = { Text(row.name) },
        supportingContent = {
            Column {
                Text(row.layout)
                row.lastAttached?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (row.clients != null || row.dormant || row.tmux) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        row.clients?.let { Marker(it) }
                        if (row.dormant) Marker(stringResource(R.string.sessions_dormant))
                        if (row.tmux) Marker(stringResource(R.string.sessions_tmux))
                    }
                }
            }
        },
    )
}

/** 5.4 / 6.5: the pinned key no longer matches; the host must be forgotten and paired again. */
@Composable
private fun KeyChanged(onForget: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.sessions_key_changed_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.sessions_key_changed_body),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        Button(onClick = onForget, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.sessions_key_changed_forget))
        }
    }
}

/** The host removed this phone (`HostAlert::Revoked`): pair again, or remove the host here. */
@Composable
private fun Revoked(hostTitle: String, onPairAgain: () -> Unit, onRemove: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.sessions_revoked_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.sessions_revoked_body, hostTitle),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        Button(onClick = onPairAgain, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.sessions_revoked_pair))
        }
        OutlinedButton(onClick = onRemove, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
            Text(stringResource(R.string.sessions_revoked_remove))
        }
    }
}

@Composable
private fun NewSessionDialog(onDismiss: () -> Unit, onCreate: (String?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_new)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 64) name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.sessions_new_name)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim().takeIf { it.isNotEmpty() }) }) {
                Text(stringResource(R.string.sessions_new_create))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** The session a notification named (5.7: the push carries the name, not the id). Pure. */
internal fun sessionNamed(rows: List<SessionRow>, name: String?): SessionRow? =
    if (name.isNullOrEmpty()) null else rows.firstOrNull { it.name == name }
