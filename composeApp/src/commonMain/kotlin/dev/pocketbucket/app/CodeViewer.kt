package dev.pocketbucket.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pocketbucket.domain.*
import kotlin.math.roundToInt

// Share one horizontal offset across lazy rows. Numbers, markers and file headers stay put.
// Only visible lines are measured, so loading a large file doesn't lay out the entire file.
internal class CodeViewport(val wrap: Boolean, private val collapsed: MutableMap<Int, Boolean>) {
    fun folded(index: Int) = collapsed[index] == true
    fun toggle(index: Int) { collapsed[index] = !folded(index) }
    private var maximum = 0f
    private var offset by mutableFloatStateOf(0f)
    private val pan = ScrollableState { delta ->
        val previous = offset
        offset = (previous - delta).coerceIn(0f, maximum)
        previous - offset
    }

    fun rowModifier() = if (wrap) Modifier else Modifier.scrollable(pan, Orientation.Horizontal).semantics {
        horizontalScrollAxisRange = ScrollAxisRange(value = { offset }, maxValue = { maximum })
        scrollBy { x, _ -> pan.dispatchRawDelta(-x) != 0f }
    }

    fun textModifier() = if (wrap) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
        val text = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
        maximum = maxOf(maximum, (text.width - constraints.maxWidth).toFloat())
        layout(constraints.maxWidth, text.height) { text.place(-offset.roundToInt(), 0) }
    }
}

@Composable
internal fun rememberCodeViewport(wrap: Boolean): CodeViewport {
    val collapsed = remember { mutableStateMapOf<Int, Boolean>() }
    return remember(wrap, LocalDensity.current) { CodeViewport(wrap, collapsed) }
}

private val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp,
    lineHeight = 21.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    textDirection = TextDirection.Ltr, letterSpacing = 0.sp)

@Composable
private fun CodeLine(code: CodeViewport, path: String, text: String, digits: Int,
    old: Int? = null, number: Int?, kind: String? = null) {
    val dark = colors.dark
    val highlighted = remember(text, path, dark) { highlightCode(text, path, dark) }
    val diff = kind != null
    val (marker, bg, ink) = when (kind) {
        "ADDED" -> Triple("+", if (dark) Color(0xFF113524) else Color(0xFFDAFBE1), colors.green)
        "REMOVED" -> Triple("−", if (dark) Color(0xFF411D25) else Color(0xFFFFEBE9), colors.error)
        else -> Triple(" ", colors.surface, colors.onSurfaceVariant)
    }
    val side = if (diff) 12 else 24
    val gutter = with(LocalDensity.current) { (digits * 7.5f).sp.toDp() } + side.dp
    val gutterColor = ink.copy(alpha = if (marker == " ") .045f else .10f)
    Row(Modifier.fillMaxWidth().background(bg).drawBehind {
        val width = gutter.roundToPx() * if (diff) 2 else 1
        drawRect(gutterColor, size = Size(width.toFloat(), size.height))
    }.then(code.rowModifier())) {
        val numberStyle = mono.copy(textAlign = TextAlign.End, color = ink, fontSize = 12.sp)
        val numberBox = Modifier.width(gutter)
            .padding(end = if (diff) 5.dp else 10.dp)
        if (diff) Text(old?.takeIf { it > 0 }?.toString().orEmpty(), numberBox, style = numberStyle)
        Text(number?.takeIf { it > 0 }?.toString().orEmpty(), numberBox, style = numberStyle)
        if (diff) Text(marker, Modifier.width(19.dp), style = mono, color = ink, textAlign = TextAlign.Center)
        else Spacer(Modifier.width(12.dp))
        SelectionContainer(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(highlighted, code.textModifier(), style = mono, softWrap = code.wrap)
        }
    }
}

internal fun LazyListScope.sourceContent(route: Route.Source, state: AppState,
    model: PocketBucketViewModel, code: CodeViewport) {
    val page = state.source
    item {
        Row(Modifier.fillMaxWidth().background(colors.surfaceContainer).heightIn(min = 54.dp)
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = model::openBranches, role = Role.Button,
                onClickLabel = "Choose branch").heightIn(min = 48.dp).padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Branch, null, Modifier.size(18.dp))
                Text(route.branchName ?: "Default branch",
                    Modifier.weight(1f, fill = false).padding(horizontal = 8.dp), style = type.titleSmall)
                Icon(Glyph.Down, null, Modifier.size(15.dp))
            }
            if (page != null) {
                Icon(Glyph.Commit, "Revision", Modifier.size(16.dp), colors.onSurfaceVariant)
                Text(page.revision.take(8), Modifier.padding(horizontal = 6.dp), style = mono, color = colors.onSurfaceVariant)
            }
        }
        DividerLine()
        if (route.path.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (page is SourcePage.Directory) Glyph.Folder else Glyph.File, null, Modifier.size(18.dp), colors.onSurfaceVariant)
                SelectionContainer(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(route.path, style = type.bodyMedium)
                }
                if (page is SourcePage.File && !page.binary) {
                    Text("${page.lines.size}${if (page.nextStart != null) "+" else ""} lines",
                        style = type.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            DividerLine()
        }
    }
    when (page) {
        null -> Unit
        is SourcePage.Directory -> {
            if (page.entries.isEmpty() && !state.loading) item { Empty("Empty directory.") }
            items(page.entries, key = { it.path }) { entry ->
                when (entry.type) {
                    "FILE", "DIRECTORY" -> Entry(if (entry.type == "FILE") Glyph.File else Glyph.Folder, entry.name) {
                        model.openSource(entry)
                    }
                    else -> Empty("${entry.name}  ·  ${entry.type} preview unavailable")
                }
            }
        }
        is SourcePage.File -> {
            if (page.binary) item { Empty("Binary file. Text preview unavailable.") }
            else if (page.lines.isEmpty() && !state.loading) item { Empty("Empty file.") }
            else {
                val digits = (page.lines.lastOrNull()?.number ?: 1).toString().length.coerceAtLeast(2)
                item { Spacer(Modifier.height(8.dp)) }
                items(page.lines, key = { it.number }) { line ->
                    CodeLine(code, route.path, line.text, digits, number = line.number)
                }
            }
        }
    }
}

