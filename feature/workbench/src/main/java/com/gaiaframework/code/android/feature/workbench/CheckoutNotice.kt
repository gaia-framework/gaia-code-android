package com.gaiaframework.code.android.feature.workbench

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.Checkout

@Composable internal fun CheckoutNotice(state: Checkout) {
    val message =
        when (state) {
            Checkout.CURRENT -> return
            Checkout.CHANGED -> "Files changed since review. Rerun checks from Changes to refresh this review."
            Checkout.OFFLINE -> "Local Agent offline. Reconnect it to verify the saved review."
            Checkout.UNVERIFIED -> "Waiting for the Local Agent to verify this review."
        }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
