package io.zerkersec.hermitty.ui.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.zerkersec.hermitty.brand.Brand

/**
 * Skeleton activity (MSKEL): shows the product name from the brand constants on the dark
 * palette. ANDAPP replaces the content with the navigation of [Route].
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ProductName() }
    }
}

@Composable
private fun ProductName() {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(Brand.PALETTE_INK)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = Brand.PRODUCT_NAME, color = Color(Brand.PALETTE_CHALK))
    }
}
