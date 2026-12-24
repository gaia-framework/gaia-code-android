package com.gaiaframework.code.android

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gaiaframework.code.Checkout
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        setContent {
            val model: Studio = viewModel()
            val ui by model.state.collectAsStateWithLifecycle()
            val hint by PendingHandoff.inbox.collectAsStateWithLifecycle()
            val preferences = remember { getSharedPreferences("navigation", MODE_PRIVATE) }
            LaunchedEffect(model) {
                model.initialize(
                    GrantStore(preferences),
                    preferences.getString("server", null).orEmpty(),
                    preferences.getString("selected", null).takeIf { hint == null },
                )
            }
            LaunchedEffect(hint, ui.access, ui.busy) {
                val request = hint ?: return@LaunchedEffect
                if (ui.access == null || ui.busy) {
                    delay(request.remaining.coerceAtLeast(0))
                    PendingHandoff.inbox.compareAndSet(request, null)
                } else if (PendingHandoff.inbox.compareAndSet(request, null) && request.remaining > 0) {
                    model.openHandoff(request.route)
                }
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.foreground() }
            LaunchedEffect(ui.server, ui.selected?.id, ui.busy) {
                if (ui.access != null && ui.server.isNotBlank() && !ui.busy) {
                    preferences.edit {
                        putString("server", ui.server)
                        putString("selected", ui.selected?.id)
                    }
                }
            }
            AppTheme {
                if (ui.access == null) {
                    PairScreen(
                        ui,
                        hint != null,
                        preferences.getString("server", null).orEmpty(),
                        model::retryPairing,
                        {
                            PendingHandoff.inbox.value = null
                            model.forgetPairing()
                        },
                    ) { server, code, keep ->
                        val origin = runCatching { endpoint(server).toString() }.getOrNull()
                        val resume =
                            preferences.getString("selected", null).takeIf {
                                hint == null &&
                                    origin == preferences.getString("server", null)
                            }
                        model.connect(server, code, resume, keep)
                    }
                } else {
                    Workbench(ui, model) {
                        PendingHandoff.inbox.value = null
                        preferences.edit { remove("selected") }
                        model.disconnect()
                    }
                }
            }
        }
    }
}

@Composable internal fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors =
        when {
            Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> darkColorScheme(primary = Color(0xff9edafa))
            else -> lightColorScheme(primary = Color(0xff145d85))
        }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding().imePadding()) { content() }
        }
    }
}

