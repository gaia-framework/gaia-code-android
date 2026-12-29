package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.agents.AgentRole
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.agents.AgentInspector
import com.gaiaframework.code.android.feature.session.agents.AgentPanel
import com.gaiaframework.code.android.feature.session.agents.TranscriptRequest
import com.gaiaframework.code.android.feature.tasks.activity.AnswerText
import com.gaiaframework.code.android.feature.tasks.activity.dateTime
import com.gaiaframework.code.android.feature.tasks.activity.percent
import com.gaiaframework.code.android.feature.tasks.composer.ContextDetails
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AgentDetailPage(
    panel: AgentPanel,
    agent: RunAgent,
    inspector: AgentInspector,
    callControls: @Composable () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, panel.activityId, agent.id, agent.active) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                val latest = inspector.state.value ?: break
                if (latest.selectedId != agent.id || latest.activityId != panel.activityId) break
                if (latest.following) inspector.load()
                if (!agent.active || inspector.state.value?.unavailable == true) break
                delay(5000)
            } while (true)
        }
    }

    val scope = rememberCoroutineScope()
    val load: (TranscriptRequest) -> Unit = { request -> scope.launch { inspector.load(request) } }
    Dialog(
        onDismissRequest = inspector::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 1160.dp).fillMaxSize()) {
                    PageHeader(panel, agent, inspector) { load(TranscriptRequest.LATEST) }
                    callControls()
                    HorizontalDivider()
                    key(panel.activityId, agent.id) {
                        PageBody(agent, panel, load)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageHeader(
    panel: AgentPanel,
    agent: RunAgent,
    inspector: AgentInspector,
    refresh: () -> Unit,
) {
    val multiple = panel.agents.size > 1
    val stamp = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT) }
    val status = agent.status.replaceFirstChar { it.uppercase() }
    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(inspector::back) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (multiple) "Back to agents" else "Back to task")
        }
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(
                agent.name,
                modifier = Modifier.semantics { heading() },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Caption("$status · ${dateTime(agent.updatedAt, stamp)}")
        }
        IconButton(refresh, enabled = panel.loading == null) {
            Icon(Icons.Outlined.Refresh, "Load latest messages")
        }
        if (multiple) {
            IconButton(inspector::close) { Icon(Icons.Outlined.Close, "Close agents") }
        }
    }
}

@Composable
private fun PageBody(
    agent: RunAgent,
    panel: AgentPanel,
    load: (TranscriptRequest) -> Unit,
) {
    var changesShown by rememberSaveable { mutableStateOf(false) }
    val assignment: LazyListScope.() -> Unit = {
        item("assignment") { Assignment(agent, panel) }
        if (agent.workspace != null || agent.integration != null || agent.changes.isNotEmpty()) {
            item("workspace") { Workspace(agent, changesShown) { changesShown = !changesShown } }
            if (changesShown || agent.changes.size <= 3) {
                itemsIndexed(agent.changes, key = { index, _ -> "file:$index" }) { _, file ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(file.path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text("+${file.additions}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text("−${file.deletions}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 760.dp
        val padding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center) {
            if (split) {
                LazyColumn(
                    Modifier.width(324.dp).fillMaxHeight(),
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = assignment,
                )
                VerticalDivider()
            }
            LazyColumn(
                Modifier.widthIn(max = 780.dp).fillMaxSize().testTag("agent-transcript"),
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!split) {
                    assignment()
                    item("divider") { HorizontalDivider() }
                }
                transcript(panel, agent, load)
            }
        }
    }
}

@Composable
private fun Assignment(
    agent: RunAgent,
    panel: AgentPanel,
) {
    val ready = panel.loaded || panel.unavailable || panel.failed != null
    val assignment =
        remember(agent.task, panel.messages) {
            agent.task.takeUnless { panel.includesPreview(AgentRole.LEAD, it) }
        }
    val summaryText = agent.summary
    val summary =
        remember(summaryText, panel.messages) {
            summaryText.orEmpty().takeUnless { panel.includesPreview(AgentRole.ASSISTANT, it) }
        }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (ready && !assignment.isNullOrBlank()) "Assignment" else "Agent details",
                    Modifier.testTag("agent-details"),
                    style = MaterialTheme.typography.titleSmall,
                )
                Caption(listOfNotNull(agent.team?.takeIf { it.isNotBlank() }, agent.model).joinToString(" · "))
            }
            agent.context?.takeIf { it.percent != null }?.let { context ->
                var open by rememberSaveable { mutableStateOf(false) }
                IconButton({ open = true }) { Icon(Icons.Outlined.DataUsage, "Agent context") }
                if (open) {
                    AlertDialog(
                        onDismissRequest = { open = false },
                        title = { Text("Agent context") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) { ContextDetails(context) }
                        },
                        confirmButton = { TextButton({ open = false }) { Text("Close") } },
                    )
                }
            }
        }
        if (ready && !assignment.isNullOrBlank()) {
            SelectionContainer { AnswerText(assignment, MaterialTheme.typography.bodyMedium) }
        }
        if (ready && !summary.isNullOrBlank()) {
            Text("Summary", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
            SelectionContainer { AnswerText(summary, MaterialTheme.typography.bodyMedium) }
        }
    }
}

private val whitespace = Regex("\\s+")

/** Summaries on older activities can be truncated or flattened versions of the full messages. */
private fun AgentPanel.includesPreview(
    role: AgentRole,
    text: String,
): Boolean {
    val preview = text.trim().replace(whitespace, " ")
    if (preview.isBlank()) return false
    return messages.any { it.role == role && matchesAgentPreview(it.text, preview) }
}

internal fun matchesAgentPreview(
    message: String,
    preview: String,
): Boolean {
    val prefix = preview.removeSuffix("…").removeSuffix("...")
    if (prefix.isBlank()) return false
    val body = message.trim().replace(whitespace, " ")
    val truncated = preview != prefix

    // The status preview can join paragraphs with a middle dot. Keep the original message intact.
    fun matches(candidate: String) = if (truncated) body.startsWith(candidate) else body == candidate

    return matches(prefix) || ('·' in prefix && matches(prefix.replace(" · ", " ")))
}

@Composable
private fun Workspace(
    agent: RunAgent,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val label =
            when (agent.workspace) {
                "shared" -> "Shared workspace"
                "isolated" -> "Separate worktree"
                else -> "Workspace"
            }
        Text(label, style = MaterialTheme.typography.titleSmall)
        if (agent.workspace == "shared") Caption("Edits apply directly to the task, subject to revision and approval checks.")
        val state = agent.integrationLabel
        if (state != null) {
            val color = if (agent.integration == "conflict") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Text(state, style = MaterialTheme.typography.labelLarge, color = color)
        }
        if (agent.workspace == "isolated" && (state == null || agent.integration == "pending")) {
            Caption("Changes stay separate until the lead imports them.")
        }
        if (agent.changes.size > 3) {
            TextButton(toggle) {
                Text(if (expanded) "Hide files" else "Show ${agent.changes.size} files")
                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
            }
        }
    }
}
