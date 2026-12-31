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
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable internal fun CheckoutNotice(ui: WorkbenchState) {
    val message =
        when (ui.checkout) {
            Checkout.CURRENT -> return
            Checkout.CHANGED -> changedNotice(ui)
            Checkout.OFFLINE -> "Local Agent offline. Reconnect it to verify the saved review."
            Checkout.UNVERIFIED -> "Couldn’t verify the local checkout. Refresh to check the saved review."
        }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun changedNotice(ui: WorkbenchState): String {
    val access = ui.access
    val task = ui.selected
    return if (task != null && access != null && CodeAction.RERUN.available(task, access)) {
        "Files changed since review. Open Changes → Branch to run checks."
    } else {
        "Files changed since review. Refresh for updated results."
    }
}
