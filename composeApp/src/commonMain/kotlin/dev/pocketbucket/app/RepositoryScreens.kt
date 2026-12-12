package dev.pocketbucket.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.pocketbucket.domain.*

internal fun LazyListScope.pullRequestDetails(state: AppState, model: PocketBucketViewModel) {
    val pr = state.detail ?: return
    item { Text(pr.title, style = MaterialTheme.typography.headlineSmall) }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SuggestionChip(onClick = {}, label = { Text(pr.state) })
            Text(pr.author.displayName, Modifier.padding(vertical = 12.dp))
        }
    }
    item {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${pr.from.repository.project.key}/${pr.from.repository.slug}", style = MaterialTheme.typography.labelMedium)
                Text("${pr.from.displayName} → ${pr.to.displayName}", style = MaterialTheme.typography.titleMedium)
                pr.from.latestCommit?.let { Text("Source ${it.take(12)}", fontFamily = FontFamily.Monospace) }
                if (pr.from.repository.id != pr.to.repository.id)
                    Text("Target: ${pr.to.repository.project.key}/${pr.to.repository.slug}")
            }
        }
    }
    item {
        Button(onClick = model::openDiff, enabled = !state.loading && !state.actionBusy &&
            pr.from.latestCommit != null && pr.to.latestCommit != null) { Text("View diff") }
    }
    item { SelectionContainer { Text(pr.description?.takeIf { it.isNotBlank() } ?: "No description.") } }
    item { Text("Review", style = MaterialTheme.typography.titleMedium) }
    item { ReviewActions(pr, state, model) }
    item { Text("Reviewers & participants", style = MaterialTheme.typography.titleMedium) }
    val participants = (pr.reviewers + pr.participants).distinctBy { it.user.name }
    if (participants.isEmpty()) item { Text("No reviewers assigned.") }
    items(participants, key = { it.user.name }) { reviewer ->
        ListItem(headlineContent = { Text(reviewer.user.displayName) }, supportingContent = {
            Text(when (reviewer.status) {
                "APPROVED" -> "Approved"
                "NEEDS_WORK" -> "Changes requested"
                "UNAPPROVED" -> "Not yet approved"
                else -> reviewer.status
            })
        })
    }
}

@Composable private fun ReviewActions(pr: PullRequest, state: AppState, model: PocketBucketViewModel) {
    val enabled = pr.state == "OPEN" && !state.loading && !state.actionBusy && !state.mutationUncertain &&
        !pr.from.latestCommit.isNullOrBlank()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.review(ReviewStatus.APPROVED) }, enabled = enabled) { Text("Approve") }
            OutlinedButton(onClick = { model.review(ReviewStatus.NEEDS_WORK) }, enabled = enabled) { Text("Request changes") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { model.review(ReviewStatus.UNAPPROVED) }, enabled = enabled) { Text("Clear review") }
            OutlinedButton(onClick = model::prepareMerge, enabled = enabled) { Text("Merge…") }
        }
    }
}

internal fun LazyListScope.diffContent(state: AppState) {
    val diff = state.diff ?: return
    if (diff.truncated) item {
        Text("Incomplete diff: Bitbucket truncated this response. Open Bitbucket to inspect the remaining changes.",
            color = MaterialTheme.colorScheme.error)
    }
    if (diff.files.isEmpty()) item { Text("No file changes.") }
    diff.files.forEach { file ->
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(file.destination ?: file.source.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    when {
                        file.source == null -> Text("Added file")
                        file.destination == null -> Text("Deleted file")
                        file.source != file.destination -> Text("Renamed from ${file.source}")
                    }
                }
            }
        }
        if (file.binary) item { Text("Binary file — no text diff.") }
        else if (file.hunks.isEmpty()) item { Text("No textual changes (rename, mode change, or empty file).") }
        file.hunks.forEach { hunk ->
            item { Text("@@ -${hunk.sourceLine},${hunk.sourceSpan} +${hunk.destinationLine},${hunk.destinationSpan} @@",
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            items(hunk.lines) { line ->
                val prefix = when (line.type) { "ADDED" -> "+"; "REMOVED" -> "−"; else -> " " }
                CodeLine("${line.source?.takeIf { it > 0 } ?: ""}  ${line.destination?.takeIf { it > 0 } ?: ""} $prefix ",
                    line.text, line.type)
            }
        }
    }
}

internal fun LazyListScope.sourceContent(route: Route.Source, state: AppState, model: PocketBucketViewModel) {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = true, onClick = {}, label = { Text("Source") })
            OutlinedButton(onClick = { model.open(Route.Branches(route.repository)) }) { Text("Branches") }
            TextButton(onClick = { model.open(Route.PullRequests(route.repository)) }) { Text("Pull requests") }
        }
    }
    item {
        Column {
            Text(route.path.ifEmpty { "/" }, style = MaterialTheme.typography.titleMedium)
            state.source?.let { Text("Revision ${it.revision.take(12)}", fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall) }
        }
    }
    when (val page = state.source) {
        is SourcePage.Directory -> {
            if (page.entries.isEmpty() && !state.loading) item { Text("Empty directory.") }
            items(page.entries, key = { it.path }) { entry ->
                if (entry.type == "FILE" || entry.type == "DIRECTORY")
                    Entry(if (entry.type == "DIRECTORY") "${entry.name}/" else entry.name, entry.type.lowercase()) {
                        model.openSource(entry)
                    }
                else ListItem(headlineContent = { Text(entry.name) }, supportingContent = { Text("${entry.type} · text preview unavailable") })
            }
        }
        is SourcePage.File -> {
            if (page.binary) item { Text("Binary file — text preview unavailable.") }
            else if (page.lines.isEmpty() && !state.loading) item { Text("Empty file.") }
            items(page.lines, key = { it.number }) { line -> CodeLine("${line.number}  ", line.text) }
        }
        null -> Unit
    }
}

@Composable private fun CodeLine(prefix: String, text: String, type: String = "CONTEXT") {
    val colors = MaterialTheme.colorScheme
    val background = when (type) {
        "ADDED" -> colors.primaryContainer
        "REMOVED" -> colors.errorContainer
        else -> colors.surface
    }
    Surface(color = background, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Text(prefix + text, Modifier.horizontalScroll(rememberScrollState()).padding(6.dp),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false)
        }
    }
}
