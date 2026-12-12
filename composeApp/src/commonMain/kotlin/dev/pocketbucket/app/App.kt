package dev.pocketbucket.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketbucket.domain.*

@Composable
fun App(viewModel: PocketBucketViewModel, darkTheme: Boolean = isSystemInDarkTheme()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors) {
        val route = state.route
        var wrap by remember { mutableStateOf(true) }
        Scaffold(topBar = {
            if (route != Route.Connection) Toolbar(state, viewModel, wrap) { wrap = !wrap }
        }, bottomBar = {
            if (route is Route.Details && state.detail?.state == "OPEN") ReviewBar(state, viewModel)
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                    state.error?.let { message ->
                        Message(message) {
                            if (route != Route.Connection) {
                                TextButton(onClick = viewModel::refresh, enabled = !state.loading && !state.actionBusy) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                    state.notice?.let { notice -> Message(notice.message, notice = notice) }
                    if (state.actionBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    when {
                        state.restoring -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        route == Route.Connection -> ConnectionScreen(state.loading, viewModel::connect, viewModel::disconnect)
                        else -> key(route) { Destination(state, viewModel, wrap) }
                    }
                }
            }
        }
        state.mergeCheck?.let { check -> state.detail?.let { pr -> MergeDialog(pr, check, viewModel) } }
    }
}

@Composable
private fun Toolbar(state: AppState, model: PocketBucketViewModel, wrap: Boolean, toggleWrap: () -> Unit) {
    val route = state.route
    val (title, subtitle) = when (route) {
        Route.Connection -> return
        Route.Projects -> "Projects" to null
        is Route.Repositories -> route.project.name to "Repositories"
        is Route.PullRequests -> route.repository.name to route.repository.project.name
        is Route.Details -> "Pull request #${route.id}" to route.repository.name
        is Route.Diff -> "Files changed" to "${route.repository.name}  #${route.id}"
        is Route.Source -> if (route.path.isEmpty()) route.repository.name to route.repository.project.name
            else route.path.substringAfterLast('/') to route.repository.name
        is Route.Branches -> "Branches" to route.repository.name
    }
    var menu by remember(route) { mutableStateOf(false) }
    Column(Modifier.background(colors.surface)) {
        Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (route != Route.Projects) {
                IconButton(onClick = model::back, enabled = !state.actionBusy) { Icon(Glyph.Back, "Back") }
            } else Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 6.dp).semantics { heading() }) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = type.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (route is Route.Diff || state.source is SourcePage.File) {
                IconToggleButton(checked = wrap, onCheckedChange = { toggleWrap() }) {
                    Icon(Glyph.Wrap, "Wrap lines", tint = if (wrap) colors.primary else colors.onSurfaceVariant)
                }
            } else {
                IconButton(onClick = model::refresh, enabled = !state.loading && !state.actionBusy) {
                    Icon(Glyph.Refresh, "Refresh", Modifier.size(21.dp))
                }
            }
            Box {
                IconButton(onClick = { menu = true }, enabled = !state.actionBusy) { Icon(Glyph.More, "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.surface) {
                    if (route is Route.Diff || state.source is SourcePage.File) {
                        DropdownMenuItem(text = { Text("Refresh") }, enabled = !state.loading,
                            onClick = { menu = false; model.refresh() })
                    }
                    DropdownMenuItem(text = { Text("Disconnect", color = colors.error) },
                        onClick = { menu = false; model.disconnect() })
                }
            }
        }
        DividerLine()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Destination(state: AppState, model: PocketBucketViewModel, wrap: Boolean) {
    val route = state.route
    val code = rememberCodeViewport(wrap)
    if (route is Route.PullRequests || (route is Route.Source && route.path.isEmpty())) {
        RepoTabs(source = route is Route.Source) {
            when (route) {
                is Route.PullRequests -> model.open(Route.Source(route.repository))
                is Route.Source -> model.open(Route.PullRequests(route.repository))
                else -> Unit
            }
        }
    }
    val showEmpty = !state.loading && state.error == null
    PullToRefreshBox(isRefreshing = state.loading, onRefresh = model::refresh) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            when (route) {
                Route.Projects -> {
                    if (state.projects.isEmpty() && showEmpty) item { Empty("No accessible projects.") }
                    items(state.projects, key = { it.key }) { project ->
                        Entry(Glyph.Folder, project.name, project.key) { model.open(Route.Repositories(project)) }
                    }
                }
                is Route.Repositories -> {
                    if (state.repositories.isEmpty() && showEmpty) item { Empty("No repositories in this project.") }
                    items(state.repositories, key = { it.id }) { repo ->
                        Entry(Glyph.Repo, repo.name, repo.slug) { model.open(Route.PullRequests(repo)) }
                    }
                }
                is Route.PullRequests -> {
                    if (state.pullRequests.isEmpty() && showEmpty) item { Empty("No open pull requests.") }
                    items(state.pullRequests, key = { it.id }) { pr ->
                        PullRequestRow(pr) { model.open(Route.Details(route.repository, pr.id)) }
                    }
                }
                is Route.Details -> pullRequestDetails(state, model)
                is Route.Diff -> diffContent(state, code)
                is Route.Source -> sourceContent(route, state, model, code)
                is Route.Branches -> {
                    if (state.branches.isEmpty() && showEmpty) item { Empty("No branches. This repository may be empty.") }
                    items(state.branches, key = { it.id }) { branch ->
                        Entry(Glyph.Branch, branch.displayName, branch.latestCommit.take(10),
                            selected = route.source.branchName == branch.displayName) { model.selectBranch(branch) }
                    }
                }
                Route.Connection -> Unit
            }
            if (state.nextStart != null) item {
                TextButton(onClick = model::loadMore, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Load more")
                }
            }
        }
    }
}

