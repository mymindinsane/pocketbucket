package dev.pocketbucket.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.pocketbucket.auth.*
import dev.pocketbucket.data.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import java.io.File
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*

/** Real Android UI + production ViewModel/REST adapter, with fictional offline HTTP fixtures. */
@RunWith(AndroidJUnit4::class)
class ReviewSourceFlowTest {
    @get:Rule val ui = createComposeRule()

    @Test fun browseReviewAndMergeThroughTheRenderedApp() {
        val server = FictionalBitbucket()
        var saved: Connection? = null
        val store = object : CredentialStore {
            override suspend fun load(): Connection? = saved
            override suspend fun save(connection: Connection) { saved = connection }
            override suspend fun clear() { saved = null }
        }
        lateinit var model: PocketBucketViewModel
        ui.runOnUiThread {
            model = PocketBucketViewModel(store) { connection ->
                val api = BitbucketApi(MockEngine { request -> server.respond(this, request) }, connection)
                Session(RestBitbucketRepository(api), api::close)
            }
        }
        ui.setContent { App(model) }
        ui.onNodeWithText("HTTPS server URL").performTextInput("https://code.example.org/bitbucket")
        ui.onNodeWithText("Username").performTextInput("sam.demo")
        ui.onNodeWithText("Password").performTextInput("fictional-password")
        click("Connect")
        awaitText("Orbital Tools"); click("Orbital Tools")
        awaitText("Flight Console"); click("Flight Console")
        awaitText("#12 Add telemetry chart"); click("#12 Add telemetry chart")
        awaitText("View diff"); capture("01-pull-request")
        click("View diff")
        awaitText("src/Telemetry.kt"); capture("02-diff")
        click("Back")
        awaitText("View diff")
        click("Approve")
        awaitText("Pull request approved."); capture("03-approved")
        click("Request changes")
        awaitText("Changes requested."); capture("04-changes-requested")
        click("Merge…")
        awaitText("Confirm merge"); capture("05-merge-confirmation")
        click("Confirm merge")
        awaitText("Pull request merged.")
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        awaitText("MERGED"); capture("06-merged")
        assertEquals(listOf("APPROVED", "NEEDS_WORK"), server.reviewWrites)
        assertEquals(1, server.merges)
        click("Back")
        awaitText("Source"); click("Source")
        awaitText("src/"); capture("07-source-tree")
        click("Branches"); awaitText("main"); click("main")
        awaitText("src/"); click("src/")
        awaitText("Telemetry.kt"); click("Telemetry.kt")
        awaitText("1  package dev.orbit.telemetry"); capture("08-source-file")
        ui.onNodeWithText("12      return samples.average()").assertExists()
        assertTrue(server.sourceReads >= 3)
        ui.runOnUiThread { model.disconnect() }
        awaitText("Connect to Bitbucket Data Center")
        assertNull(saved)
    }

