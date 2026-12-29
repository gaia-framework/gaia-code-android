package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunContext
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.tasks.activity.RunInspector
import com.gaiaframework.code.android.feature.tasks.activity.dateTime
import com.gaiaframework.code.android.feature.tasks.activity.displayPercent
import com.gaiaframework.code.android.feature.tasks.activity.percent
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class ContextView {
    CLOSED,
    USAGE,
    RUN,
}

@Composable
internal fun ContextButton(
    turn: CodeTurn,
    budget: RunContext,
) {
    val run = turn.activity ?: return
    val percent = budget.percent ?: return
    val label = budget.displayPercent(percent).removePrefix("≈")
    val accuracy = if (budget.accuracy == "estimated") "estimated" else "measured"
    var view by rememberSaveable(run.id) { mutableStateOf(ContextView.CLOSED) }

    IconButton(
        onClick = { view = ContextView.USAGE },
        modifier =
            Modifier.size(48.dp).semantics {
                contentDescription = "Context window"
                stateDescription = "$label used on last request, $accuracy"
            },
    ) {
        CircularProgressIndicator(
            progress = { budget.inputTokens.toFloat() / budget.usableTokens },
            modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            strokeWidth = 2.5.dp,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
        )
    }
    when (view) {
        ContextView.CLOSED -> Unit
        ContextView.USAGE ->
            AlertDialog(
                onDismissRequest = { view = ContextView.CLOSED },
                title = { Text("Context window") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ContextDetails(budget)
                    }
                },
                confirmButton = { TextButton({ view = ContextView.CLOSED }) { Text("Close") } },
                dismissButton = { TextButton({ view = ContextView.RUN }) { Text("Inspect run") } },
            )
        ContextView.RUN ->
            RunInspector(run, turn.model, turn.reasoningEffort) { view = ContextView.CLOSED }
    }
}

@Composable
internal fun ContextDetails(context: RunContext) {
    val percent = context.percent ?: return
    val accuracy = if (context.accuracy == "estimated") "estimated" else "measured"
    val percentage = context.displayPercent(percent).removePrefix("≈")
    val count = remember { NumberFormat.getIntegerInstance() }
    val stamp = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Last request · $percentage $accuracy", style = MaterialTheme.typography.titleSmall)
        LinearProgressIndicator(
            progress = { context.inputTokens.toFloat() / context.usableTokens },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
        )
        val used = count.format(context.inputTokens)
        val usable = count.format(context.usableTokens)
        Text("$used of $usable usable input tokens", style = MaterialTheme.typography.bodyMedium)
        val window = count.format(context.windowTokens)
        val reserve = count.format(context.reservedOutputTokens)
        Caption("$window context window · $reserve reserved for output")
        if (context.accuracy == "estimated") {
            Caption("Estimated usage. The provider’s count can differ.")
        }
        Caption(dateTime(context.at, stamp))
    }
}
