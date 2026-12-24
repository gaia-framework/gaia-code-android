package com.gaiaframework.code.android.feature.tasks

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
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.NavigationActions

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
                Text(current?.name ?: "All projects", maxLines = 1)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("All projects") }, {
                    filter(null)
                    menu = false
                })
                catalog.projects.sortedByDescending { it.pinned }.forEach { p ->
                    DropdownMenuItem({ Text(if (p.pinned)"Pinned · ${p.name}" else p.name) }, {
                        filter(p.id)
                        menu = false
                    })
                }
                HorizontalDivider()
                if (current != null) {
                    DropdownMenuItem({ Text(if (current.pinned)"Unpin project" else "Pin project") }, {
                        model.project(catalog, ProjectChange.PinProject(current.id, !current.pinned))
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Rename") }, {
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

@Composable internal fun Organize(
    catalog: CodeProjects,
    session: CodeSession,
    canArchive: Boolean,
    model: NavigationActions,
    enabled: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val id = session.id
    val item = catalog.item(id)
    Box {
        Tool(Icons.Outlined.MoreVert, "Organize session", enabled) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(if (item?.pinned == true)"Unpin" else "Pin") }, {
                menu = false
                model.project(catalog, ProjectChange.Pin(id, item?.pinned != true))
            })
            if (canArchive && !session.active) {
                val archived = catalog.archived(session)
                DropdownMenuItem({ Text(if (archived) "Restore session" else "Archive session") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Archive(session, !archived))
                })
            }
            if (item?.projectId != null) {
                DropdownMenuItem({ Text("Remove from project") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Assign(id, null))
                })
            }
            catalog.projects.filter { it.id != item?.projectId }.forEach { p ->
                DropdownMenuItem({ Text("Move to ${p.name}") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Assign(id, p.id))
                })
            }
        }
    }
}
