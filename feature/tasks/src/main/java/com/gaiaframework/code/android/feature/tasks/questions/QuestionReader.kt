package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.tasks.activity.QuestionContent
import kotlinx.coroutines.launch

@Composable internal fun OpenQuestionButton(open: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val icon = Icons.AutoMirrored.Outlined.HelpOutline
        if (maxWidth < 164.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Tool(icon, "Open question", click = open)
        } else {
            TextButton(onClick = open) {
                Icon(icon, null, Modifier.size(20.dp))
                Text("Open question", Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The same reply draft in a single scroll area, independent of the task pane's height. */
@Composable internal fun QuestionReader(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
    callControls: (@Composable () -> Unit)?,
    close: () -> Unit,
) {
    val scroll = key(question.id, ui.questionDrafts?.index) { rememberScrollState() }
    val scope = rememberCoroutineScope()
    val moreBelow by remember(scroll) { derivedStateOf { scroll.canScrollForward } }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val showTitle = maxHeight >= if (callControls != null) 212.dp else 144.dp
                val showCall = maxHeight >= 140.dp
                val jumpFits = maxWidth >= 240.dp * LocalDensity.current.fontScale

                Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                    if (showCall) callControls?.invoke()
                    if (showTitle) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val title = if (question.items != null) "Questions" else "Question"
                            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if (moreBelow && ui.canAnswer && jumpFits) {
                                val reviewing = ui.questionDrafts?.reviewing == true
                                TextButton({ scope.launch { scroll.animateScrollTo(scroll.maxValue) } }) {
                                    Text(if (reviewing) "Go to submit" else "Go to reply")
                                }
                            }
                            Tool(Icons.Outlined.Close, "Close question", click = close)
                        }
                    }

                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scroll)
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuestionContent(ui, model, question, callControls != null, fullScreen = true)
                    }
                }
            }
        }
    }
}
