@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package dev.pocketbucket.app

import dev.pocketbucket.auth.*
import dev.pocketbucket.data.ApiFailure
import dev.pocketbucket.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class ReviewSourceViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @BeforeTest fun before() { Dispatchers.setMain(dispatcher) }
    @AfterTest fun after() { Dispatchers.resetMain() }

    private class Workflow : BitbucketRepository by PocketBucketViewModelTest.FakeRepository() {
        var pr = fixture
        var user = Person("sam.demo", "Sam Demo", "sam-slug")
        var check = MergeCheck(false, emptyList())
        var writeError: ApiFailure? = null
        var readError: ApiFailure? = null
        var gate: CompletableDeferred<Unit>? = null
        var reviewCalls = 0
        var mergeCalls = 0
        var mergeVersion: Int? = null
        var reviewedSha: String? = null
        var reviewedUser: String? = null
        val sourceCalls = mutableListOf<Pair<String?, Int>>()
        override suspend fun pullRequest(projectKey: String, repositorySlug: String, id: Long): PullRequest {
            readError?.let { throw it }; return pr
        }
        override suspend fun currentUser() = user
        override suspend fun review(projectKey: String, repositorySlug: String, id: Long, userSlug: String,
            status: ReviewStatus, lastReviewedCommit: String): Reviewer {
            reviewCalls++; reviewedSha = lastReviewedCommit; reviewedUser = userSlug
            gate?.await(); writeError?.let { throw it }
            val reviewer = Reviewer(user, status.name)
            pr = pr.copy(version = pr.version + 1, participants = listOf(reviewer))
            return reviewer
        }
        override suspend fun mergeCheck(projectKey: String, repositorySlug: String, id: Long) = check
        override suspend fun merge(projectKey: String, repositorySlug: String, id: Long, version: Int): PullRequest {
            mergeCalls++; mergeVersion = version; writeError?.let { throw it }
            pr = pr.copy(version = version + 1, state = "MERGED"); return pr
        }
        override suspend fun diff(projectKey: String, repositorySlug: String, id: Long, fromCommit: String, toCommit: String): PullRequestDiff {
            assertEquals("source-sha", fromCommit); assertEquals("target-sha", toCommit)
            return PullRequestDiff(emptyList(), false)
        }
        override suspend fun branches(projectKey: String, repositorySlug: String, start: Int) =
            Page(listOf(RepositoryRef("refs/heads/feature/chart", "feature/chart", "chart-sha")), null)
        override suspend fun source(projectKey: String, repositorySlug: String, path: String, at: String?, start: Int): SourcePage {
            sourceCalls += at to start
            val revision = at ?: "snapshot-sha"
            return when (path) {
                "" -> SourcePage.Directory(revision, listOf(SourceEntry("src", "src", "DIRECTORY")), null)
                "src" -> SourcePage.Directory(revision, listOf(SourceEntry("src/app.kt", "app.kt", "FILE")), null)
                else -> SourcePage.File(revision, listOf(SourceLine(start + 1, "line $start")), false,
                    if (start == 0) 73 else null)
            }
        }
    }
    private fun TestScope.connected(repository: BitbucketRepository): PocketBucketViewModel {
        val store = object : CredentialStore {
            override suspend fun load(): Connection? = null
            override suspend fun save(connection: Connection) {}
            override suspend fun clear() {}
        }
        val model = PocketBucketViewModel(store) { Session(repository) {} }
        runCurrent(); model.connect("https://code.example.org", "", "fictional-token", true); advanceUntilIdle()
        model.open(Route.Details(repo, 12)); advanceUntilIdle()
        return model
    }

    @Test fun reviewUsesTheDisplayedShaAndSlugAndBlocksDoubleTapsAndNavigation() = runTest(dispatcher) {
        val workflow = Workflow().apply { gate = CompletableDeferred() }
        val model = connected(workflow)
        model.review(ReviewStatus.APPROVED); model.review(ReviewStatus.NEEDS_WORK)
        runCurrent()
        model.back(); model.open(Route.Projects); model.disconnect()
        assertEquals(Route.Details(repo, 12), model.state.value.route)
        assertTrue(model.state.value.actionBusy)
        workflow.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(1, workflow.reviewCalls)
        assertEquals("source-sha", workflow.reviewedSha)
        assertEquals("sam-slug", workflow.reviewedUser)
        assertEquals("APPROVED", model.state.value.detail!!.participants.single().status)
        assertEquals(Notice.Approved, model.state.value.notice)
        model.refresh(); advanceUntilIdle()
        assertNull(model.state.value.notice)
        assertEquals(1, workflow.reviewCalls)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun authorsAndClosedPullRequestsCannotSubmitReview() = runTest(dispatcher) {
        val workflow = Workflow().apply { user = fixture.author }
        val model = connected(workflow)
        model.review(ReviewStatus.APPROVED); advanceUntilIdle()
        assertEquals(0, workflow.reviewCalls)
        assertTrue(model.state.value.error!!.contains("Authors"))
        workflow.pr = fixture.copy(state = "MERGED")
        model.refresh(); advanceUntilIdle()
        model.review(ReviewStatus.APPROVED); model.prepareMerge(); advanceUntilIdle()
        assertEquals(0, workflow.reviewCalls)
        assertNull(model.state.value.mergeCheck)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun uncertainWriteRequiresReadbackBeforeAnyFurtherAction() = runTest(dispatcher) {
        val workflow = Workflow().apply { writeError = ApiFailure.Timeout() }
        val model = connected(workflow)
        model.review(ReviewStatus.NEEDS_WORK); advanceUntilIdle()
        assertTrue(model.state.value.mutationUncertain)
        model.review(ReviewStatus.NEEDS_WORK); model.prepareMerge(); advanceUntilIdle()
        assertEquals(1, workflow.reviewCalls)
        model.refresh(); advanceUntilIdle()
        assertFalse(model.state.value.mutationUncertain)
        workflow.writeError = null
        model.review(ReviewStatus.NEEDS_WORK); advanceUntilIdle()
        assertEquals(2, workflow.reviewCalls)
        assertEquals(Notice.ChangesRequested, model.state.value.notice)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun successfulReviewWithFailedReadbackIsNotReportedAsAnUnconfirmedWrite() = runTest(dispatcher) {
        val workflow = Workflow()
        val repository = object : BitbucketRepository by workflow {
            override suspend fun review(projectKey: String, repositorySlug: String, id: Long, userSlug: String,
                status: ReviewStatus, lastReviewedCommit: String): Reviewer {
                val result = workflow.review(projectKey, repositorySlug, id, userSlug, status, lastReviewedCommit)
                workflow.readError = ApiFailure.Connection()
                return result
            }
        }
        val model = connected(repository)
        model.review(ReviewStatus.APPROVED); advanceUntilIdle()
        assertEquals(1, workflow.reviewCalls)
        assertEquals(Notice.Approved, model.state.value.notice)
        assertFalse(model.state.value.mutationUncertain)
        assertNotNull(model.state.value.error)
        assertEquals("APPROVED", model.state.value.detail!!.participants.single().status)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun blockedAndCancelledMergeNeverWritesAndChangedRevisionMustBeReviewed() = runTest(dispatcher) {
        val workflow = Workflow().apply { check = MergeCheck(false, listOf("Build required")) }
        val model = connected(workflow)
        model.prepareMerge(); advanceUntilIdle()
        assertFalse(model.state.value.mergeCheck!!.canMerge)
        model.merge(); advanceUntilIdle(); assertEquals(0, workflow.mergeCalls)
        model.dismissMerge(); assertNull(model.state.value.mergeCheck)
        workflow.check = MergeCheck(false, emptyList())
        model.prepareMerge(); advanceUntilIdle()
        model.dismissMerge(); assertEquals(0, workflow.mergeCalls)
        model.prepareMerge(); advanceUntilIdle()
        workflow.pr = fixture.copy(from = fixture.from.copy(latestCommit = "changed-sha"))
        model.merge(); advanceUntilIdle()
        assertEquals(0, workflow.mergeCalls)
        assertEquals("changed-sha", model.state.value.detail!!.from.latestCommit)
        assertNotNull(model.state.value.error)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun mergeRequiresPreparationAndUsesTheConfirmedVersionOnlyOnce() = runTest(dispatcher) {
        val workflow = Workflow()
        val model = connected(workflow)
        model.merge(); advanceUntilIdle(); assertEquals(0, workflow.mergeCalls)
        model.prepareMerge(); advanceUntilIdle()
        assertTrue(model.state.value.mergeCheck!!.canMerge)
        model.merge(); model.merge(); advanceUntilIdle()
        assertEquals(1, workflow.mergeCalls)
        assertEquals(3, workflow.mergeVersion)
        assertEquals("MERGED", model.state.value.detail!!.state)
        assertEquals(Notice.Merged, model.state.value.notice)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun sourcePaginationPinsOneRevisionAndBackReturnsToParentDirectory() = runTest(dispatcher) {
        val workflow = Workflow()
        val model = connected(workflow)
        model.open(Route.Source(repo, "src/app.kt")); advanceUntilIdle()
        model.loadMore(); advanceUntilIdle()
        assertEquals(listOf(null to 0, "snapshot-sha" to 73), workflow.sourceCalls)
        assertEquals(listOf(1, 74), assertIs<SourcePage.File>(model.state.value.source).lines.map { it.number })
        model.back(); advanceUntilIdle()
        assertEquals(Route.Source(repo, "src"), model.state.value.route)
        model.back(); advanceUntilIdle(); assertEquals(Route.Source(repo), model.state.value.route)
        model.back(); advanceUntilIdle(); assertEquals(Route.PullRequests(repo), model.state.value.route)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun branchSelectionPinsCommitAndPickerBackRestoresNestedSource() = runTest(dispatcher) {
        val workflow = Workflow()
        val model = connected(workflow)
        model.open(Route.Source(repo)); advanceUntilIdle()
        model.openBranches(); advanceUntilIdle()
        model.selectBranch(model.state.value.branches.single()); advanceUntilIdle()
        val root = Route.Source(repo, at = "chart-sha", branchName = "feature/chart")
        assertEquals(root, model.state.value.route)
        val directory = root.copy(path = "src")
        model.openSource(assertIs<SourcePage.Directory>(model.state.value.source).entries.single()); advanceUntilIdle()
        assertEquals(directory, model.state.value.route)
        model.openBranches(); advanceUntilIdle()
        assertEquals(directory, assertIs<Route.Branches>(model.state.value.route).source)
        model.back(); advanceUntilIdle()
        assertEquals(directory, model.state.value.route)
        model.openSource(assertIs<SourcePage.Directory>(model.state.value.source).entries.single()); advanceUntilIdle()
        assertEquals(root.copy(path = "src/app.kt"), model.state.value.route)
        model.back(); advanceUntilIdle()
        assertEquals(directory, model.state.value.route)
        model.back(); advanceUntilIdle()
        assertEquals(root, model.state.value.route)
        assertEquals(listOf(null to 0) + List(6) { "chart-sha" to 0 }, workflow.sourceCalls)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun switchingBranchesWhileReadingKeepsTheFilePath() = runTest(dispatcher) {
        val workflow = Workflow()
        val model = connected(workflow)
        val file = Route.Source(repo, "src/app.kt", "snapshot-sha")
        model.open(file); advanceUntilIdle()
        model.openBranches(); advanceUntilIdle()
        model.selectBranch(model.state.value.branches.single()); advanceUntilIdle()
        assertEquals(file.copy(at = "chart-sha", branchName = "feature/chart"), model.state.value.route)
        assertEquals("chart-sha", assertIs<SourcePage.File>(model.state.value.source).revision)
        model.disconnect(); advanceUntilIdle()
    }
    @Test fun diffUsesTheDisplayedRevisionsAndBackRestoresPullRequestDetails() = runTest(dispatcher) {
        val model = connected(Workflow())
        model.openDiff(); advanceUntilIdle()
        assertEquals(Route.Diff(repo, 12, "source-sha", "target-sha"), model.state.value.route)
        assertNotNull(model.state.value.diff)
        model.back(); advanceUntilIdle()
        assertEquals(Route.Details(repo, 12), model.state.value.route)
        model.disconnect(); advanceUntilIdle()
    }
    companion object {
        private val project = Project("ORBIT", "Orbital Tools", null)
        private val repo = Repository(42, "flight-console", "Flight Console", project)
        private val fixture = PullRequest(12, 3, "Add telemetry", null, "OPEN", Person("alex.demo", "Alex Demo"),
            Branch("refs/heads/feature", "feature", repo, "source-sha"),
            Branch("refs/heads/main", "main", repo, "target-sha"), emptyList())
    }
}
