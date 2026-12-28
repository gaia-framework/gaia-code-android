package com.gaiaframework.code.android.feature.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Web
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable
internal fun WorkspaceTabs(
    ui: WorkbenchState,
    select: (Panel) -> Unit,
    close: () -> Unit,
    expanded: Boolean,
    toggle: (() -> Unit)?,
) {
    if (ui.panels.size < 2) return
    val tools = ui.openTabs
    val focused = ui.panel
    val active = focused != Panel.TASK
    val edge = MaterialTheme.colorScheme.surface
    var menu by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(focused, scroll.maxValue) {
        if (active) reveal.bringIntoView() else scroll.scrollTo(0)
    }

    fun title(tab: Panel) = if (tab == Panel.TERMINAL && ui.debugOnly) "Debug" else tab.title
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceTab("Task", !active, !ui.busy) { select(Panel.TASK) }
        Row(
            Modifier
                .weight(1f)
                .drawWithContent {
                    drawContent()
                    val fade = 24.dp.toPx().coerceAtMost(size.width / 3)
                    if (scroll.canScrollBackward && fade > 0) {
                        drawRect(Brush.horizontalGradient(listOf(edge, Color.Transparent), endX = fade))
                    }
                    if (scroll.canScrollForward && fade > 0) {
                        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, edge), startX = size.width - fade, endX = size.width))
                    }
                }.horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (panel in tools) {
                key(panel) {
                    val selected = focused == panel
                    Row(
                        if (selected) Modifier.bringIntoViewRequester(reveal) else Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val label = title(panel)
                        WorkspaceTab(label, selected, !ui.busy) { select(panel) }
                        if (selected) Tool(Icons.Outlined.Close, "Close $label tab", !ui.busy, close)
                    }
                }
            }
        }
        Box {
            Tool(Icons.Outlined.Add, "Open workspace tab", !ui.busy) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ui.panels.filter { it != Panel.TASK }.forEach { panel ->
                    DropdownMenuItem(
                        text = { Text(title(panel)) },
                        leadingIcon = { Icon(panel.icon(), null) },
                        trailingIcon = {
                            if (panel in tools) Icon(Icons.Outlined.Check, "Open tab")
                        },
                        onClick = {
                            menu = false
                            select(panel)
                        },
                    )
                }
            }
        }
        if (toggle != null && active) {
            if (expanded) {
                Tool(Icons.Outlined.FullscreenExit, "Show conversation", click = toggle)
            } else {
                Tool(Icons.Outlined.Fullscreen, "Expand workspace", click = toggle)
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun WorkspaceTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    click: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .widthIn(min = 48.dp)
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = click)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            Modifier
                .widthIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .background(if (selected) colors.secondaryContainer else colors.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun Panel.icon() =
    when (this) {
        Panel.TASK, Panel.SIDE -> Icons.Outlined.ChatBubbleOutline
        Panel.CHANGES -> Icons.Outlined.Difference
        Panel.CHECKS -> Icons.AutoMirrored.Outlined.FactCheck
        Panel.FILES -> Icons.Outlined.FolderOpen
        Panel.TERMINAL -> Icons.Outlined.Terminal
        Panel.LIVE -> Icons.Outlined.Web
        Panel.BROWSER -> Icons.Outlined.Language
    }
