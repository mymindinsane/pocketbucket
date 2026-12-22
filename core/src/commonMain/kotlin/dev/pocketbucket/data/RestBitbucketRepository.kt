package dev.pocketbucket.data

import dev.pocketbucket.domain.*
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.*

/** Version-specific DTOs and paths stay here, independent of presentation. */
class RestBitbucketRepository(private val api: BitbucketApi) : BitbucketRepository {
    override suspend fun validateConnection() {
        // Unlike public projects, the personal dashboard requires an authenticated user.
        api.get<PageDto<PullRequestDto>>(listOf("dashboard", "pull-requests"), start = 0, limit = 1)
            .toDomain(0) { it.toDomain() }
    }
    override suspend fun projects(start: Int): Page<Project> =
        api.get<PageDto<ProjectDto>>(listOf("projects"), start).toDomain(start) { it.toDomain() }

    override suspend fun repositories(projectKey: String, start: Int): Page<Repository> =
        api.get<PageDto<RepositoryDto>>(listOf("projects", projectKey, "repos"), start)
            .toDomain(start) { it.toDomain() }

    override suspend fun pullRequests(projectKey: String, repositorySlug: String, start: Int): Page<PullRequest> =
        api.get<PageDto<PullRequestDto>>(listOf("projects", projectKey, "repos", repositorySlug, "pull-requests"),
            start, state = "OPEN").toDomain(start) { it.toDomain() }

    override suspend fun pullRequest(projectKey: String, repositorySlug: String, id: Long): PullRequest {
        require(id > 0)
        return api.get<PullRequestDto>(listOf("projects", projectKey, "repos", repositorySlug,
            "pull-requests", id.toString())).toDomain()
    }

    private fun repo(project: String, slug: String) = listOf("projects", project, "repos", slug)
    private fun pr(project: String, slug: String, id: Long): List<String> {
        require(id > 0)
        return repo(project, slug) + listOf("pull-requests", id.toString())
    }
    override suspend fun diff(projectKey: String, repositorySlug: String, id: Long,
        fromCommit: String, toCommit: String): PullRequestDiff {
        require(fromCommit.isNotBlank() && toCommit.isNotBlank())
        suspend fun checkRevision() {
            val current = pullRequest(projectKey, repositorySlug, id)
            if (current.from.latestCommit != fromCommit || current.to.latestCommit != toCommit) throw ApiFailure.Conflict()
        }
        checkRevision()
        // Use the effective PR diff (merge base), not an arbitrary target-to-source range.
        val diff = api.request<DiffDto>(pr(projectKey, repositorySlug, id) + "diff", query = mapOf(
            "contextLines" to "3", "withComments" to "false",
        )).toDomain()
        checkRevision()
        return diff
    }
    override suspend fun currentUser(): Person {
        val username = api.authenticatedUsername()
        // A username is not necessarily a user slug. Resolve the exact authenticated account.
        var start = 0
        repeat(10) {
            val page = api.request<PageDto<PersonDto>>(listOf("users"), query = mapOf(
                "filter" to username, "start" to start.toString(), "limit" to "100",
            )).toDomain(start) { it }
            page.values.singleOrNull { it.name == username }?.let {
                if (it.slug.isNullOrBlank()) throw ApiFailure.InvalidResponse()
                return it.toDomain()
            }
            start = page.nextStart ?: throw ApiFailure.InvalidResponse()
        }
        throw ApiFailure.InvalidResponse()
    }
    override suspend fun review(projectKey: String, repositorySlug: String, id: Long, userSlug: String,
        status: ReviewStatus, lastReviewedCommit: String): Reviewer {
        require(userSlug.isNotBlank() && lastReviewedCommit.isNotBlank())
        val result = api.request<ParticipantDto>(pr(projectKey, repositorySlug, id) + listOf("participants", userSlug),
            method = HttpMethod.Put, body = buildJsonObject {
                put("status", status.name); put("lastReviewedCommit", lastReviewedCommit)
            })
        return Reviewer(result.user.toDomain(), result.status)
    }
    override suspend fun mergeCheck(projectKey: String, repositorySlug: String, id: Long): MergeCheck =
        api.request<MergeCheckDto>(pr(projectKey, repositorySlug, id) + "merge").toDomain()

    override suspend fun merge(projectKey: String, repositorySlug: String, id: Long, version: Int): PullRequest {
        require(version >= 0)
        return api.request<PullRequestDto>(pr(projectKey, repositorySlug, id) + "merge", method = HttpMethod.Post,
            query = mapOf("version" to version.toString()), body = buildJsonObject {
                put("version", version); put("autoMerge", false)
            }).toDomain()
    }
    override suspend fun branches(projectKey: String, repositorySlug: String, start: Int): Page<RepositoryRef> {
        require(start >= 0)
        return api.request<PageDto<RefDto>>(repo(projectKey, repositorySlug) + "branches", query = mapOf(
            "start" to start.toString(), "limit" to "25", "orderBy" to "ALPHABETICAL",
        )).toDomain(start) { it.toDomain() }
    }
    override suspend fun source(projectKey: String, repositorySlug: String, path: String, at: String?, start: Int): SourcePage {
        require(start >= 0)
        val parts = if (path.isEmpty()) emptyList() else path.split('/').also {
            require(it.none { part -> part.isEmpty() || part == "." || part == ".." })
        }
        return api.request<BrowseDto>(repo(projectKey, repositorySlug) + "browse" + parts, query = buildMap {
            put("start", start.toString()); put("limit", "100")
            at?.let { require(it.isNotBlank()); put("at", it) }
        }).toDomain(start)
    }
}
