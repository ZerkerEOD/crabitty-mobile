package io.zerkersec.hermitty.ui.about

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.brand.Brand
import io.zerkersec.hermitty.ui.app.AppCore
import io.zerkersec.hermitty.ui.app.BackButton

/** About (5.8). [onShowWelcome] replays the splash (5.1). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, onShowWelcome: () -> Unit) {
    val context = LocalContext.current
    val viewModel: AboutViewModel = viewModel { AboutViewModel(AppCore.appVersion(context.applicationContext)) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.diagnostics) {
        state.diagnostics?.let { text ->
            copyPlain(context, text)
            viewModel.copied()
        }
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
                title = { Text(stringResource(R.string.about_title), modifier = Modifier.semantics { heading() }) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                Brand.PRODUCT_NAME,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            val versions = AboutViewModel.versionLines(state.appVersion, state.coreVersion)
            versions.app?.let { Text(stringResource(R.string.about_version, it), style = MaterialTheme.typography.bodyMedium) }
            val core = versions.core ?: if (versions.coreMissing) stringResource(R.string.about_unavailable) else null
            core?.let {
                Text(
                    stringResource(R.string.about_core_version, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(Brand.CREDIT_LINE, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
            Text(
                stringResource(R.string.about_licence, AboutViewModel.LICENCE),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )

            OutlinedButton(
                onClick = onShowWelcome,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.about_show_welcome)) }
            OutlinedButton(
                onClick = viewModel::copyDiagnostics,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.about_copy_diagnostics)) }
            Text(
                stringResource(R.string.about_diagnostics_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text(
                stringResource(R.string.about_notices),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            AboutViewModel.notices.forEach { notice ->
                Text(
                    "${notice.component}: ${notice.licence}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Plain text on the clipboard (the diagnostics are redacted, so not marked sensitive). */
private fun copyPlain(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.about_diagnostics_label), text))
}
