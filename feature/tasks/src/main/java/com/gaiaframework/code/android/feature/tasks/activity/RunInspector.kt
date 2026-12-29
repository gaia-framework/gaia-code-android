package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.RunActivity
import com.gaiaframework.code.RunContext
import com.gaiaframework.code.android.feature.tasks.composer.ContextDetails
import com.gaiaframework.code.android.feature.tasks.composer.effortName
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

internal val RunContext.percent: Int?
    get() {
        if (accuracy !in setOf("measured", "estimated") || inputTokens < 0 || usableTokens <= 0 || reservedOutputTokens < 0) return null
        if (windowTokens <= 0 || usableTokens != windowTokens - reservedOutputTokens || inputTokens > usableTokens) return null
        return (100.0 * inputTokens / usableTokens).roundToInt()
    }

internal fun RunContext.displayPercent(value: Int): String {
    val label =
        when {
            inputTokens > 0 && value == 0 -> "<1%"
            inputTokens < usableTokens && value == 100 -> ">99%"
            else -> "$value%"
        }
    return if (accuracy == "estimated") "≈$label" else label
}

private fun instant(raw: String?) = raw?.let { runCatching { Instant.parse(it) }.getOrNull() }

/** A replayed compaction can invalidate a previously valid request count. Never show a stale percentage. */
internal val RunActivity.currentContext: RunContext?
    get() {
        val snapshot = context ?: return null
        val measuredAt = instant(snapshot.at) ?: return null
        if (entries.any { it.kind == "compaction" && instant(it.at)?.isAfter(measuredAt) != false }) return null
        return snapshot.takeIf { it.percent != null }
    }

internal fun dateTime(
    raw: String,
    format: DateTimeFormatter,
) = instant(raw)?.let { format.withZone(ZoneId.systemDefault()).format(it) } ?: raw

internal fun shortTime(raw: String) = dateTime(raw, DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

internal fun elapsed(
    start: Instant?,
    end: Instant?,
): String? {
    if (start == null || end == null || end.isBefore(start)) return null
    val seconds = Duration.between(start, end).seconds
    return when {
        seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m"
        seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}

@Composable internal fun elapsedLabel(
    run: RunActivity,
    active: Boolean,
): String {
    val start = remember(run.startedAt) { instant(run.startedAt) }
    val finish = remember(run.finishedAt) { instant(run.finishedAt) }
    val end =
        if (active && start != null) {
            val now by produceState(Instant.now(), run.id) {
                while (true) {
                    delay(1000)
                    // Composition may outlive the Activity's visible lifecycle.
                    withFrameMillis { value = Instant.now() }
                }
            }
            now
        } else {
            finish
        }
    val interval = elapsed(start, end)
    return when {
        interval == null -> if (active) "Working" else "Run details"
        active -> "Working for $interval"
        else -> "Worked for $interval"
    }
}

@Composable internal fun RunInspector(
    run: RunActivity,
    model: String?,
    effort: String?,
    close: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Run details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val context = remember(run) { run.currentContext }
                if (context != null) {
                    ContextDetails(context)
                    HorizontalDivider()
                    Text("Entire run", style = MaterialTheme.typography.titleSmall)
                }
                RunFields(run, model, effort)
                val summaries = remember(run.entries) { run.entries.filter { it.kind == "reasoning" && it.text.isNotBlank() } }
                var expanded by rememberSaveable(run.id) { mutableStateOf(false) }
                val collapsed = rememberCollapsedSummaries(run.id)
                ReasoningDisclosure(summaries.size, expanded) { expanded = !expanded }
                if (expanded) {
                    ActivityItems(summaries, { index, entry -> entry.id ?: "summary-$index" }) { index, entry ->
                        ReasoningSummary(entry, index + 1, summaries.size, collapsed)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close") } },
    )
}

@Composable private fun RunFields(
    run: RunActivity,
    model: String?,
    effort: String?,
) {
    val stamp = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
    val count = NumberFormat.getIntegerInstance()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Reserve room for the longer labels before deciding to stack the values.
        val stacked = maxWidth < 240.dp * LocalDensity.current.fontScale
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RunField("Status", run.status.replaceFirstChar { it.uppercase() }, stacked)
            RunField("Run ID", run.id, stacked)
            model?.takeIf { it.isNotBlank() }?.let { RunField("Model", it, stacked) }
            effort?.takeIf { it.isNotBlank() }?.let { RunField("Reasoning effort", effortName(it), stacked) }
            RunField("Started", dateTime(run.startedAt, stamp), stacked)
            run.finishedAt?.let { RunField("Finished", dateTime(it, stamp), stacked) }
            elapsed(instant(run.startedAt), instant(run.finishedAt))?.let { RunField("Duration", it, stacked) }
            run.inputTokens?.takeIf { it >= 0 }?.let { RunField("Input tokens", count.format(it), stacked) }
            run.outputTokens?.takeIf { it >= 0 }?.let { RunField("Output tokens", count.format(it), stacked) }
            if (run.omitted > 0) RunField("Omitted updates", count.format(run.omitted), stacked)
        }
    }
}

@Composable private fun RunField(
    label: String,
    value: String,
    stacked: Boolean,
) {
    val field = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (stacked) {
        Column(field) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
        return
    }
    Row(field, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            label,
            Modifier.weight(0.4f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.titleSmall)
    }
}