internal fun LazyListScope.diffContent(state: AppState, code: CodeViewport) {
    val diff = state.diff ?: return
    if (diff.truncated) item {
        Message("Incomplete diff. Bitbucket truncated the response. Open Bitbucket for the remaining changes.")
    }
    if (diff.files.isEmpty()) item { Empty("No file changes.") }
    else item {
        val counts = remember(diff) { diff.files.map { it.counts() } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val label = if (diff.files.size == 1) "1 file changed" else "${diff.files.size} files changed"
            Text(label, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            ChangeCounts(counts.sumOf { it.first }, counts.sumOf { it.second })
        }
        DividerLine()
    }
    diff.files.forEachIndexed { index, file ->
        val path = file.destination ?: file.source.orEmpty()
        val folded = code.folded(index)
        item(key = "file-$index") {
            val counts = remember(file) { file.counts() }
            Column(Modifier.fillMaxWidth().background(colors.surfaceContainer)
                .clickable(onClickLabel = if (folded) "Expand file" else "Collapse file") { code.toggle(index) }
                .padding(horizontal = 14.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (folded) Glyph.Next else Glyph.Down, null, Modifier.size(16.dp), colors.onSurfaceVariant)
                    Text(path, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (!file.binary) ChangeCounts(counts.first, counts.second, compact = true)
                }
                val change = when {
                    file.source == null -> "Added file"
                    file.destination == null -> "Deleted file"
                    file.source != file.destination -> "Renamed from ${file.source}"
                    else -> null
                }
                if (change != null) Text(change, Modifier.padding(start = 26.dp, top = 4.dp),
                    style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            DividerLine()
        }
        if (!folded) {
            if (file.binary) item { Empty("Binary file. Text diff unavailable.") }
            else if (file.hunks.isEmpty()) item { Empty("No textual changes.") }
            file.hunks.forEachIndexed { hunkIndex, hunk ->
                val hunkKey = "hunk-$index-$hunkIndex"
                item(key = hunkKey) {
                    Text("@@ -${hunk.sourceLine},${hunk.sourceSpan} +${hunk.destinationLine},${hunk.destinationSpan} @@",
                        Modifier.fillMaxWidth().background(colors.primaryContainer).padding(horizontal = 14.dp, vertical = 5.dp),
                        style = mono.copy(fontSize = 12.sp), color = colors.onPrimaryContainer)
                }
                val digits = maxOf(hunk.sourceLine + hunk.sourceSpan, hunk.destinationLine + hunk.destinationSpan)
                    .toString().length.coerceAtLeast(2)
                items(hunk.lines.size, key = { "$hunkKey-line-$it" }) { n ->
                    val line = hunk.lines[n]
                    CodeLine(code, path, line.text, digits, line.source, line.destination, line.type)
                }
            }
            item { DividerLine() }
        }
    }
}

private fun FileDiff.counts() = hunks.sumOf { h -> h.lines.count { it.type == "ADDED" } } to
    hunks.sumOf { h -> h.lines.count { it.type == "REMOVED" } }

@Composable
private fun ChangeCounts(added: Int, removed: Int, compact: Boolean = false) {
    val style = mono.copy(fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.SemiBold)
    Text("+$added", style = style, color = colors.green)
    Text("−$removed", Modifier.padding(start = 8.dp), style = style, color = colors.error)
    if (!compact && added + removed > 0) {
        val green = when {
            added == 0 -> 0
            removed == 0 -> 5
            else -> (5f * added / (added + removed)).roundToInt().coerceIn(1, 4)
        }
        Spacer(Modifier.width(10.dp))
        repeat(5) { i ->
            Box(Modifier.padding(start = 2.dp).size(7.dp, 12.dp)
                .background(if (i < green) colors.green else colors.error, RoundedCornerShape(1.dp)))
        }
    }
}
