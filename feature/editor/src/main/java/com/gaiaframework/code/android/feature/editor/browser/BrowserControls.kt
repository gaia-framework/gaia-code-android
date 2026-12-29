package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.browser.BrowserController
import com.gaiaframework.code.android.feature.session.browser.BrowserState
import com.gaiaframework.code.android.feature.session.browser.inputTarget
import com.gaiaframework.code.browser.BrowserCommand
import com.gaiaframework.code.browser.BrowserSession

private enum class Sheet { RELEASE, STOP, TABS, ADDRESS, NEW_TAB, TYPE, ACTIVITY }

private fun BrowserSession.handoffMessage(): String {
    val destination =
        when {
            kind != "chrome" -> label
            tabs.size > 1 -> "the ${tabs.size} Chrome tabs you explicitly shared"
            else -> "the Chrome tab you explicitly shared"
        }
    val background =
        when {
            kind != "chrome" -> ""
            tabs.size > 1 -> " These tabs stay shared in the background until you stop sharing."
            else -> " This tab stays shared in the background until you stop sharing."
        }
    return "The agent can use $destination on your next prompt. Screenshots and page content may go to your model " +
        "and be stored with this run. Take over to pause agent interaction.$background"
}

@Composable
internal fun BrowserControls(
    page: BrowserSession,
    state: BrowserState,
    controller: BrowserController,
    viewport: BrowserViewport,
    compact: Boolean,
    zoomed: Boolean,
    toggleZoom: () -> Unit,
) {
    val target = state.target
    var sheet by remember(page.inputTarget, state.error) {
        mutableStateOf<Sheet?>(null)
    }
    var menu by remember(page.inputTarget, state.error) { mutableStateOf(false) }
    val dismiss = { sheet = null }

    fun send(command: BrowserCommand) {
        dismiss()
        controller.send(page, command)
    }
    val desktop = page.kind == "computer"
    val stopLabel = if (desktop) "Return control" else "Stop browser"
    val navigation = BrowserNavigationOptions(page, target != null)
    val owner = if (page.human) "You’re in control" else "Agent in control"
    val colors = MaterialTheme.colorScheme

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(owner, style = MaterialTheme.typography.titleSmall, color = if (page.human) colors.onSurface else colors.primary)
            if (!compact) {
                Text(page.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (page.allows("takeover")) {
            FilledTonalButton({ send(BrowserCommand.takeover) }, enabled = state.canManage) { Text("Take over") }
        } else if (page.allows("release")) {
            FilledTonalButton({ sheet = Sheet.RELEASE }, enabled = state.ready) { Text("Give control") }
        }
        if (page.allows("close")) {
            IconButton({ sheet = Sheet.STOP }, enabled = state.canManage) {
                Icon(Icons.Outlined.StopCircle, stopLabel, tint = if (desktop) colors.primary else colors.error)
            }
        }
        Box {
            Tool(Icons.Outlined.MoreVert, if (desktop) "Desktop options" else "Browser options", !state.busy) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                BrowserMenu(
                    page,
                    state,
                    controller,
                    viewport,
                    compact,
                    zoomed,
                    toggleZoom,
                    navigation,
                    dismiss = { menu = false },
                    show = { sheet = it },
                    send = ::send,
                )
            }
        }
    }

    if (!compact && !state.paused) {
        BrowserNavigationBar(page, state, viewport, navigation, { sheet = it }, ::send)
    }
    when (sheet) {
        null -> Unit
        Sheet.RELEASE ->
            Confirm(
                "Give the agent control?",
                page.handoffMessage(),
                "Give control",
                dismiss,
            ) { send(BrowserCommand.release) }
        Sheet.STOP ->
            Confirm(
                if (desktop) "Return desktop control?" else "Stop this browser?",
                if (desktop) {
                    "Your view closes and the original run can use the desktop again."
                } else if (page.kind == "chrome") {
                    "This ends sharing for all selected tabs. Your tabs stay open in Chrome and the coding task continues."
                } else {
                    "This ends the browser for everyone on this task. The coding task continues."
                },
                stopLabel,
                dismiss,
            ) { send(BrowserCommand.close) }
        Sheet.TABS -> BrowserTabs(page, navigation.newTab, dismiss, { sheet = Sheet.NEW_TAB }, ::send)
        Sheet.ACTIVITY -> BrowserEvents(page, dismiss)
        Sheet.TYPE -> BrowserTyping(page, dismiss, ::send)
        Sheet.NEW_TAB, Sheet.ADDRESS -> if (target != null) BrowserAddress(page, target, sheet == Sheet.NEW_TAB, dismiss, ::send)
    }
}

