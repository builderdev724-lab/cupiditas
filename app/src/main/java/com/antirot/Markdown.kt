package com.antirot

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

private fun blocks(src: String): List<Pair<Char, String>> {
    val out = mutableListOf<Pair<Char, String>>()
    val para = StringBuilder()
    var code: StringBuilder? = null
    fun flush() { if (para.isNotEmpty()) out.add('p' to para.toString().trim()); para.clear() }
    for (line in src.lines()) {
        val t = line.trim()
        val block = code
        if (t.startsWith("```")) {
            flush()
            code = if (block == null) StringBuilder() else { out.add('c' to block.toString().trimEnd()); null }
        } else if (block != null) block.appendLine(line)
        else if (t.isEmpty()) flush()
        else if (t.startsWith("#")) { flush(); out.add((if (t.startsWith("##")) '2' else '1') to t.trimStart('#').trim()) }
        else if (t.startsWith("|")) {
            flush()
            if (!t.all { it in "|-: " }) {
                if (out.lastOrNull()?.first == 't') out[out.lastIndex] = 't' to out.last().second + "\n" + t else out.add('t' to t)
            }
        }
        else if (t.startsWith("- [")) { flush(); out.add('l' to (if (t.startsWith("- [ ]")) "☐  " else "☑  ") + t.substringAfter(']').trim()) }
        else if (t.startsWith("- ") || t.startsWith("* ")) { flush(); out.add('l' to "•  " + t.drop(2)) }
        else if (t.matches(Regex("\\d+\\. .*"))) { flush(); out.add('l' to t) }
        else if (t.startsWith(">")) { flush(); out.add('q' to t.drop(1).trim()) }
        else if (t == "---" || t == "***") { flush(); out.add('r' to "") }
        else para.append(t).append(' ')
    }
    flush()
    code?.let { out.add('c' to it.toString()) }
    return out
}

private fun inline(s: String) = buildAnnotatedString {
    var last = 0
    Regex("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|`(.+?)`|\\[(.+?)\\]\\((.+?)\\)").findAll(s).forEach { m ->
        append(s.substring(last, m.range.first))
        val (bold, italic, code, link) = m.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = Red, background = Soft)) { append(code) }
            else -> append(link)
        }
        last = m.range.last + 1
    }
    append(s.substring(last))
}

@Composable
fun MarkdownReader(book: Book, onBack: () -> Unit) {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("lib", 0) }
    val list = remember(book.id) { blocks(runCatching { book.text(c).readText() }.getOrDefault("This file can't be read.")) }
    val state = rememberLazyListState(prefs.getInt(book.id, 0))
    var size by remember { mutableIntStateOf(prefs.getInt("size", 18)) }
    BackHandler(onBack = onBack)
    LaunchedEffect(state) {
        snapshotFlow {
            if (!state.canScrollForward && state.layoutInfo.totalItemsCount > 0) list.lastIndex else state.firstVisibleItemIndex
        }.collect { prefs.edit().putInt(book.id, it).putInt("total_${book.id}", list.size).apply() }
    }
    Column(Modifier.fillMaxSize().background(Paper).navigationBarsPadding()) {
        val scope = rememberCoroutineScope()
        val here by remember { derivedStateOf { state.firstVisibleItemIndex } }
        ReaderBar(book, here, { i -> list.getOrNull(i)?.second?.take(40) ?: "Section" }, onBack, { scope.launch { state.scrollToItem(it) } }) {
            IconBtn(Icons.Outlined.FormatSize, "Text size") { size = if (size >= 24) 14 else size + 2; prefs.edit().putInt("size", size).apply() }
        }
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(list) { (kind, text) ->
                when (kind) {
                    'r' -> HorizontalDivider(color = Soft)
                    't' -> Column(Modifier.horizontalScroll(rememberScrollState())) {
                        text.split("\n").forEachIndexed { r, row ->
                            Row(Modifier.height(IntrinsicSize.Min)) {
                                row.trim().trim('|').split('|').forEach { cell ->
                                    Text(inline(cell.trim()), Modifier.width(160.dp).fillMaxHeight().background(if (r == 0) Soft else Paper)
                                        .border(0.5.dp, Color(0xFFE3E2DE)).padding(10.dp), fontSize = (size - 4).sp, lineHeight = size.sp,
                                        fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal, color = Ink)
                                }
                            }
                        }
                    }
                    'c' -> Text(text, Modifier.fillMaxWidth().background(Soft, RoundedCornerShape(8.dp)).padding(14.dp), fontFamily = FontFamily.Monospace, fontSize = (size - 4).sp, color = Ink)
                    '1', '2' -> Text(inline(text), fontWeight = FontWeight.Bold, fontSize = (size + if (kind == '1') 14 else 6).sp, lineHeight = (size + 22).sp, color = Ink)
                    else -> Text(inline(text), if (kind == 'q') Modifier.drawBehind { drawRect(Ink, size = Size(3.dp.toPx(), this.size.height)) }.padding(start = 16.dp) else Modifier,
                                                fontSize = size.sp, lineHeight = (size * 1.6f).sp, color = Ink)
                }
            }
        }
    }
}
