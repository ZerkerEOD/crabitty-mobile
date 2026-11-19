package io.zerkersec.crabitty.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.zerkersec.crabitty.brand.Brand
import io.zerkersec.crabitty.core.KeyCode
import io.zerkersec.crabitty.core.KeyRowItem

/**
 * The on-screen key row above the soft keyboard (mobile.md 5.5; a Compose row in the IME
 * inset). Items come from the settings (key row editor) or [KeyRow.DEFAULT]; Ctrl and Alt
 * show their sticky state; Fn swaps the row for F1 to F12. Touch targets are at least
 * 48 dp and every key has a spoken name (14.4).
 */
@Composable
fun KeyRowBar(
    items: List<KeyRowItem>,
    ctrl: StickyModifier.State,
    alt: StickyModifier.State,
    functionPage: Boolean,
    onItem: (KeyRowItem) -> Unit,
    onFunctionKey: (KeyCode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(Brand.PALETTE_INK2))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (functionPage) {
            RowKey(KeyRow.label(KeyRowItem.FunctionPage), KeyRow.spokenName(KeyRowItem.FunctionPage), null, highlighted = true) {
                onItem(KeyRowItem.FunctionPage)
            }
            for (code in KeyRow.FUNCTION_PAGE) {
                RowKey(KeyRow.functionLabel(code), KeyRow.functionSpokenName(code), null) { onFunctionKey(code) }
            }
        } else {
            for (item in items) {
                val sticky = when (item) {
                    KeyRowItem.Ctrl -> ctrl
                    KeyRowItem.Alt -> alt
                    else -> null
                }
                RowKey(KeyRow.label(item), KeyRow.spokenName(item), sticky) { onItem(item) }
            }
        }
    }
}

@Composable
private fun RowKey(
    label: String,
    spoken: String,
    sticky: StickyModifier.State?,
    highlighted: Boolean = false,
    action: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val (fill, edge) = when {
        highlighted || sticky == StickyModifier.State.LOCKED -> Color(Brand.PALETTE_CRIMSON) to Color(Brand.PALETTE_CRIMSON_BRIGHT)
        sticky == StickyModifier.State.ONCE -> Color(Brand.PALETTE_INK3) to Color(Brand.PALETTE_CRIMSON_BRIGHT)
        else -> Color(Brand.PALETTE_INK3) to Color(Brand.PALETTE_INK4)
    }
    val state = when (sticky) {
        StickyModifier.State.ONCE -> "on for the next key"
        StickyModifier.State.LOCKED -> "locked on"
        StickyModifier.State.OFF -> "off"
        null -> null
    }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .background(fill, shape)
            .border(1.dp, edge, shape)
            .clickable(role = Role.Button, onClick = action)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                if (state != null) stateDescription = state
                onClick { action(); true }
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = Color(Brand.PALETTE_CHALK), fontSize = 15.sp)
    }
}
