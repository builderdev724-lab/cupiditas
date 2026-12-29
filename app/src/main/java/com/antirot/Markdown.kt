package com.antirot

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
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
    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween) {
            TextButton(onBack) { Text("←", fontSize = 24.sp) }
            TextButton({ size = if (size >= 26) 15 else size + 2; prefs.edit().putInt("size", size).apply() }) { Text("Aa", fontSize = 18.sp) }
        }
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(list) { (kind, text) ->
                when (kind) {
                    'r' -> HorizontalDivider()
                    'c' -> Text(text, Modifier.fillMaxWidth().background(Color.White).padding(12.dp), fontFamily = FontFamily.Monospace, fontSize = (size - 4).sp, color = Ink)
                    '1', '2' -> Text(inline(text), fontFamily = FontFamily.Serif, fontSize = (size + if (kind == '1') 14 else 6).sp, lineHeight = (size + 22).sp, color = Ink)
                    else -> Text(inline(text), Modifier.padding(start = if (kind == 'q') 16.dp else 0.dp),
                        fontStyle = if (kind == 'q') FontStyle.Italic else FontStyle.Normal,
                        fontSize = size.sp, lineHeight = (size * 1.6f).sp, color = Ink)
                }
            }
        }
    }
}
