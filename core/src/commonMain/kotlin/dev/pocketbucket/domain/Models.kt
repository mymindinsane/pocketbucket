package dev.pocketbucket.domain

data class Project(val key: String, val name: String, val description: String?)
data class Repository(val id: Long, val slug: String, val name: String, val project: Project)
data class Person(val name: String, val displayName: String, val slug: String = name)
data class Reviewer(val user: Person, val status: String)
data class Branch(val id: String, val displayName: String, val repository: Repository, val latestCommit: String? = null)
data class PullRequest(
    val id: Long,
    val version: Int,
    val title: String,
    val description: String?,
    val state: String,
    val author: Person,
    val from: Branch,
    val to: Branch,
    val reviewers: List<Reviewer>,
    val participants: List<Reviewer> = emptyList(),
)

enum class ReviewStatus { APPROVED, NEEDS_WORK, UNAPPROVED }
data class RepositoryRef(val id: String, val displayName: String, val latestCommit: String)
data class SourceEntry(val path: String, val name: String, val type: String)
data class SourceLine(val number: Int, val text: String)
sealed interface SourcePage {
    val revision: String
    val nextStart: Int?
    data class Directory(override val revision: String, val entries: List<SourceEntry>, override val nextStart: Int?) : SourcePage
    data class File(override val revision: String, val lines: List<SourceLine>, val binary: Boolean,
        override val nextStart: Int?) : SourcePage
}
data class DiffLine(val type: String, val source: Int?, val destination: Int?, val text: String)
data class DiffHunk(val sourceLine: Int, val sourceSpan: Int, val destinationLine: Int, val destinationSpan: Int,
    val lines: List<DiffLine>)
data class FileDiff(val source: String?, val destination: String?, val binary: Boolean, val hunks: List<DiffHunk>)
data class PullRequestDiff(val files: List<FileDiff>, val truncated: Boolean)
data class MergeCheck(val conflicted: Boolean, val vetoes: List<String>) {
    val canMerge: Boolean get() = !conflicted && vetoes.isEmpty()
}

/** One server page. Consumers explicitly request nextStart; no eager traversal. */
data class Page<T>(val values: List<T>, val nextStart: Int?)

interface BitbucketRepository {
    suspend fun validateConnection()
    suspend fun projects(start: Int = 0): Page<Project>
    suspend fun repositories(projectKey: String, start: Int = 0): Page<Repository>
    suspend fun pullRequests(projectKey: String, repositorySlug: String, start: Int = 0): Page<PullRequest>
    suspend fun pullRequest(projectKey: String, repositorySlug: String, id: Long): PullRequest
    suspend fun diff(projectKey: String, repositorySlug: String, id: Long, fromCommit: String, toCommit: String): PullRequestDiff
    suspend fun currentUser(): Person
    suspend fun review(projectKey: String, repositorySlug: String, id: Long, userSlug: String,
        status: ReviewStatus, lastReviewedCommit: String): Reviewer
    suspend fun mergeCheck(projectKey: String, repositorySlug: String, id: Long): MergeCheck
    suspend fun merge(projectKey: String, repositorySlug: String, id: Long, version: Int): PullRequest
    suspend fun branches(projectKey: String, repositorySlug: String, start: Int = 0): Page<RepositoryRef>
    suspend fun source(projectKey: String, repositorySlug: String, path: String = "", at: String? = null,
        start: Int = 0): SourcePage
}
