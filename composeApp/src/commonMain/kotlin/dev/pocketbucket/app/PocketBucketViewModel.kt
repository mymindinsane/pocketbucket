package dev.pocketbucket.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketbucket.auth.*
import dev.pocketbucket.data.ApiFailure
import dev.pocketbucket.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface Route {
    data object Connection : Route
    data object Projects : Route
    data class Repositories(val project: Project) : Route
    data class PullRequests(val repository: Repository) : Route
    data class Details(val repository: Repository, val id: Long) : Route
    data class Diff(val repository: Repository, val id: Long, val fromCommit: String, val toCommit: String) : Route
    data class Source(
        val repository: Repository,
        val path: String = "",
        val at: String? = null,
        val branchName: String? = null,
    ) : Route
    data class Branches(val source: Source) : Route {
        val repository get() = source.repository
    }
}
enum class Notice(val message: String) {
    Approved("Pull request approved."),
    ChangesRequested("Changes requested."),
    Cleared("Review status cleared."),
    Merged("Pull request merged."),
}

data class AppState(
    val route: Route = Route.Connection,
    val loading: Boolean = false,
    val restoring: Boolean = true,
    val error: String? = null,
    val projects: List<Project> = emptyList(),
    val repositories: List<Repository> = emptyList(),
    val pullRequests: List<PullRequest> = emptyList(),
    val detail: PullRequest? = null,
    val nextStart: Int? = null,
    val diff: PullRequestDiff? = null,
    val source: SourcePage? = null,
    val branches: List<RepositoryRef> = emptyList(),
    val actionBusy: Boolean = false,
    val mutationUncertain: Boolean = false,
    val mergeCheck: MergeCheck? = null,
    val notice: Notice? = null,
)
class Session(val repository: BitbucketRepository, val close: () -> Unit)