@Composable private fun PairScreen(
    ui: StudioState,
    openingTask: Boolean,
    last: String,
    retry: () -> Unit,
    forget: () -> Unit,
    onConnect: (String, String, Boolean) -> Unit,
) {
    var server by remember { mutableStateOf(last) }
    var code by remember { mutableStateOf("") }
    var rememberDevice by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { code = "" }
    val canConnect = !ui.busy && server.isNotBlank() && code.isNotBlank()

    fun submit() {
        if (canConnect) {
            onConnect(server, code, rememberDevice)
            code = ""
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.Code, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
            Text("GAIA Code", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            if (ui.canRetryPairing) {
                Text(ui.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                Text(ui.server, style = MaterialTheme.typography.bodySmall)
                Button(retry, enabled = !ui.busy) { Text("Retry saved connection") }
                TextButton(forget, enabled = !ui.busy) { Text("Forget saved connection") }
            }
            if (openingTask) Text("Connect to the same GAIA server and account to open the requested session.")
            Text("Enter your trusted server and a one-time code from GAIA. Open More, then Code preview and choose Pair GAIA Code.")
            OutlinedTextField(
                server,
                {
                    server = it
                },
                Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !ui.busy,
                label = {
                    Text("Server URL")
                },
                placeholder = { Text("https://gaia.example") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                code,
                {
                    code = it
                },
                Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !ui.busy,
                label = {
                    Text("Pairing code")
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = rememberDevice, role = Role.Checkbox, enabled = !ui.busy) { rememberDevice = it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(rememberDevice, null, enabled = !ui.busy)
                Text("Stay connected until this pairing expires", Modifier.padding(start = 10.dp))
            }
            if (!ui.canRetryPairing) ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(::submit, Modifier.fillMaxWidth(), enabled = canConnect) {
                Text(if (ui.busy)"Connecting…" else "Connect")
            }
        }
    }
}

@Composable internal fun Tool(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    IconButton(onClick = click, enabled = enabled) { Icon(icon, label) }
}

@Composable internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun Workbench(
    ui: StudioState,
    model: Studio,
    disconnect: () -> Unit,
) {
    val navigationState = rememberLazyListState()
    var exit by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shell = ui.shell != null && ui.panel == Panel.TERMINAL
    LaunchedEffect(ui.selected?.id, ui.selected?.active, shell, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(
                    if (shell) {
                        1000L
                    } else if (ui.selected?.active == true) {
                        3000L
                    } else {
                        15000L
                    },
                )
                model.poll()
            }
        }
    }

    fun back() {
        when {
            ui.busy -> return
            ui.dirty -> discard = true
            ui.shell != null -> model.panel(Panel.TERMINAL)
            ui.panel != Panel.TASK -> model.panel(Panel.TASK)
            else -> model.selectId(null)
        }
    }
    BackHandler(ui.selected != null) { back() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.selected != null) {
                Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Back", !ui.busy) { back() }
            } else {
                Icon(Icons.Outlined.Code, null, Modifier.padding(horizontal = 8.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                ui.selected?.title ?: "GAIA Code",
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Tool(Icons.Outlined.Refresh, "Refresh", !ui.busy) { model.refresh() }
            Tool(Icons.AutoMirrored.Outlined.Logout, "Disconnect") { exit = true }
        }
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        CheckoutNotice(ui.checkout)
        ui.error?.let { message ->
            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                Tool(Icons.Outlined.Close, "Dismiss") { model.dismiss() }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 800.dp
            Row(Modifier.fillMaxSize()) {
                if (wide || ui.selected == null) {
                    val navigation = if (wide) Modifier.width(300.dp) else Modifier.weight(1f)
                    Column(
                        navigation.fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                    ) {
                        Navigation(ui, model, navigationState, model::compose)
                    }
                }
                if (ui.selected != null) {
                    key(ui.selected.id) {
                        Column(Modifier.weight(1f)) {
                            val panels = ui.panels
                            if (panels.size > 1) {
                                PrimaryTabRow(selectedTabIndex = panels.indexOf(ui.panel).coerceAtLeast(0)) {
                                    panels.forEach { panel ->
                                        Tab(
                                            selected = ui.panel == panel,
                                            onClick = { model.panel(panel) },
                                            enabled = !ui.busy,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text(panel.title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                            }
                            Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                                when (ui.panel) {
                                    Panel.TASK -> Task(ui, model, ui.selected)
                                    Panel.CHANGES -> Changes(ui, model, ui.selected)
                                    Panel.FILES -> Files(ui, model)
                                    Panel.TERMINAL -> Terminal(ui, model)
                                    Panel.SIDE -> Questions(ui, model)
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
    if (ui.catalog != null && ui.access != null) {
        Routines(ui.catalog, ui.access, ui.busy, { model.catalog(false) }, model::runRoutine, model::openRun)
    }
    ui.hosted?.let { HostedChecks(it, ui.selected?.commitSha, model::inspectCi) }
    ui.newTask?.let { Start(requireNotNull(ui.access), model, it, ui.busy, ui.error) }
    if (exit) {
        val detail = if (ui.dirty) "Unsaved file edits will be lost." else "This revokes this pairing."
        Confirm("Disconnect from GAIA Code?", "$detail Server tasks will continue.", "Disconnect", {
            exit =
                false
        }, disconnect)
    }
    if (discard) {
        Confirm("Discard file edits?", "This closes the editor and drops unsaved text.", "Discard", { discard = false }) {
            model.discard()
            discard =
                false
        }
    }
}

@Composable internal fun Confirm(
    title: String,
    text: String,
    label: String,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = cancel, title = {
        Text(title)
    }, text = { Text(text) }, confirmButton = { Button(accept) { Text(label) } }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable private fun ColumnScope.Navigation(
    ui: StudioState,
    model: Studio,
    listState: LazyListState,
    create: () -> Unit,
) {
    val filter = ui.browser
    val catalog = ui.projects
    val canArchive = ui.access?.archive == true && catalog != null
    val current = catalog?.projects?.find { it.id == filter.projectId }
    val enabled = !ui.busy && !ui.dirty && ui.shell == null
    val groups = filter.groups(ui.sessions, catalog, canArchive)
    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (ui.access?.canCreate == true && ui.access.targets.isNotEmpty()) {
            item {
                FilledTonalButton(create, Modifier.fillMaxWidth(), enabled = enabled) {
                    Icon(Icons.Outlined.Add, null)
                    Text("New task", Modifier.padding(start = 6.dp))
                }
            }
        }
        if (ui.access?.routines == true) {
            item {
                OutlinedButton({ model.catalog(true) }, Modifier.fillMaxWidth(), enabled = ui.canStartRoutine) { Text("Routines") }
            }
        }
        if (ui.sessions.isNotEmpty() || filter.query.isNotBlank()) {
            item {
                OutlinedTextField(filter.query, {
                    model.filter(filter.copy(query = it))
                }, Modifier.fillMaxWidth(), label = {
                    Text(
                        "Search sessions",
                    )
                }, singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) })
            }
        }
        if (catalog != null) item { ProjectBar(catalog, current, model, !ui.busy) { model.filter(filter.copy(projectId = it)) } }
        if (canArchive) {
            item {
                FilterChip(filter.archived, { model.filter(filter.copy(archived = !filter.archived)) }, label = { Text("Archived") })
            }
        }
        if (!enabled &&
            !ui.busy
        ) {
            item { Caption(if (ui.dirty)"Save or discard your edits to switch." else "Close the terminal to switch tasks.") }
        }
        if (groups.isEmpty() && !ui.busy) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Code, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                    val empty = ui.sessions.isEmpty()
                    Text(if (empty) "No sessions yet." else "No matches.", style = MaterialTheme.typography.titleMedium)
                    val advice =
                        when {
                            !empty -> "Try a different search or project."
                            ui.access?.canCreate == true && ui.access.targets.isNotEmpty() -> "Start a new task to work on a repository."
                            ui.access?.routines == true -> "Run an approved routine to start your first session."
                            else -> "Sessions shared with this account will appear here."
                        }
                    Text(
                        advice,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        groups.forEach { (label, items, pinned) ->
            item {
                Text(
                    (if (pinned) "Pinned project · " else "") + label + " · " + items.size,
                    Modifier.padding(10.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            items(items, key = { it.id }) { s ->
                val selected = ui.selected?.id == s.id
                Surface(
                    onClick = {
                        model.selectId(s.id)
                    },
                    enabled = enabled && !selected,
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ) {
                    Row(Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Caption(s.repository + " · " + s.state)
                            Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(s.branch, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        if (catalog != null) Organize(catalog, s, canArchive && enabled, model, !ui.busy)
                    }
                }
            }
        }
    }
}

@Composable private fun CheckoutNotice(state: Checkout) {
    val message =
        when (state) {
            Checkout.CURRENT -> return
            Checkout.CHANGED -> "Files changed since review. Rerun checks from Changes to refresh this review."
            Checkout.OFFLINE -> "Local Agent offline. Reconnect it to verify the saved review."
            Checkout.UNVERIFIED -> "Waiting for the Local Agent to verify this review."
        }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
