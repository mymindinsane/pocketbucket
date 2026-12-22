package dev.pocketbucket.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

private enum class Syntax(words: String) {
    Kotlin("abstract as break by catch class companion const constructor continue data do else enum finally for fun " +
        "if import in init inline interface internal is lateinit object open override package private protected public " +
        "return sealed super suspend this throw try typealias val var vararg when while"),
    Java("abstract break case catch class continue default do else enum extends final finally for if implements " +
        "import instanceof interface new package private protected public record return static super switch this throw throws try void while"),
    JavaScript("async await break case catch class const continue default else export extends finally for from function " +
        "if implements import in instanceof interface let new of private public return static switch this throw try type var while yield"),
    Swift("as break case catch class continue default do else enum extension for func guard if import in init " +
        "internal is let private protocol public return struct switch throw throws try var while"),
    Python("and as assert async await break class continue def del elif else except finally for from if import " +
        "in is lambda not or pass raise return try while with yield"),
    Json("");

    val keywords = words.split(' ').toSet()
}

private class Ink(keyword: Long, function: Long, value: Long, string: Long, comment: Long) {
    val keyword = SpanStyle(color = Color(keyword))
    val function = SpanStyle(color = Color(function))
    val value = SpanStyle(color = Color(value))
    val string = SpanStyle(color = Color(string))
    val comment = SpanStyle(color = Color(comment))
}

private val lightInk = Ink(0xFFB42335, 0xFF6941AC, 0xFF0859AB, 0xFF126441, 0xFF576576)
private val darkInk = Ink(0xFFFF9994, 0xFFD6ADFF, 0xFF82CBFF, 0xFF90DDB3, 0xFFA1ABB9)

// Diff hunks and paginated files can start mid-expression. Highlight each line independently
// and skip styling minified lines to bound the number of spans sent to the text renderer.
internal fun highlightCode(text: String, path: String, dark: Boolean): AnnotatedString {
    if (text.isEmpty() || text.length > 4096) return AnnotatedString(text)
    val syntax = when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> Syntax.Kotlin
        "java" -> Syntax.Java
        "js", "mjs", "jsx", "ts", "tsx" -> Syntax.JavaScript
        "swift" -> Syntax.Swift
        "py" -> Syntax.Python
        "json" -> Syntax.Json
        else -> return AnnotatedString(text)
    }
    val ink = if (dark) darkInk else lightInk
    val backticks = syntax == Syntax.JavaScript || syntax == Syntax.Kotlin || syntax == Syntax.Swift
    val slashComments = syntax != Syntax.Python && syntax != Syntax.Json
    return buildAnnotatedString {
        append(text)
        var i = 0
        while (i < text.length) {
            val start = i
            val c = text[i++]
            val style = when {
                (c == '/' && slashComments && text.getOrNull(i) == '/') || (c == '#' && syntax == Syntax.Python) -> {
                    i = text.length
                    ink.comment
                }
                c == '/' && slashComments && text.getOrNull(i) == '*' -> {
                    val end = text.indexOf("*/", start + 2)
                    i = if (end < 0) text.length else end + 2
                    ink.comment
                }
                c == '"' || (syntax != Syntax.Json && c == '\'') || (backticks && c == '`') -> {
                    while (i < text.length) {
                        val next = text[i++]
                        if (next == c) break
                        if (next == '\\' && i < text.length) i++
                    }
                    ink.string
                }
                c.isDigit() -> {
                    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                    ink.value
                }
                c.isLetter() || c == '_' -> {
                    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                    val word = text.substring(start, i)
                    when {
                        word in syntax.keywords -> ink.keyword
                        word == "true" || word == "false" || word == "null" -> ink.value
                        syntax == Syntax.Json -> null
                        c.isUpperCase() -> ink.value
                        text.getOrNull(i) == '(' -> ink.function
                        else -> null
                    }
                }
                else -> null
            }
            if (style != null) addStyle(style, start, i)
        }
    }
}
