package io.zerkersec.crabitty.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zerkersec.crabitty.R
import io.zerkersec.crabitty.platform.push.Delivery
import io.zerkersec.crabitty.platform.push.DeliveryOption
import io.zerkersec.crabitty.platform.push.PushController
import io.zerkersec.crabitty.platform.push.PushNotifier
import io.zerkersec.crabitty.platform.push.PushStatusText

/**
 * Settings > Notifications on Android (5.8, 8.4): how pushes are delivered (none, Firebase on
 * the `play` flavour, or an installed UnifiedPush app), the registration state as a plain
 * sentence ([PushStatusText]) and "Try again" after a failure. Built on ANDPUSH's
 * [PushController]. Choosing a delivery first asks POST_NOTIFICATIONS (Android 13 and later);
 * refused, the choice is still made (the user may allow it later in the system settings).
 */
@Composable
internal fun PushDeliverySection() {
    val context = LocalContext.current
    val controller = remember(context) { PushController.get(context) }
    val status by controller.status.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf<List<DeliveryOption>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Delivery?>(null) }

    LaunchedEffect(controller) { options = controller.options() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let(controller::choose)
        pending = null
    }
    val choose: (Delivery) -> Unit = { delivery ->
        val ask = delivery != Delivery.None &&
            Build.VERSION.SDK_INT >= 33 &&
            !PushNotifier(context).canPost()
        if (ask) {
            pending = delivery
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            controller.choose(delivery)
        }
    }

    val current = options.firstOrNull { it.delivery == status.state.delivery } ?: DeliveryOption.Off
    ValueRow(
        title = stringResource(R.string.push_delivery_title),
        value = PushStatusText.label(context, current),
        onClick = { picking = true },
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        PushStatusText.sentences(context, status).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (options.none { it is DeliveryOption.UnifiedPush }) {
            Text(
                stringResource(R.string.push_no_distributor),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (PushStatusText.canRetry(status.state)) {
            OutlinedButton(onClick = controller::retry, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.push_try_again))
            }
        }
    }

    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.push_delivery_title),
            options = options,
            selected = current,
            label = { PushStatusText.label(context, it) },
            onPick = { option ->
                picking = false
                if (option != current) choose(option.delivery)
            },
            onDismiss = { picking = false },
        )
    }
}
