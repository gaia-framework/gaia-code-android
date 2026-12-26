package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.TaskActions

@Composable fun Start(
    access: CodeCapabilities,
    model: TaskActions,
    draft: NewTask,
    busy: Boolean = false,
    error: String? = null,
) {
    val valid = access.canCreate && access.targets.any { it.id == draft.targetId } && (draft.model == null || draft.model in access.models)
    EntryDialog(
        "New task",
        "Instructions",
        draft.prompt,
        { model.draft(draft.copy(prompt = it)) },
        if (busy) {
            "Please wait…"
        } else if (draft.retry != null) {
            "Retry"
        } else {
            "Start"
        },
        { model.draft(null) },
        busy,
        valid,
        multiline = true,
        details = {
            if (!valid) Text("Choose an available target and model.", color = MaterialTheme.colorScheme.error)
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            if (!busy && draft.attempted != null) {
                Caption(if (draft.retry != null) "Retry uses the same request ID." else "These changes start a separate task.")
            }
            if (access.models.size > 1 || draft.model != null && draft.model !in access.models) {
                ModelPicker(access.models, draft.model ?: access.model ?: "Default", !busy) {
                    model.draft(draft.copy(model = it, allowDebug = false))
                }
            } else {
                Caption("Model · ${access.model ?: access.models.singleOrNull() ?: "Default"}")
            }
            Text("Repository and host", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.selectableGroup()) {
                access.targets.forEach { t ->
                    val selected = draft.targetId == t.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                model.draft(draft.copy(targetId = t.id, allowDebug = false))
                            }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(t.name, style = MaterialTheme.typography.titleSmall)
                            Caption(t.branch + " · " + t.host)
                            if (t.local) Caption("Uses an approved local checkout. Only configured checks can run.")
                        }
                    }
                }
            }
            if (access.targets.any { it.id == draft.targetId && it.agentDebug && !it.local }) {
                DebugApproval(draft.allowDebug, !busy) {
                    model.draft(draft.copy(allowDebug = it))
                }
            }
        },
    ) {
        model.start()
    }
}