    private fun click(text: String) {
        val node = ui.onNodeWithText(text)
        // Lazy items need scrolling, while toolbar/dialog items are already visible.
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
    }
    private fun awaitText(text: String) {
        ui.waitUntil(60_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
    }
    private fun capture(name: String) {
        ui.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.uiAutomation.rootInActiveWindow?.packageName == instrumentation.targetContext.packageName) {
            "An Android system window is covering the app; do not record it as a product screenshot."
        }
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = File(instrumentation.targetContext.filesDir, "screenshots").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

private class FictionalBitbucket {
    private var status = "UNAPPROVED"
    private var state = "OPEN"
    private var version = 3
    val reviewWrites = mutableListOf<String>()
    var merges = 0
    var sourceReads = 0
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val project = """{"key":"ORBIT","name":"Orbital Tools","description":"Fictional spacecraft tooling"}"""
    private val repository = """{"id":42,"slug":"flight-console","name":"Flight Console","project":$project}"""
    private val author = """{"name":"alex.demo","displayName":"Alex Demo","slug":"alex-demo"}"""
    private val reviewer = """{"name":"sam.demo","displayName":"Sam Demo","slug":"sam-reviewer"}"""
    private fun participant() = """{"user":$reviewer,"status":"$status"}"""
    private fun pr() = """{"id":12,"version":$version,"title":"Add telemetry chart",
      "description":"Display live telemetry with a moving average.\nIncludes input validation and a focused regression test.","state":"$state",
      "author":{"user":$author},"reviewers":[${participant()}],
      "fromRef":{"id":"refs/heads/feature/telemetry","displayId":"feature/telemetry","latestCommit":"abc123456789","repository":$repository},
      "toRef":{"id":"refs/heads/main","displayId":"main","latestCommit":"def456789abc","repository":$repository}}"""
    private fun page(values: String) = """{"values":[$values],"isLastPage":true}"""
    fun respond(scope: MockRequestHandleScope, request: io.ktor.client.request.HttpRequestData): io.ktor.client.request.HttpResponseData {
        assertNotNull(request.headers[HttpHeaders.Authorization])
        val path = request.url.encodedPath
        val body = when {
            path.endsWith("/whoami") -> return scope.respond("sam.demo", headers = headersOf(HttpHeaders.ContentType, "text/plain"))
            path.endsWith("/users") -> page(reviewer)
            path.endsWith("/dashboard/pull-requests") -> page("")
            path.endsWith("/projects") -> page(project)
            path.endsWith("/repos") -> page(repository)
            path.endsWith("/participants/sam-reviewer") -> {
                assertEquals(HttpMethod.Put, request.method)
                val json = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals("abc123456789", json["lastReviewedCommit"]?.jsonPrimitive?.content)
                status = json.getValue("status").jsonPrimitive.content
                reviewWrites += status; version++
                participant()
            }
            path.endsWith("/merge") && request.method == HttpMethod.Get -> """{"conflicted":false,"outcome":"CLEAN","vetoes":[]}"""
            path.endsWith("/merge") -> {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals(version.toString(), request.url.parameters["version"])
                state = "MERGED"; version++; merges++; pr()
            }
            path.endsWith("/diff") -> """{"diffs":[{"source":{"components":["src","Telemetry.kt"]},"destination":{"components":["src","Telemetry.kt"]},"hunks":[
              {"sourceLine":8,"sourceSpan":4,"destinationLine":8,"destinationSpan":5,"segments":[
                {"type":"CONTEXT","lines":[{"source":8,"destination":8,"line":"fun average(samples: List<Double>): Double {"}]},
                {"type":"REMOVED","lines":[{"source":9,"line":"    return samples.sum() / samples.size"}]},
                {"type":"ADDED","lines":[{"destination":9,"line":"    require(samples.isNotEmpty())"},{"destination":10,"line":"    return samples.average()"}]},
                {"type":"CONTEXT","lines":[{"source":10,"destination":11,"line":"}"}]}]}]}],"truncated":false}"""
            path.endsWith("/branches") -> page("""{"id":"refs/heads/main","displayId":"main","latestCommit":"def456789abc"},{"id":"refs/heads/feature/telemetry","displayId":"feature/telemetry","latestCommit":"abc123456789"}""")
            path.contains("/browse") -> {
                sourceReads++
                val revision = request.url.parameters["at"] ?: "def456789abc"
                when {
                    path.endsWith("/browse") -> """{"revision":"$revision","children":${page("""{"path":{"components":["src"],"name":"src"},"type":"DIRECTORY"},{"path":{"components":["README.md"],"name":"README.md"},"type":"FILE"}""")}}"""
                    path.endsWith("/src") -> """{"revision":"$revision","children":${page("""{"path":{"components":["src","Telemetry.kt"],"name":"Telemetry.kt"},"type":"FILE"}""")}}"""
                    else -> buildJsonObject {
                        put("revision", revision); put("start", 0); put("isLastPage", true)
                        putJsonArray("lines") {
                            listOf("package dev.orbit.telemetry", "", "// Fictional spacecraft telemetry", "data class Sample(",
                                "    val timestamp: Long,", "    val value: Double,", ")", "", "fun average(",
                                "    samples: List<Double>", "): Double {", "    return samples.average()", "}").forEach {
                                add(buildJsonObject { put("text", it) })
                            }
                        }
                    }.toString()
                }
            }
            path.endsWith("/pull-requests") -> page(if (state == "OPEN") pr() else "")
            path.endsWith("/pull-requests/12") -> pr()
            else -> error("Unexpected fictional route: $path")
        }
        return scope.respond(body, headers = headers)
    }
}
