package dev.pocketbucket.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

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
        val dark = mutableStateOf(false)
        val activity = ui.activity
        ui.runOnUiThread { activity.enableEdgeToEdge() }
        ui.setContent { App(model, darkTheme = dark.value) }
        awaitText("HTTPS server URL")
        ui.onNodeWithText("HTTPS server URL").performTextInput("https://code.example.org/bitbucket")
        ui.onNodeWithText("Username").performTextInput("sam.demo")
        ui.onNodeWithText("Password").performTextInput("fictional-password")
        click("Connect")
        awaitText("Orbital Tools"); click("Orbital Tools")
        awaitText("Flight Console"); click("Flight Console")
        awaitText("Add telemetry chart"); click("Add telemetry chart")
        awaitText("View diff"); capture("01-pull-request")
        click("View diff")
        awaitText("src/Telemetry.kt"); capture("02-diff")
        click("src/Telemetry.kt")
        ui.onNodeWithText("    require(samples.isNotEmpty())").assertDoesNotExist()
        ui.onNodeWithContentDescription("Wrap lines").assertIsOn().performClick().assertIsOff()
        ui.onNodeWithText("    require(samples.isNotEmpty())").assertDoesNotExist()
        click("src/Telemetry.kt")
        awaitText("    require(samples.isNotEmpty())")
        val scrollRows = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        val ranges = scrollRows.fetchSemanticsNodes().map { it.config[SemanticsProperties.HorizontalScrollAxisRange] }
        assertTrue(ranges.size >= 2)
        assertTrue(ranges.all { it.value() == 0f })
        ui.onNodeWithText("    require(samples.isNotEmpty())").performTouchInput { swipeLeft() }
        ui.waitForIdle()
        val offset = ranges.first().value()
        assertTrue(offset > 0f)
        assertTrue(ranges.all { it.value() == offset })
        ui.onNodeWithContentDescription("Wrap lines").performClick().assertIsOn()
        ui.runOnIdle {
            dark.value = true
            activity.enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        }
        capture("09-diff-dark")
        ui.runOnIdle {
            dark.value = false
            activity.enableEdgeToEdge()
        }
        ui.onNodeWithContentDescription("Back").performClick()
        awaitText("View diff")

        fun review(label: String, receipt: String) {
            click("Review")
            awaitText("Submit review")
            ui.onNodeWithText("Submit review").assertIsNotEnabled()
            click(label)
            if (server.reviewWrites.isEmpty()) {
                capture("10-review")
                assertTrue(server.reviewWrites.isEmpty())
            }
            click("Submit review")
            awaitText(receipt)
            ui.waitUntil(10_000) { !model.state.value.actionBusy }
        }
        review("Approve", "Pull request approved.")
        capture("03-approved")
        review("Request changes", "Changes requested.")
        capture("04-changes-requested")
        review("Clear review", "Review status cleared.")
        review("Approve", "Pull request approved.")
        click("Merge")
        awaitText("Confirm merge"); capture("05-merge-confirmation")
        click("Cancel")
        assertEquals(0, server.merges)
        click("Merge"); awaitText("Confirm merge"); click("Confirm merge")
        awaitText("Pull request merged.")
        awaitText("Merged"); capture("06-merged")
        ui.onNodeWithText("Review").assertDoesNotExist()
        assertEquals(listOf("APPROVED", "NEEDS_WORK", "UNAPPROVED", "APPROVED"), server.reviewWrites)
        assertEquals(1, server.merges)
        ui.onNodeWithContentDescription("Back").performClick()
        awaitText("Source"); click("Source")
        awaitText("src")
        click("Default branch")
        awaitText("main"); click("main")
        awaitText("src"); capture("07-source-tree"); click("src")
        awaitText("Telemetry.kt"); click("Telemetry.kt")
        awaitText("package dev.orbit.telemetry"); capture("08-source-file")
        ui.onNodeWithText("    return samples.average()").assertExists()
        assertTrue(server.sourceReads >= 3)
        ui.onNodeWithContentDescription("More options").performClick()
        awaitText("Disconnect"); click("Disconnect")
        awaitText("Connect to Bitbucket Data Center")
        ui.waitUntil(10_000) { !model.state.value.loading }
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
        val automation = instrumentation.uiAutomation
        val app = instrumentation.targetContext.packageName
        // UiAutomation can connect before its first active window is available, even
        // when Compose is idle. Never export a frame from a different foreground app.
        ui.waitUntil(10_000) { automation.rootInActiveWindow?.packageName == app }
        val bitmap = requireNotNull(automation.takeScreenshot())
        check(automation.rootInActiveWindow?.packageName == app) { "App lost focus while capturing $name" }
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
      "author":{"user":$author},"reviewers":[${participant()},{"user":{"name":"mina.demo","displayName":"Mina Chen"},"status":"APPROVED"}],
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
              {"sourceLine":9,"sourceSpan":5,"destinationLine":9,"destinationSpan":6,"segments":[
                {"type":"CONTEXT","lines":[{"source":9,"destination":9,"line":"fun average("},
                  {"source":10,"destination":10,"line":"    samples: List<Double>"},
                  {"source":11,"destination":11,"line":"): Double {"}]},
                {"type":"REMOVED","lines":[{"source":12,"line":"    return samples.sum() / samples.size.toDouble()"}]},
                {"type":"ADDED","lines":[{"destination":12,"line":"    require(samples.isNotEmpty())"},{"destination":13,"line":"    return samples.average()"}]},
                {"type":"CONTEXT","lines":[{"source":13,"destination":14,"line":"}"}]}]}]},
              {"destination":{"components":["test","TelemetryTest.kt"]},"hunks":[
                {"sourceLine":0,"sourceSpan":0,"destinationLine":1,"destinationSpan":7,"segments":[
                  {"type":"ADDED","lines":[{"destination":1,"line":"package dev.orbit.telemetry"},
                    {"destination":2,"line":""},{"destination":3,"line":"import kotlin.test.*"},
                    {"destination":4,"line":""},{"destination":5,"line":"@Test fun emptySamples() {"},
                    {"destination":6,"line":"    assertFails { average(emptyList()) }"},
                    {"destination":7,"line":"}"}]}]}]}],"truncated":false}"""
            path.endsWith("/branches") -> page("""{"id":"refs/heads/main","displayId":"main","latestCommit":"def456789abc"},{"id":"refs/heads/feature/telemetry","displayId":"feature/telemetry","latestCommit":"abc123456789"}""")
            path.contains("/browse") -> {
                sourceReads++
                val revision = request.url.parameters["at"] ?: "def456789abc"
                when {
                    path.endsWith("/browse") -> """{"revision":"$revision","children":${page("""{"path":{"components":["docs"],"name":"docs"},"type":"DIRECTORY"},
                        {"path":{"components":["gradle"],"name":"gradle"},"type":"DIRECTORY"},
                        {"path":{"components":["src"],"name":"src"},"type":"DIRECTORY"},
                        {"path":{"components":["test"],"name":"test"},"type":"DIRECTORY"},
                        {"path":{"components":[".gitignore"],"name":".gitignore"},"type":"FILE"},
                        {"path":{"components":["build.gradle.kts"],"name":"build.gradle.kts"},"type":"FILE"},
                        {"path":{"components":["gradlew"],"name":"gradlew"},"type":"FILE"},
                        {"path":{"components":["README.md"],"name":"README.md"},"type":"FILE"},
                        {"path":{"components":["settings.gradle.kts"],"name":"settings.gradle.kts"},"type":"FILE"}""")}}"""
                    path.endsWith("/src") -> """{"revision":"$revision","children":${page("""{"path":{"components":["src","Telemetry.kt"],"name":"Telemetry.kt"},"type":"FILE"}""")}}"""
                    else -> buildJsonObject {
                        put("revision", revision); put("start", 0); put("isLastPage", true)
                        putJsonArray("lines") {
                            listOf("package dev.orbit.telemetry", "", "// Fictional spacecraft telemetry", "data class Sample(",
                                "    val timestamp: Long,", "    val value: Double,", ")", "", "fun average(",
                                "    samples: List<Double>", "): Double {", "    require(samples.isNotEmpty())", "    return samples.average()", "}", "",
                                "fun latest(samples: List<Sample>) =", "    samples.maxByOrNull { it.timestamp }").forEach {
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
