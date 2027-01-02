package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.tasks.composer.EntryDialog
import com.gaiaframework.code.validSessionTitle

@Composable internal fun ProjectBar(
    catalog: CodeProjects,
    current: CodeProject?,
    model: NavigationActions,
    enabled: Boolean,
    filter: (String?) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton({ menu = true }) {
                Text(current?.name ?: "All projects", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("All projects") }, {
                    filter(null)
                    menu = false
                })
                catalog.projects.sortedByDescending { it.pinned }.forEach { p ->
                    DropdownMenuItem({ Text(if (p.pinned) "Pinned · ${p.name}" else p.name) }, {
                        filter(p.id)
                        menu = false
                    })
                }
                if (current != null) {
                    HorizontalDivider()
                    DropdownMenuItem({ Text(if (current.pinned) "Unpin project" else "Pin project") }, {
                        model.project(catalog, ProjectChange.PinProject(current.id, !current.pinned))
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Rename project") }, {
                        edit = "Rename"
                        name = current.name
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Remove project") }, {
                        edit = "Remove"
                        menu = false
                    }, enabled = enabled)
                }
            }
        }
        Tool(Icons.Outlined.CreateNewFolder, "New project", enabled) {
            edit = "Create"
            name = ""
        }
    }
    if (edit == "Remove" && current != null) {
        Confirm("Remove this project?", current.name, "Remove", { edit = null }) {
            model.project(catalog, ProjectChange.Remove(current.id))
            edit = null
        }
    }
    if (edit == "Create" || edit == "Rename") {
        EntryDialog("$edit project", "Project name", name, { name = it }, "Save", { edit = null }) {
            val action = if (edit == "Rename" && current != null) ProjectChange.Rename(current.id, name) else ProjectChange.Create(name)
            model.project(catalog, action)
            edit = null
        }
    }
}

@Composable
private fun ReviewMenuItem(
    label: String,
    action: (() -> Unit)?,
    close: () -> Unit,
) {
    if (action == null) return
    DropdownMenuItem({ Text(label) }, {
        close()
        action()
    })
}

@Composable internal fun Organize(
    ui: WorkbenchState,
    session: CodeSession,
    model: NavigationActions,
    reviewChanges: (() -> Unit)? = null,
    inspectChecks: (() -> Unit)? = null,
) {
    val catalog = ui.projects
    if (catalog == null && ui.access?.renameSessions != true && reviewChanges == null && inspectChecks == null) return
    val id = session.id
    var menu by remember(id) { mutableStateOf(false) }
    var moving by remember(id) { mutableStateOf(false) }
    var editing by remember(id) { mutableStateOf<CodeSession?>(null) }
    var name by remember(id) { mutableStateOf("") }
    val item = catalog?.item(id)
    Box {
        Tool(Icons.Outlined.MoreVert, "Organize session", !ui.busy) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            ReviewMenuItem("Review changes", reviewChanges) { menu = false }
            ReviewMenuItem("GitHub checks", inspectChecks) { menu = false }
            if (ui.access?.renameSessions == true) {
                DropdownMenuItem({ Text("Rename session") }, {
                    editing = session
                    name = session.title
                    menu = false
                }, enabled = ui.canRename(session))
            }
            if (catalog != null) {
                DropdownMenuItem({ Text(if (item?.pinned == true) "Unpin" else "Pin") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Pin(id, item?.pinned != true))
                })
                if (catalog.projects.isNotEmpty()) {
                    DropdownMenuItem({ Text("Move to project") }, {
                        menu = false
                        moving = true
                    })
                }
                SessionAlertMenu(ui, session) { change ->
                    menu = false
                    model.project(catalog, change)
                }
            }
        }
        if (catalog != null) {
            DropdownMenu(moving, { moving = false }) {
                if (item?.projectId != null) {
                    DropdownMenuItem({ Text("Remove from project") }, {
                        moving = false
                        model.project(catalog, ProjectChange.Assign(id, null))
                    })
                    HorizontalDivider()
                }
                catalog.projects.sortedByDescending { it.pinned }.forEach { p ->
                    DropdownMenuItem({ Text(p.name) }, {
                        moving = false
                        model.project(catalog, ProjectChange.Assign(id, p.id))
                    }, enabled = p.id != item?.projectId)
                }
            }
        }
    }
    editing?.let { original ->
        EntryDialog(
            "Rename session",
            "Session name",
            name,
            { name = it },
            "Save",
            { editing = null },
            busy = ui.busy,
            valid = ui.canRename(session) && validSessionTitle(name) && name.trim() != original.title,
            details = {
                if (name.isNotBlank() && !validSessionTitle(name)) Text("Use one line with up to 120 characters.")
            },
        ) {
            model.rename(original, name)
            editing = null
        }
    }
}

@Composable
private fun SessionAlertMenu(
    ui: WorkbenchState,
    session: CodeSession,
    changeProject: (ProjectChange) -> Unit,
) {
    val catalog = ui.projects ?: return
    session.acknowledgment(ui.access, catalog)?.let { change ->
        DropdownMenuItem({ Text(if (change.acknowledged) "Acknowledge failure" else "Undo acknowledgment") }, {
            changeProject(change)
        })
    }
    if (ui.access?.archive == true && !session.active) {
        val archived = catalog.archived(session)
        DropdownMenuItem({ Text(if (archived) "Restore session" else "Archive session") }, {
            changeProject(ProjectChange.Archive(session, !archived))
        }, enabled = !ui.dirty && ui.shell == null)
    }
}
