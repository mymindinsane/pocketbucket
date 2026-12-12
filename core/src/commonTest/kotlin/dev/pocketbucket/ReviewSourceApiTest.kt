package dev.pocketbucket

import dev.pocketbucket.auth.*
import dev.pocketbucket.data.*
import dev.pocketbucket.domain.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

class ReviewSourceApiTest {
    private val connection = Connection(ServerUrl.parse("https://code.example.org/bitbucket"), Credentials.Token("fictional-token"))
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private fun api(handler: MockRequestHandler) = BitbucketApi(MockEngine(handler), connection)

    @Test fun ownsAndClosesEngineAfterRepeatedConnectionAttempts() = runTest(timeout = 10.seconds) {
        repeat(3) {
            val engine = MockEngine { respond(Fixtures.page(""), headers = headers) }
            val job = assertNotNull(engine.coroutineContext[Job])
            val api = BitbucketApi(engine, connection)
            try {
                RestBitbucketRepository(api).validateConnection()
                assertTrue(job.isActive)
                api.close()
                job.join() // Engine cleanup finishes asynchronously after its client child completes.
                assertTrue(job.isCompleted, "Closing a session must release its independently created engine")
                api.close()
            } finally { engine.close() }
        }
    }

    @Test fun identityUsesAuthenticatedUsernameAndResolvesTheActualSlug() = runTest {
        val requests = mutableListOf<String>()
        val api = api { request ->
            requests += request.url.encodedPath
            assertEquals("Bearer fictional-token", request.headers[HttpHeaders.Authorization])
            if (request.url.encodedPath.endsWith("whoami")) respond("alex.demo", headers = headersOf(HttpHeaders.ContentType, "text/plain"))
            else {
                assertEquals("alex.demo", request.url.parameters["filter"])
                respond(Fixtures.page("""{"name":"alex.demo","displayName":"Alex Demo","slug":"alex-slug"}"""), headers = headers)
            }
        }
        try {
            assertEquals("alex-slug", RestBitbucketRepository(api).currentUser().slug)
            assertEquals(listOf("/bitbucket/plugins/servlet/applinks/whoami", "/bitbucket/rest/api/1.0/users"), requests)
        } finally { api.close() }
    }

    @Test fun identityNeverSubstitutesASimilarlyNamedAccountOrHtmlLogin() = runTest {
        for (identity in listOf("alex.demo", "<html>login</html>", "anonymous")) {
            val api = api { request ->
                if (request.url.encodedPath.endsWith("whoami")) respond(identity)
                else respond(Fixtures.page("""{"name":"other.alex.demo","displayName":"Other","slug":"other"}"""), headers = headers)
            }
            try { assertFailsWith<ApiFailure.InvalidResponse> { RestBitbucketRepository(api).currentUser() } }
            finally { api.close() }
        }
    }

    @Test fun reviewWritesStatusAndReviewedCommitOnceToTheUserSlug() = runTest {
        for (status in ReviewStatus.entries) {
            var writes = 0
            val api = api { request ->
                writes++
                assertEquals(HttpMethod.Put, request.method)
                assertEquals("/bitbucket/rest/api/1.0/projects/ORBIT/repos/flight-console/pull-requests/12/participants/alex%2Freviewer", request.url.encodedPath)
                val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals(status.name, body["status"]?.jsonPrimitive?.content)
                assertEquals("abc123", body["lastReviewedCommit"]?.jsonPrimitive?.content)
                respond("""{"user":{"name":"alex.demo","displayName":"Alex","slug":"alex/reviewer"},"status":"${status.name}"}""", headers = headers)
            }
            try {
                val result = RestBitbucketRepository(api).review("ORBIT", "flight-console", 12, "alex/reviewer", status, "abc123")
                assertEquals(status.name, result.status)
                assertEquals(1, writes)
            } finally { api.close() }
        }
    }

