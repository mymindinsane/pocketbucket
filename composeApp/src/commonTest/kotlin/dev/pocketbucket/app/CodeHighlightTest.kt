package dev.pocketbucket.app

import kotlin.test.*

class CodeHighlightTest {
    @Test fun highlightsKotlinTokensWithoutChangingTextOrOffsets() {
        val text = "\tfun average(samples: List<Double>) = samples.average() // 📊"
        val light = highlightCode(text, "src/Telemetry.kt", dark = false)
        val dark = highlightCode(text, "src/Telemetry.kt", dark = true)
        assertEquals(text, light.text)
        assertEquals(text, dark.text)
        assertEquals(listOf("fun", "average", "List", "Double", "average", "// 📊"),
            light.spanStyles.map { text.substring(it.start, it.end) })
        assertEquals(light.spanStyles.map { it.start to it.end }, dark.spanStyles.map { it.start to it.end })
        assertNotEquals(light.spanStyles.first().item.color, dark.spanStyles.first().item.color)
    }

    @Test fun ignoresCommentMarkersAndEscapesInsideStringLiterals() {
        val text = """val url = "https://example.org/\"x\"" /* // */ + 42"""
        val code = highlightCode(text, "build.gradle.kts", dark = false)
        assertEquals(listOf("val", text.substringAfter("= ").substringBefore(" /*"), "/* // */", "42"),
            code.spanStyles.map { text.substring(it.start, it.end) })
        val python = """print("#") # comment"""
        assertEquals(listOf("print", "\"#\"", "# comment"),
            highlightCode(python, "test.py", false).spanStyles.map { python.substring(it.start, it.end) })
    }

    @Test fun fallsBackToExactPlainTextForProseAndLongLines() {
        val prose = "A class in 2026 // example"
        val minified = "return 0;".repeat(1000)
        for ((text, path) in listOf(prose to "README.md", prose to "src.kt/README", minified to "app.js")) {
            val result = highlightCode(text, path, false)
            assertEquals(text, result.text)
            assertTrue(result.spanStyles.isEmpty())
        }
    }
}