class PocketBucketViewModel(
    private val store: CredentialStore,
    private val sessionFactory: (Connection) -> Session,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = mutableState.asStateFlow()
    private var session: Session? = null
    private var request: Job? = null

    init {
        request = viewModelScope.launch {
            try {
                val saved = store.load()
                mutableState.update { it.copy(restoring = false) }
                if (saved != null) establish(saved, persist = false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                mutableState.update { it.copy(restoring = false, loading = false,
                    error = "Could not restore the secure session. Reconnect, or remove the saved connection.") }
            }
        }
    }

    fun connect(server: String, username: String, secret: String, token: Boolean) {
        if (state.value.loading || state.value.restoring) return
        val connection = try {
            Connection(ServerUrl.parse(server), if (token) Credentials.Token(secret) else Credentials.Basic(username, secret))
        } catch (e: IllegalArgumentException) {
            mutableState.update { it.copy(error = e.message) }
            return
        }
        request?.cancel()
        request = viewModelScope.launch { establish(connection, persist = true) }
    }
    private suspend fun establish(connection: Connection, persist: Boolean) {
        mutableState.update { it.copy(loading = true, error = null) }
        var candidate: Session? = null
        try {
            candidate = sessionFactory(connection)
            candidate.repository.validateConnection()
            if (persist) store.save(connection)
            session?.close?.invoke()
            session = candidate
            candidate = null
            mutableState.value = AppState(route = Route.Projects, restoring = false, loading = true)
            load(0, append = false)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            mutableState.update { it.copy(loading = false, error = message(e)) }
        } finally { candidate?.close?.invoke() }
    }

    fun open(route: Route) {
        if (state.value.actionBusy || session == null) return
        request?.cancel()
        mutableState.value = AppState(route = route, restoring = false, loading = true)
        request = viewModelScope.launch { load(0, append = false) }
    }
    fun back() {
        if (state.value.actionBusy) return
        val parent = when (val route = state.value.route) {
            is Route.Repositories -> Route.Projects
            is Route.PullRequests -> Route.Repositories(route.repository.project)
            is Route.Details -> Route.PullRequests(route.repository)
            is Route.Diff -> Route.Details(route.repository, route.id)
            is Route.Source -> if (route.path.isEmpty()) Route.PullRequests(route.repository)
                else route.copy(path = route.path.substringBeforeLast('/', ""))
            is Route.Branches -> route.source
            else -> return
        }
        open(parent)
    }
    fun refresh() {
        if (state.value.loading || state.value.actionBusy) return
        mutableState.update { it.copy(loading = true, mergeCheck = null, notice = null) }
        request = viewModelScope.launch { load(0, append = false) }
    }
    fun loadMore() {
        if (state.value.loading || state.value.actionBusy) return
        val next = state.value.nextStart ?: return
        mutableState.update { it.copy(loading = true) }
        request = viewModelScope.launch { load(next, append = true) }
    }
    private suspend fun load(start: Int, append: Boolean) {
        val repository = session?.repository ?: return
        mutableState.update { it.copy(loading = true, error = null) }
        try {
            when (val route = state.value.route) {
                Route.Projects -> {
                    val page = repository.projects(start)
                    mutableState.update {
                        it.copy(
                            projects = ((if (append) it.projects else emptyList()) + page.values)
                                .distinctBy { project -> project.key },
                            nextStart = page.nextStart, loading = false,
                        )
                    }
                }
                is Route.Repositories -> {
                    val page = repository.repositories(route.project.key, start)
                    mutableState.update {
                        it.copy(
                            repositories = ((if (append) it.repositories else emptyList()) + page.values)
                                .distinctBy { item -> item.id },
                            nextStart = page.nextStart, loading = false,
                        )
                    }
                }
                is Route.PullRequests -> {
                    val repo = route.repository
                    val page = repository.pullRequests(repo.project.key, repo.slug, start)
                    mutableState.update {
                        it.copy(
                            pullRequests = ((if (append) it.pullRequests else emptyList()) + page.values)
                                .distinctBy { pr -> pr.id },
                            nextStart = page.nextStart, loading = false,
                        )
                    }
                }
                is Route.Details -> {
                    val pr = repository.pullRequest(route.repository.project.key, route.repository.slug, route.id)
                    currentCoroutineContext().ensureActive()
                    mutableState.update { it.copy(detail = pr, loading = false, mutationUncertain = false) }
                }
                is Route.Diff -> {
                    val diff = repository.diff(route.repository.project.key, route.repository.slug, route.id,
                        route.fromCommit, route.toCommit)
                    currentCoroutineContext().ensureActive()
                    mutableState.update { it.copy(diff = diff, loading = false) }
                }
                is Route.Branches -> {
                    val page = repository.branches(route.repository.project.key, route.repository.slug, start)
                    currentCoroutineContext().ensureActive()
                    mutableState.update { it.copy(branches = ((if (append) it.branches else emptyList()) + page.values)
                        .distinctBy { branch -> branch.id }, nextStart = page.nextStart, loading = false) }
                }
                is Route.Source -> {
                    val previous = state.value.source
                    val at = route.at ?: if (append) previous?.revision else null
                    val page = repository.source(route.repository.project.key, route.repository.slug, route.path, at, start)
                    currentCoroutineContext().ensureActive()
                    if (append && previous?.revision != page.revision) throw ApiFailure.Conflict()
                    val combined = when {
                        append && page is SourcePage.Directory && previous is SourcePage.Directory ->
                            page.copy(entries = (previous.entries + page.entries).distinctBy { it.path })
                        append && page is SourcePage.File && previous is SourcePage.File ->
                            page.copy(lines = (previous.lines + page.lines).distinctBy { it.number })
                        else -> page
                    }
                    mutableState.update { it.copy(source = combined, nextStart = page.nextStart, loading = false) }
                }
                Route.Connection -> mutableState.update { it.copy(loading = false) }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { mutableState.update { it.copy(loading = false, error = message(e)) } }
    }
    fun disconnect() {
        if (state.value.actionBusy) return
        request?.cancel()
        session?.close?.invoke()
        session = null
        mutableState.value = AppState(restoring = false, loading = true)
        request = viewModelScope.launch {
            try {
                store.clear()
                mutableState.update { it.copy(loading = false) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                mutableState.update { it.copy(loading = false, error = "Could not remove saved credentials. Retry removing the saved connection.") }
            }
        }
    }

    fun openDiff() {
        val route = state.value.route as? Route.Details ?: return
        val pr = state.value.detail ?: return
        val from = pr.from.latestCommit ?: return
        val to = pr.to.latestCommit ?: return
        open(Route.Diff(route.repository, route.id, from, to))
    }

    fun openSource(entry: SourceEntry) {
        val route = state.value.route as? Route.Source ?: return
        if (entry.type != "DIRECTORY" && entry.type != "FILE") return
        open(route.copy(path = entry.path, at = state.value.source?.revision ?: route.at))
    }

    fun openBranches() {
        val source = state.value.route as? Route.Source ?: return
        open(Route.Branches(source))
    }

    fun selectBranch(branch: RepositoryRef) {
        val picker = state.value.route as? Route.Branches ?: return
        open(picker.source.copy(at = branch.latestCommit, branchName = branch.displayName))
    }

    fun dismissMerge() { if (!state.value.actionBusy) mutableState.update { it.copy(mergeCheck = null) } }

    fun prepareMerge() {
        val route = state.value.route as? Route.Details ?: return
        val shown = state.value.detail ?: return
        if (!canAct(shown)) return
        val repository = session?.repository ?: return
        mutableState.update { it.copy(actionBusy = true, error = null, notice = null, mergeCheck = null) }
        request = viewModelScope.launch {
            try {
                val latest = repository.pullRequest(route.repository.project.key, route.repository.slug, route.id)
                if (!sameRevision(shown, latest)) {
                    mutableState.update { it.copy(detail = latest) }
                    throw ApiFailure.Conflict()
                }
                val check = repository.mergeCheck(route.repository.project.key, route.repository.slug, route.id)
                mutableState.update { it.copy(mergeCheck = check) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutableState.update { it.copy(error = message(e)) } }
            finally { mutableState.update { it.copy(actionBusy = false) } }
        }
    }

    fun review(status: ReviewStatus) = performAction(status)
    fun merge() {
        if (state.value.mergeCheck?.canMerge != true) return
        performAction(null)
    }

    private fun canAct(pr: PullRequest) = pr.state == "OPEN" && !state.value.loading &&
        !state.value.actionBusy && !state.value.mutationUncertain
    private fun sameRevision(a: PullRequest, b: PullRequest) = a.state == b.state && a.version == b.version &&
        a.from.latestCommit == b.from.latestCommit && a.to.latestCommit == b.to.latestCommit

    private fun performAction(status: ReviewStatus?) {
        val route = state.value.route as? Route.Details ?: return
        val shown = state.value.detail ?: return
        if (!canAct(shown) || shown.from.latestCommit.isNullOrBlank()) return
        val repository = session?.repository ?: return
        mutableState.update { it.copy(actionBusy = true, error = null, notice = null, mergeCheck = null) }
        request = viewModelScope.launch {
            var submitted = false
            try {
                val project = route.repository.project.key
                val slug = route.repository.slug
                if (status != null) {
                    val user = repository.currentUser()
                    if (user.name == shown.author.name) {
                        mutableState.update { it.copy(error = "Authors cannot review their own pull request.") }
                        return@launch
                    }
                    submitted = true
                    val reviewer = repository.review(project, slug, route.id, user.slug, status, shown.from.latestCommit!!)
                    mutableState.update { it.copy(detail = shown.copy(
                        reviewers = shown.reviewers.map { old -> if (old.user.name == user.name) reviewer else old },
                        participants = shown.participants.filterNot { old -> old.user.name == user.name } + reviewer,
                    ), notice = when (status) {
                        ReviewStatus.APPROVED -> Notice.Approved
                        ReviewStatus.NEEDS_WORK -> Notice.ChangesRequested
                        ReviewStatus.UNAPPROVED -> Notice.Cleared
                    }) }
                    // A read failure after a successful write must never replay the write.
                    val refreshed = repository.pullRequest(project, slug, route.id)
                    mutableState.update { it.copy(detail = refreshed) }
                } else {
                    val latest = repository.pullRequest(project, slug, route.id)
                    if (!sameRevision(shown, latest)) {
                        mutableState.update { it.copy(detail = latest) }
                        throw ApiFailure.Conflict()
                    }
                    submitted = true
                    val merged = repository.merge(project, slug, route.id, shown.version)
                    if (merged.state != "MERGED") throw ApiFailure.InvalidResponse()
                    mutableState.update { it.copy(detail = merged, notice = Notice.Merged) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val uncertain = submitted && state.value.notice == null &&
                    e !is ApiFailure.Unauthorized && e !is ApiFailure.Forbidden && e !is ApiFailure.NotFound &&
                    e !is ApiFailure.Conflict && e !is ApiFailure.Rejected
                mutableState.update { it.copy(mutationUncertain = uncertain, error = if (uncertain)
                    "The result could not be confirmed. The operation may have completed. Refresh the pull request before another action."
                    else message(e)) }
            } finally { mutableState.update { it.copy(actionBusy = false) } }
        }
    }
    private fun message(error: Exception): String = when (error) {
        is ApiFailure -> error.userMessage
        else -> "The operation failed. Secure storage may be unavailable; unlock the device and retry."
    }
    override fun onCleared() { session?.close?.invoke() }
}
