package com.gaiaframework.code.android.feature.review.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.review.ReviewActions

@Composable internal fun RecoveryDecision(
    ui: WorkbenchState,
    model: ReviewActions,
    task: CodeSession,
) {
    val review = task.review ?: return
    var pending by remember(task.id) { mutableStateOf<CodeSession?>(null) }
    if (!ui.canRecover) {
        Caption(if (review.truncated) "This review is incomplete. Recovery is disabled." else "Recovery is unavailable for this checkout.")
        return
    }
    Caption("Recovery checks that the retained checkout matches this review. Run checks separately afterwards.")
    OutlinedButton({ pending = task }, enabled = !ui.busy && ui.error == null) { Text("Recover checkout") }
    pending?.let { saved ->
        val current = saved == task && !ui.busy && ui.error == null
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Recover this checkout?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${saved.repository} · ${saved.branch}")
                    Caption(saved.host)
                    Caption("Revision " + saved.review?.revision)
                    if (current) {
                        Text("Verify these files and return to review. No instructions or commands will be replayed.")
                    } else {
                        Text("The review changed. Check the latest changes before continuing.", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button({
                    pending = null
                    model.recover(saved)
                }, enabled = current) { Text("Recover") }
            },
            dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
        )
    }
}
