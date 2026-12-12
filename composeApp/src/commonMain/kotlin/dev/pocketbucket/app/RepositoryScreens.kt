package dev.pocketbucket.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pocketbucket.domain.*

@Composable
internal fun PullRequestRow(pr: PullRequest, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp)) {
        Icon(Glyph.Pull, "Open", Modifier.size(20.dp), colors.green)
        Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(pr.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("#${pr.id}  ·  ${pr.author.displayName}", style = type.bodyMedium, color = colors.onSurfaceVariant)
            Text("${pr.from.displayName} → ${pr.to.displayName}", style = type.bodySmall, fontFamily = FontFamily.Monospace,
                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Glyph.Next, null, Modifier.size(16.dp).align(Alignment.CenterVertically), colors.outline)
    }
    DividerLine(48)
}

internal fun LazyListScope.pullRequestDetails(state: AppState, model: PocketBucketViewModel) {
    val pr = state.detail ?: return
    item {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp)) {
            SelectionContainer {
                Text(pr.title, Modifier.semantics { heading() }, fontWeight = FontWeight.Bold,
                    fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.35).sp)
            }
            Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(pr.state)
                Spacer(Modifier.width(12.dp))
                Avatar(pr.author.displayName, author = true)
                Text(pr.author.displayName, Modifier.padding(start = 8.dp), style = type.titleSmall)
            }
            if (pr.from.repository.id != pr.to.repository.id) {
                Text("${pr.from.repository.project.key}/${pr.from.repository.slug} → " +
                    "${pr.to.repository.project.key}/${pr.to.repository.slug}",
                    Modifier.padding(bottom = 6.dp), style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            BranchPair(pr)
        }
        DividerLine()
        val available = !state.loading && !state.actionBusy &&
            !pr.from.latestCommit.isNullOrBlank() && !pr.to.latestCommit.isNullOrBlank()
        Row(Modifier.fillMaxWidth().clickable(enabled = available, onClick = model::openDiff)
            .heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (available) colors.primary else colors.onSurfaceVariant
            Icon(Glyph.Diff, null, Modifier.size(20.dp), tint)
            Text("View diff", Modifier.padding(horizontal = 10.dp).weight(1f),
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tint)
            pr.from.latestCommit?.let {
                Icon(Glyph.Commit, "Source commit", Modifier.size(16.dp), colors.onSurfaceVariant)
                Text(it.take(8), Modifier.padding(horizontal = 6.dp), style = type.bodySmall,
                    fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
            }
            Icon(Glyph.Next, null, Modifier.size(16.dp), colors.outline)
        }
        Section("Description")
    }
    item {
        val description = pr.description?.takeIf { it.isNotBlank() }
        SelectionContainer {
            Text(description ?: "No description.", Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                fontSize = 15.sp, lineHeight = 22.sp, color = if (description == null) colors.onSurfaceVariant else colors.onSurface)
        }
    }
    val reviewers = pr.reviewers.distinctBy { it.user.name }
    val assigned = reviewers.mapTo(mutableSetOf()) { it.user.name }
    val others = pr.participants.distinctBy { it.user.name }.filterNot { it.user.name in assigned }
    item { Section("Reviewers", reviewers.size) }
    if (reviewers.isEmpty()) item { Empty("No reviewers assigned.") }
    items(reviewers, key = { it.user.name }) { ReviewerLine(it) }
    if (others.isNotEmpty()) {
        item { Section("Other participants", others.size) }
        items(others, key = { it.user.name }) { ReviewerLine(it) }
    }
}

@Composable
private fun StatusBadge(state: String) {
    val background = when (state) {
        "OPEN" -> Color(0xFF198641)
        "MERGED" -> Color(0xFF7746B9)
        else -> Color(0xFF666F7A)
    }
    Row(Modifier.background(background, CircleShape).padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (state == "MERGED") Glyph.Merge else Glyph.Pull, null, Modifier.size(16.dp), Color.White)
        Text(state.lowercase().replaceFirstChar { it.uppercaseChar() }, Modifier.padding(start = 5.dp),
            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BranchPair(pr: PullRequest) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BranchLabel(pr.from.displayName)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Arrow, "into", Modifier.padding(end = 8.dp).size(17.dp), colors.onSurfaceVariant)
            BranchLabel(pr.to.displayName)
        }
    }
}

