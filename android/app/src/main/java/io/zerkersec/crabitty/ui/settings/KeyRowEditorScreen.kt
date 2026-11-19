package io.zerkersec.crabitty.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.crabitty.R
import io.zerkersec.crabitty.core.KeyRowItem
import io.zerkersec.crabitty.ui.app.BackButton
import io.zerkersec.crabitty.ui.app.Loading
import io.zerkersec.crabitty.ui.app.Problem

/** The key row editor (5.8 Appearance): reorder, remove and add keys; reset to the default. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeyRowEditorScreen(onBack: () -> Unit, viewModel: SettingsViewModel = viewModel { SettingsViewModel() }) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(onBack) },
                title = { Text(stringResource(R.string.settings_key_row), modifier = Modifier.semantics { heading() }) },
                actions = {
                    TextButton(onClick = viewModel::keyRowReset, enabled = state.settings != null) {
                        Text(stringResource(R.string.key_row_reset))
                    }
                },
            )
        },
    ) { padding ->
        val settings = state.settings
        when {
            state.loading -> Loading(Modifier.padding(padding))
            settings == null -> Problem(
                state.problem ?: stringResource(R.string.settings_unavailable),
                onRetry = viewModel::reload,
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                val row = settings.keyRow
                itemsIndexed(row) { index, item ->
                    KeyItem(
                        item = item,
                        first = index == 0,
                        last = index == row.lastIndex,
                        onUp = { viewModel.keyRowMove(index, -1) },
                        onDown = { viewModel.keyRowMove(index, 1) },
                        onRemove = { viewModel.keyRowRemove(index) },
                    )
                    HorizontalDivider()
                }
                item {
                    Text(
                        stringResource(R.string.key_row_add),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
                            .semantics { heading() },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        KeyRows.fixed.filter { it !in row }.forEach { item ->
                            val spoken = KeyRows.spoken(item)
                            OutlinedButton(
                                onClick = { viewModel.keyRowAdd(item) },
                                enabled = row.size < KeyRows.MAX,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = spoken },
                            ) { Text(KeyRows.caption(item)) }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { if (it.length <= KeyRows.TEXT_MAX) text = it },
                            singleLine = true,
                            label = { Text(stringResource(R.string.key_row_text)) },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { viewModel.keyRowAdd(KeyRowItem.Text(text)); text = "" },
                            enabled = text.isNotEmpty() && row.size < KeyRows.MAX,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.key_row_add_text)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyItem(
    item: KeyRowItem,
    first: Boolean,
    last: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val spoken = KeyRows.spoken(item)
    val moveUp = stringResource(R.string.key_row_move_up, spoken)
    val moveDown = stringResource(R.string.key_row_move_down, spoken)
    val remove = stringResource(R.string.key_row_remove, spoken)
    // Only the moves that do something are offered, on screen and to TalkBack: the first key
    // cannot move left, the last cannot move right.
    val moves = KeyRows.moves(first, last)
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                customActions = buildList {
                    if (moves.left) add(CustomAccessibilityAction(moveUp) { onUp(); true })
                    if (moves.right) add(CustomAccessibilityAction(moveDown) { onDown(); true })
                    add(CustomAccessibilityAction(remove) { onRemove(); true })
                }
            },
        headlineContent = { Text(KeyRows.caption(item), modifier = Modifier.semantics { contentDescription = spoken }) },
        supportingContent = { Text(spoken) },
        trailingContent = {
            Row {
                // A missing move keeps its place, so the buttons stay in columns down the list.
                if (moves.left) {
                    IconButton(onClick = onUp) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = moveUp) }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
                if (moves.right) {
                    IconButton(onClick = onDown) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = moveDown) }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Close, contentDescription = remove)
                }
            }
        },
    )
}