@Composable
private fun TabCount(
    count: Int,
    enabled: Boolean,
    show: () -> Unit,
) {
    IconButton(onClick = show, enabled = enabled) {
        Box(
            Modifier
                .clearAndSetSemantics {
                    contentDescription = "Browser tabs"
                    stateDescription = if (count == 1) "1 tab" else "$count tabs"
                }.sizeIn(minWidth = 22.dp, minHeight = 22.dp)
                .border(2.dp, LocalContentColor.current, MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(count.toString(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

private class BrowserNavigationOptions(
    page: BrowserSession,
    hasTarget: Boolean,
) {
    val typing = page.allows("text") || page.allows("key")
    val canNavigate = hasTarget && page.allows("navigate")
    val newTab = hasTarget && page.allows("newTab")
    val tabs = page.tabs.isNotEmpty() || newTab
}

@Composable
private fun BrowserMenu(
    page: BrowserSession,
    state: BrowserState,
    controller: BrowserController,
    viewport: BrowserViewport,
    compact: Boolean,
    zoomed: Boolean,
    toggleZoom: () -> Unit,
    navigation: BrowserNavigationOptions,
    dismiss: () -> Unit,
    show: (Sheet) -> Unit,
    send: (BrowserCommand) -> Unit,
) {
    val desktop = page.kind == "computer"

    @Composable fun option(
        title: String,
        action: () -> Unit,
    ) {
        DropdownMenuItem(text = { Text(title) }, onClick = {
            dismiss()
            action()
        })
    }
    option(if (desktop) "Desktop activity" else "Browser activity") { show(Sheet.ACTIVITY) }
    if (!state.paused && page.jpeg != null) {
        val fit = if (desktop) "Fit desktop" else "Fit page"
        option(if (zoomed) fit else "Zoom in", toggleZoom)
    }
    if (state.ready) {
        if (compact && navigation.canNavigate) option("Go to address") { show(Sheet.ADDRESS) }
        if (compact && navigation.typing) option("Keyboard") { show(Sheet.TYPE) }
        if (compact && navigation.tabs) option("Browser tabs") { show(Sheet.TABS) }
        if (navigation.newTab) option("New tab") { show(Sheet.NEW_TAB) }
        if (page.allows("back") && compact) option("Back") { send(BrowserCommand.back) }
        if (page.allows("forward")) option("Forward") { send(BrowserCommand.forward) }
        if (page.allows("reload")) option("Reload page") { send(BrowserCommand.reload) }
        if (page.allows("resize")) option("Fit to pane") { send(BrowserCommand.resize(viewport)) }
        option("Pause view") { controller.pause() }
    }
    option(if (state.paused) "Resume view" else "Refresh frame", controller::refresh)
}

@Composable
private fun BrowserNavigationBar(
    page: BrowserSession,
    state: BrowserState,
    viewport: BrowserViewport,
    navigation: BrowserNavigationOptions,
    show: (Sheet) -> Unit,
    send: (BrowserCommand) -> Unit,
) {
    val desktop = page.kind == "computer"
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (page.allows("back")) Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Go back", state.ready) { send(BrowserCommand.back) }
        if (viewport.width > 450 && page.allows("forward")) {
            Tool(Icons.AutoMirrored.Outlined.ArrowForward, "Go forward", state.ready) { send(BrowserCommand.forward) }
        }
        if (viewport.width > 380 && page.allows("reload")) {
            Tool(Icons.Outlined.Refresh, "Reload page", state.ready) { send(BrowserCommand.reload) }
        }
        Surface(
            onClick = { show(if (navigation.canNavigate) Sheet.ADDRESS else Sheet.ACTIVITY) },
            enabled = state.ready,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerHigh,
        ) {
            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    if (page.kind == "chrome") {
                        page.activeTab?.title?.takeIf { it.isNotBlank() } ?: page.address.ifBlank { page.label }
                    } else {
                        page.address.ifBlank { page.label }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
        if (navigation.typing) {
            Tool(Icons.Outlined.Keyboard, if (desktop) "Desktop keyboard" else "Browser keyboard", state.ready) {
                show(Sheet.TYPE)
            }
        }
        if (navigation.tabs) TabCount(page.tabs.size, state.ready) { show(Sheet.TABS) }
    }
}