    @Test fun mergeUsesOptimisticVersionAndImmediateServerDefaultStrategy() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("3", request.url.parameters["version"])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals(JsonPrimitive(3), body["version"])
            assertEquals(JsonPrimitive(false), body["autoMerge"])
            assertFalse(body.containsKey("strategyId"))
            respond(Fixtures.pullRequest.replace("\"state\":\"OPEN\"", "\"state\":\"MERGED\""), headers = headers)
        }
        try { assertEquals("MERGED", RestBitbucketRepository(api).merge("ORBIT", "flight-console", 12, 3).state) }
        finally { api.close() }
    }

    @Test fun conflictPermissionAndTransportFailuresNeverAutomaticallyRepeatWrites() = runTest {
        for (code in listOf(400, 401, 403, 409, 500)) {
            var calls = 0
            val api = api { calls++; respond("fictional-sensitive-error", HttpStatusCode.fromValue(code), headers) }
            try {
                val error = assertFailsWith<ApiFailure> { RestBitbucketRepository(api).merge("ORBIT", "flight-console", 12, 3) }
                if (code == 409) assertIs<ApiFailure.Conflict>(error)
                assertFalse(error.toString().contains("sensitive"))
                assertEquals(1, calls)
            } finally { api.close() }
        }
    }

    @Test fun mergeChecksPreserveVetoesAndTreatUnknownOutcomeAsBlocked() = runTest {
        for (outcome in listOf("CLEAN", "CONFLICTED", "UNKNOWN", "FUTURE")) {
            val api = api { respond("""{"conflicted":false,"outcome":"$outcome","vetoes":[{"summaryMessage":"Build required","detailedMessage":"Wait for CI"}]}""", headers = headers) }
            try {
                val check = RestBitbucketRepository(api).mergeCheck("ORBIT", "flight-console", 12)
                assertFalse(check.canMerge)
                assertEquals(listOf("Wait for CI"), check.vetoes)
                assertEquals(outcome != "CLEAN", check.conflicted)
            } finally { api.close() }
        }
    }

    @Test fun effectivePrDiffMapsRenamesBinaryLinesAndNestedTruncation() = runTest {
        val api = api { request ->
            if (!request.url.encodedPath.endsWith("/diff")) respond(Fixtures.pullRequest, headers = headers)
            else {
                assertNull(request.url.parameters["sinceId"])
                assertNull(request.url.parameters["untilId"])
                respond("""{"diffs":[
                  {"source":{"components":["old.kt"]},"destination":{"components":["src","new.kt"]},"hunks":[
                    {"sourceLine":1,"sourceSpan":1,"destinationLine":1,"destinationSpan":1,"segments":[
                      {"type":"REMOVED","lines":[{"source":1,"line":"old"}]},
                      {"type":"ADDED","lines":[{"destination":1,"line":"new","truncated":true}]}]}]},
                  {"destination":{"components":["logo.png"]},"binary":true}]}""", headers = headers)
            }
        }
        try {
            val diff = RestBitbucketRepository(api).diff("ORBIT", "flight-console", 12, "abc123", "def456")
            assertTrue(diff.truncated)
            assertEquals("src/new.kt", diff.files.first().destination)
            assertEquals("old.kt", diff.files.first().source)
            assertEquals(listOf("REMOVED", "ADDED"), diff.files.first().hunks.single().lines.map { it.type })
            assertTrue(diff.files.last().binary)
        } finally { api.close() }
    }

    @Test fun changedPrHeadRejectsTheDiffRatherThanShowingAnotherRevision() = runTest {
        var calls = 0
        val api = api { calls++; respond(Fixtures.pullRequest.replace("abc123", "new-head"), headers = headers) }
        try {
            assertFailsWith<ApiFailure.Conflict> { RestBitbucketRepository(api).diff("ORBIT", "flight-console", 12, "abc123", "def456") }
            assertEquals(1, calls)
        } finally { api.close() }
    }

    @Test fun sourceDirectoryAndFilePagesKeepEncodedPathsRevisionAndLineNumbers() = runTest {
        var calls = 0
        val api = api { request ->
            calls++
            assertEquals("fixed-commit", request.url.parameters["at"])
            if (calls == 1) respond("""{"revision":"fixed-commit","children":{"values":[{"path":{"components":["src","a b.kt"]},"type":"FILE"}],"isLastPage":true}}""", headers = headers)
            else {
                assertEquals("/bitbucket/rest/api/1.0/projects/ORBIT/repos/flight-console/browse/src/a%20b.kt", request.url.encodedPath)
                assertEquals("73", request.url.parameters["start"])
                respond("""{"revision":"fixed-commit","start":73,"lines":[{"text":"fun main() {}"}],"isLastPage":false,"nextPageStart":99}""", headers = headers)
            }
        }
        try {
            val repo = RestBitbucketRepository(api)
            val directory = assertIs<SourcePage.Directory>(repo.source("ORBIT", "flight-console", at = "fixed-commit"))
            assertEquals("src/a b.kt", directory.entries.single().path)
            val file = assertIs<SourcePage.File>(repo.source("ORBIT", "flight-console", "src/a b.kt", "fixed-commit", 73))
            assertEquals(74, file.lines.single().number)
            assertEquals(99, file.nextStart)
        } finally { api.close() }
    }

    @Test fun sourceHandlesBinaryAndRejectsTraversalAndMalformedCursor() = runTest {
        var calls = 0
        val api = api { calls++; respond(if (calls == 1) """{"revision":"abc123","binary":true}"""
            else """{"revision":"abc123","start":0,"lines":[],"isLastPage":false,"nextPageStart":0}""", headers = headers) }
        try {
            val repo = RestBitbucketRepository(api)
            assertTrue(assertIs<SourcePage.File>(repo.source("ORBIT", "flight-console", "logo.png")).binary)
            for (path in listOf("../secret", "src/../file", "/src", "src//file"))
                assertFailsWith<IllegalArgumentException> { repo.source("ORBIT", "flight-console", path) }
            assertEquals(1, calls)
            assertFailsWith<ApiFailure.InvalidResponse> { repo.source("ORBIT", "flight-console", "code.kt") }
        } finally { api.close() }
    }

    @Test fun oversizedJsonIsRejectedWithAnExplicitSizeError() = runTest {
        val api = api { respond(" ".repeat(4_000_001), headers = headers) }
        try { assertFailsWith<ApiFailure.TooLarge> { RestBitbucketRepository(api).projects() } }
        finally { api.close() }
    }
}
