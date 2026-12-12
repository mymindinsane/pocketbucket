package dev.pocketbucket.data

import dev.pocketbucket.domain.*
import kotlinx.serialization.Serializable

@Serializable internal data class PathDto(val components: List<String>, val name: String = components.lastOrNull().orEmpty()) {
    fun text(): String = components.joinToString("/")
}
@Serializable internal data class RefDto(val id: String, val displayId: String, val latestCommit: String) {
    fun toDomain() = RepositoryRef(id, displayId, latestCommit)
}
@Serializable internal data class EntryDto(val path: PathDto, val type: String) {
    fun toDomain() = SourceEntry(path.text(), path.name, type)
}
@Serializable internal data class SourceLineDto(val text: String)
@Serializable internal data class BrowseDto(
    val revision: String,
    val children: PageDto<EntryDto>? = null,
    val lines: List<SourceLineDto>? = null,
    val binary: Boolean = false,
    val isLastPage: Boolean? = null,
    val nextPageStart: Int? = null,
    val start: Int = 0,
) {
    fun toDomain(requestStart: Int): SourcePage {
        if (revision.isBlank()) throw ApiFailure.InvalidResponse()
        children?.let {
            val page = it.toDomain(requestStart) { entry -> entry.toDomain() }
            return SourcePage.Directory(revision, page.values, page.nextStart)
        }
        if (binary) return SourcePage.File(revision, emptyList(), true, null)
        val content = lines ?: throw ApiFailure.InvalidResponse()
        if (isLastPage == null || start != requestStart) throw ApiFailure.InvalidResponse()
        val next = if (isLastPage) null else nextPageStart?.takeIf { it > requestStart }
            ?: throw ApiFailure.InvalidResponse()
        return SourcePage.File(revision, content.mapIndexed { i, line -> SourceLine(start + i + 1, line.text) }, false, next)
    }
}

@Serializable internal data class DiffLineDto(val line: String, val source: Int? = null,
    val destination: Int? = null, val truncated: Boolean = false)
@Serializable internal data class SegmentDto(val type: String, val lines: List<DiffLineDto>, val truncated: Boolean = false)
@Serializable internal data class HunkDto(val sourceLine: Int, val sourceSpan: Int,
    val destinationLine: Int, val destinationSpan: Int, val segments: List<SegmentDto>, val truncated: Boolean = false)
@Serializable internal data class FileDiffDto(val source: PathDto? = null, val destination: PathDto? = null,
    val hunks: List<HunkDto> = emptyList(), val binary: Boolean = false, val truncated: Boolean = false)
@Serializable internal data class DiffDto(val diffs: List<FileDiffDto>, val truncated: Boolean = false) {
    fun toDomain(): PullRequestDiff {
        if (diffs.any { it.source == null && it.destination == null }) throw ApiFailure.InvalidResponse()
        return PullRequestDiff(diffs.map { file ->
            FileDiff(file.source?.text(), file.destination?.text(), file.binary, file.hunks.map { hunk ->
                DiffHunk(hunk.sourceLine, hunk.sourceSpan, hunk.destinationLine, hunk.destinationSpan,
                    hunk.segments.flatMap { segment -> segment.lines.map {
                        DiffLine(segment.type, it.source, it.destination, it.line)
                    } })
            })
        }, truncated || diffs.any { file -> file.truncated || file.hunks.any { hunk ->
            hunk.truncated || hunk.segments.any { segment -> segment.truncated || segment.lines.any { it.truncated } }
        } })
    }
}
@Serializable internal data class VetoDto(val summaryMessage: String, val detailedMessage: String? = null)
@Serializable internal data class MergeCheckDto(val conflicted: Boolean, val vetoes: List<VetoDto>, val outcome: String? = null,
    val canMerge: Boolean? = null) {
    fun toDomain() = MergeCheck(conflicted || (outcome != null && outcome != "CLEAN"),
        vetoes.map { it.detailedMessage?.takeIf(String::isNotBlank) ?: it.summaryMessage }.let {
            if (canMerge == false && it.isEmpty()) listOf("The server did not permit this merge.") else it
        })
}