@Composable
private fun RepoTabs(source: Boolean, switch: () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        listOf("Pull requests" to Glyph.Pull, "Source" to Glyph.Code).forEachIndexed { index, (title, icon) ->
            val active = source == (index == 1)
            val tint = if (active) colors.primary else colors.onSurfaceVariant
            Column(Modifier.weight(1f).semantics { selected = active }.clickable(role = Role.Tab) { if (!active) switch() }) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(18.dp), tint = tint)
                    Text(title, Modifier.padding(start = 8.dp), style = type.labelLarge, color = tint)
                }
                HorizontalDivider(thickness = if (active) 2.dp else Hairline,
                    color = if (active) tint else colors.outlineVariant)
            }
        }
    }
}

@Composable
internal fun Entry(icon: ImageVector, title: String, subtitle: String? = null,
    selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(21.dp), tint = if (icon == Glyph.Folder) colors.primary else colors.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = if (subtitle == null) FontWeight.Normal else FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
        if (selected) Icon(Glyph.Tick, "Selected", Modifier.size(18.dp), tint = colors.primary)
        else Icon(Glyph.Next, null, Modifier.size(16.dp), tint = colors.outline)
    }
    DividerLine(51)
}

@Composable
internal fun Empty(message: String) {
    Text(message, Modifier.padding(20.dp), color = colors.onSurfaceVariant, style = type.bodyMedium)
}

@Composable
internal fun Message(message: String, notice: Notice? = null, action: @Composable () -> Unit = {}) {
    val (icon, tint) = when (notice) {
        Notice.Approved -> Glyph.Tick to colors.green
        Notice.ChangesRequested -> Glyph.Change to colors.orange
        Notice.Cleared -> Glyph.Pending to colors.onSurfaceVariant
        Notice.Merged -> Glyph.Merge to colors.purple
        null -> Glyph.Alert to colors.onErrorContainer
    }
    Row(Modifier.fillMaxWidth().background(if (notice == null) colors.errorContainer else tint.copy(alpha = .09f))
        .heightIn(min = 44.dp).padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint)
        Text(message, Modifier.weight(1f).padding(8.dp), style = type.bodyMedium, color = tint)
        action()
    }
}