@Composable
private fun BranchLabel(name: String) {
    Row(Modifier.background(colors.primaryContainer, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyph.Branch, null, Modifier.size(14.dp), colors.onPrimaryContainer)
        Text(name, Modifier.padding(start = 5.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = colors.onPrimaryContainer)
    }
}

@Composable
private fun Section(title: String, count: Int? = null) {
    DividerLine()
    Spacer(Modifier.fillMaxWidth().height(8.dp).background(colors.surfaceContainer))
    DividerLine()
    Row(Modifier.padding(start = 18.dp, top = 16.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        if (count != null) Text(count.toString(), Modifier.padding(start = 8.dp)
            .background(colors.surfaceContainerHigh, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
            style = type.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ReviewerLine(reviewer: Reviewer) {
    val (label, icon, tint) = when (reviewer.status) {
        "APPROVED" -> Triple("Approved", Glyph.Tick, colors.green)
        "NEEDS_WORK" -> Triple("Changes requested", Glyph.Change, colors.orange)
        "UNAPPROVED" -> Triple("Pending", Glyph.Pending, colors.onSurfaceVariant)
        else -> Triple(reviewer.status, Glyph.Pending, colors.onSurfaceVariant)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(reviewer.user.displayName)
        Text(reviewer.user.displayName, Modifier.padding(horizontal = 10.dp).weight(1f), fontSize = 15.sp)
        Icon(icon, null, Modifier.size(16.dp), tint)
        Text(label, Modifier.padding(start = 5.dp).widthIn(max = 138.dp), style = type.bodySmall,
            fontWeight = FontWeight.Medium, color = tint)
    }
    DividerLine(60)
}

@Composable
internal fun ReviewBar(state: AppState, model: PocketBucketViewModel) {
    val pr = state.detail ?: return
    val enabled = !state.loading && !state.actionBusy && !state.mutationUncertain && !pr.from.latestCommit.isNullOrBlank()
    var review by remember(pr.id, pr.version) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        DividerLine()
        Row(Modifier.widthIn(max = 840.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = model::prepareMerge, enabled = enabled, shape = ButtonShape,
                border = BorderStroke(1.dp, colors.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                Icon(Glyph.Merge, null, Modifier.size(19.dp))
                Text("Merge", Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
            }
            Button(onClick = { review = true }, enabled = enabled, shape = ButtonShape,
                modifier = Modifier.weight(1.35f).heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                Icon(Glyph.Review, null, Modifier.size(19.dp))
                Text("Review", Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (review && enabled) ReviewSheet(pr, onDismiss = { review = false }) { status ->
        review = false
        model.review(status)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewSheet(pr: PullRequest, onDismiss: () -> Unit, submit: (ReviewStatus) -> Unit) {
    var selection by remember { mutableStateOf<ReviewStatus?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Review pull request", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("#${pr.id}  ·  ${pr.from.latestCommit?.take(8)}", Modifier.padding(top = 4.dp, bottom = 16.dp),
                style = type.bodyMedium, color = colors.onSurfaceVariant)
            Column(Modifier.selectableGroup()) {
                listOf(ReviewStatus.APPROVED to "Approve", ReviewStatus.NEEDS_WORK to "Request changes",
                    ReviewStatus.UNAPPROVED to "Clear review").forEach { (status, label) ->
                    DividerLine()
                    Row(Modifier.fillMaxWidth().selectable(selection == status, role = Role.RadioButton) { selection = status }
                        .heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        RadioButton(selected = selection == status, onClick = null)
                    }
                }
            }
            Button(onClick = { selection?.let(submit) }, enabled = selection != null, shape = ButtonShape,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).heightIn(min = 48.dp)) {
                Text("Submit review")
            }
        }
    }
}

@Composable
internal fun MergeDialog(pr: PullRequest, check: MergeCheck, model: PocketBucketViewModel) {
    AlertDialog(onDismissRequest = model::dismissMerge, containerColor = colors.surface, shape = RoundedCornerShape(18.dp),
        title = {
            Text(if (check.canMerge) "Merge #${pr.id}?" else "Merge blocked",
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${pr.to.repository.project.key}/${pr.to.repository.slug}", fontWeight = FontWeight.Medium)
                // Both names must be visible in full before a potentially irreversible action.
                Text("From ${pr.from.displayName}\nInto ${pr.to.displayName}", color = colors.onSurface)
                if (check.canMerge) Text("This merges the pull request immediately using the repository’s default strategy.")
                if (check.conflicted) Text("Resolve conflicts or pending merge checks first.", color = colors.error)
                check.vetoes.forEach { Text(it) }
            }
        },
        confirmButton = {
            if (check.canMerge) Button(onClick = model::merge, shape = ButtonShape) { Text("Confirm merge") }
            else TextButton(onClick = model::dismissMerge) { Text("Close") }
        },
        dismissButton = { if (check.canMerge) TextButton(onClick = model::dismissMerge) { Text("Cancel") } })
}
