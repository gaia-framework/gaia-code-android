package com.gaiaframework.code.android.feature.workbench.speech

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.savedPermissions
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import com.gaiaframework.code.android.feature.tasks.speech.VOICE_CONFIRMATION_HINT

@Composable
internal fun ConfirmVoiceCall(
    workspace: WorkbenchState,
    state: SpeechState,
    actions: SpeechActions,
    close: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var requesting by remember { mutableStateOf<SpeechChoice?>(null) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            // A late grant after changing tasks, leaving the foreground or rotating cannot start a call.
            if (requesting != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                if (allowed) actions.start(requesting) else actions.microphoneDenied()
            }
            requesting = null
        }
    LaunchedEffect(actions) {
        if (workspace.newTask != null) actions.loadHistory()
    }
    val choice = state.callingChoice
    val newTask = workspace.newTask
    val targetId = newTask?.targetId ?: workspace.selected?.targetId
    val access = workspace.access
    val target = access?.targets?.firstOrNull { it.id == targetId }
    val grant = newTask?.permissions ?: workspace.savedPermissions
    val blocked =
        when {
            workspace.dirty || workspace.shell != null -> "Finish your edits and close the terminal to start a call."
            newTask?.allowDebug == true -> "Calls use saved permissions. Turn off one-turn debugging before starting."
            newTask != null && target?.local == true && state.checkout == null ->
                if (state.loadingHistory) "Checking the local repository…" else "Close the call sheet and retry the local check."
            newTask != null && workspace.voiceTask(state.checkout) == null -> "Review the selected repository, model and permissions."
            else -> null
        }
    val model = choice?.let { state.catalog?.calls?.find(it::matches) }
    val voice = model?.voices?.find { it.id == choice.voice }
    SpeechPanel("Start a voice call?", close) {
        if (state.loadingHistory) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (newTask != null && target != null) {
                CallRepository(newTask, target, access.model, state)
            }
            if (model != null && voice != null) Caption("${providerName(model.provider)} · ${model.displayName()} · ${voice.label}")
            Text(
                "The provider receives microphone audio and task context. GAIA saves transcripts and assistant audio with the task.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Say “Code task, …” to start work", style = MaterialTheme.typography.titleSmall)
            Caption(VOICE_CONFIRMATION_HINT)
            val mode = if (grant?.autoApprove == true) "Auto for eligible tools" else "Ask when required"
            val debug = if (grant?.debug == true) "Session debugging on" else "Debugging off"
            Caption("$mode · $debug")
            if (grant?.autoApprove == true && !target?.autoApproveTools.isNullOrEmpty()) {
                Caption("Eligible tools · ${target.autoApproveTools.joinToString()}")
            }
            Caption("Say “Approve” and the requested phrase for eligible tools. Publishing stays on screen.")
            if (blocked != null) Caption(blocked)
            state.problem?.let {
                Text(
                    it,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (choice != null) {
            Button(
                {
                    requesting = choice
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                },
                Modifier.fillMaxWidth(),
                enabled = requesting == null && !state.loadingHistory && !state.loading && blocked == null,
            ) {
                Icon(Icons.Outlined.Headphones, null)
                Text("Start voice call", Modifier.padding(start = 8.dp))
            }
        } else {
            Caption("Choose a provider in Settings to start a call.")
        }
    }
}

@Composable
private fun CallRepository(
    newTask: NewTask,
    target: CodeTarget,
    defaultModel: String?,
    state: SpeechState,
) {
    Text("${target.name} · ${target.branch}", style = MaterialTheme.typography.titleSmall)
    newTask.requestedBranch?.let { Caption("Task branch · $it") }
    Caption("${target.host} · ${newTask.model ?: defaultModel.orEmpty()}")
    state.checkout?.let {
        Caption("New worktree at ${it.base.take(8)}")
        if (it.changed > 0) {
            val changes = if (it.changed == 1) "1 local change stays" else "${it.changed} local changes stay"
            Caption("$changes in the original folder.")
        }
        if (!it.check) Caption("Automated checks are off on this computer.")
    }
    if (newTask.prompt.isNotBlank()) Caption("Typed instructions stay in your draft.")
}
