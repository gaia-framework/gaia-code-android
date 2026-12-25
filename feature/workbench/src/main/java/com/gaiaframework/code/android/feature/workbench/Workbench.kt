package com.gaiaframework.code.android.feature.workbench

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.editor.Files
import com.gaiaframework.code.android.feature.editor.Terminal
import com.gaiaframework.code.android.feature.review.Changes
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.tasks.HostedChecks
import com.gaiaframework.code.android.feature.tasks.LinkedTasksDialog
import com.gaiaframework.code.android.feature.tasks.Navigation
import com.gaiaframework.code.android.feature.tasks.Questions
import com.gaiaframework.code.android.feature.tasks.Routines
import com.gaiaframework.code.android.feature.tasks.Start
import com.gaiaframework.code.android.feature.tasks.Task
import com.gaiaframework.code.android.feature.tasks.WorkflowDialog
import kotlinx.coroutines.delay

@Composable fun Workbench(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    disconnect: () -> Unit,
) {
    val selected = ui.selected
    val navigationState = rememberLazyListState()
    var exit by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shell = ui.shell != null && ui.panel == Panel.TERMINAL
    LaunchedEffect(selected?.id, selected?.active, shell, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(
                    if (shell) {
                        1000L
                    } else if (selected?.active == true) {
                        3000L
                    } else {
                        15000L
                    },
                )
                model.navigation.poll()
            }
        }
    }

    fun back() {
        when {
            ui.busy -> return
            ui.dirty -> discard = true
            ui.shell != null -> model.editor.panel(Panel.TERMINAL)
            ui.panel != Panel.TASK -> model.editor.panel(Panel.TASK)
            else -> model.navigation.selectId(null)
        }
    }
    BackHandler(selected != null) { back() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) {
                Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Back", !ui.busy) { back() }
            } else {
                Icon(Icons.Outlined.Code, null, Modifier.padding(horizontal = 8.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                selected?.title ?: "GAIA Code",
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (ui.supportsLinks) {
                Tool(Icons.AutoMirrored.Outlined.CompareArrows, "Linked tasks", ui.canLink) { model.linked.open() }
            }
            Tool(Icons.Outlined.Refresh, "Refresh", !ui.busy) { model.navigation.refresh() }
            Tool(Icons.AutoMirrored.Outlined.Logout, "Disconnect") { exit = true }
        }
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        CheckoutNotice(ui.checkout)
        if (ui.pendingDraft != null && ui.interactive && ui.panel != Panel.FILES) {
            androidx.compose.material3.TextButton(
                onClick = { model.editor.panel(Panel.FILES) },
                enabled = !ui.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Review unsaved file edits") }
        }
        ui.error?.let { message ->
            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                Tool(Icons.Outlined.Close, "Dismiss") { model.navigation.dismiss() }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 800.dp
            Row(Modifier.fillMaxSize()) {
                if (wide || selected == null) {
                    val navigation = if (wide) Modifier.width(300.dp) else Modifier.weight(1f)
                    Column(
                        navigation.fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                    ) {
                        Navigation(ui, model.navigation, navigationState, model.tasks)
                    }
                }
                if (selected != null) {
                    key(selected.id) {
                        Column(Modifier.weight(1f)) {
                            val panels = ui.panels
                            if (panels.size > 1) {
                                PrimaryTabRow(selectedTabIndex = panels.indexOf(ui.panel).coerceAtLeast(0)) {
                                    panels.forEach { panel ->
                                        Tab(
                                            selected = ui.panel == panel,
                                            onClick = { model.editor.panel(panel) },
                                            enabled = !ui.busy,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text(
                                                if (panel == Panel.TERMINAL &&
                                                    ui.debugOnly
                                                ) {
                                                    "Debug"
                                                } else {
                                                    panel.title
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                            Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                                when (ui.panel) {
                                    Panel.TASK -> Task(ui, model.tasks, model.review, model.editor::panel, selected)
                                    Panel.CHANGES -> Changes(ui, model.review, selected)
                                    Panel.FILES -> Files(ui, model.editor)
                                    Panel.TERMINAL -> Terminal(ui, model.editor)
                                    Panel.SIDE -> Questions(ui, model.tasks)
                                }
                            }
                        }
                    }
                } else if (wide) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text("Choose a task to open its workspace.", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
    val catalog = ui.catalog
    val access = ui.access
    if (catalog != null && access != null) {
        val workflow = ui.workflow
        if (workflow != null && access.workflows) {
            WorkflowDialog(workflow, catalog, access, ui.busy, ui.error, model.tasks.workflows)
        } else {
            Routines(
                catalog,
                access,
                ui.busy,
                { model.tasks.catalog(false) },
                model.tasks::runRoutine,
                model.tasks::openRun,
                model.tasks.workflows::show,
            )
        }
    }
    ui.linked?.let { LinkedTasksDialog(ui, it, model.linked) }
    ui.hosted?.let { HostedChecks(it, selected?.commitSha, model.tasks::inspectCi) }
    ui.newTask?.let { Start(requireNotNull(ui.access), model.tasks, it, ui.busy, ui.error) }
    if (exit) {
        val detail = "This revokes the pairing and removes local file drafts."
        Confirm("Disconnect from GAIA Code?", "$detail Server tasks will continue.", "Disconnect", {
            exit =
                false
        }, disconnect)
    }
    if (discard) {
        Confirm("Discard file edits?", "This closes the editor and drops unsaved text.", "Discard", { discard = false }) {
            model.editor.discard()
            discard =
                false
        }
    }
}
