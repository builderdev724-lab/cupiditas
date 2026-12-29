package com.antirot

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val lock = Mutex()

private fun pageText(doc: PDDocument, page: Int): String {
    val s = PDFTextStripper().apply { startPage = page + 1; endPage = page + 1; paragraphStart = "\u0001" }
    return s.getText(doc).split('\u0001')
        .map { it.replace(Regex("-\\s*\\n"), "").replace(Regex("\\s+"), " ").trim() }
        .filter { it.isNotEmpty() }.joinToString("\n\n")
}

@Composable
fun Reader(book: Book, onBack: () -> Unit) {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("lib", 0) }
    var doc by remember { mutableStateOf<PDDocument?>(null) }
    var failed by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    LaunchedEffect(book.id) {
        doc = withContext(Dispatchers.IO) { runCatching { PDDocument.load(book.pdf(c)) }.getOrNull() }
        failed = doc == null
    }
    DisposableEffect(doc) { val d = doc; onDispose { if (d != null) CoroutineScope(Dispatchers.IO).launch { lock.withLock { d.close() } } } }
    val d = doc
    if (d == null) {
        Box(Modifier.fillMaxSize().background(Paper), Alignment.Center) {
            if (failed) Text("This PDF can't be read") else CircularProgressIndicator()
        }
        return
    }
    val count = remember(d) { d.numberOfPages }
    LaunchedEffect(count) { prefs.edit().putInt("total_${book.id}", count).apply() }
    val pager = rememberPagerState(prefs.getInt(book.id, 0).coerceIn(0, count - 1)) { count }
    var size by remember { mutableIntStateOf(prefs.getInt("size", 18)) }
    var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
    var listening by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var finished by remember { mutableIntStateOf(0) }
    val bg by animateColorAsState(listOf(Paper, Color(0xFFF1E4C9), Color(0xFF151413))[theme], label = "bg")
    val fg by animateColorAsState(if (theme == 2) Color(0xFFE8E4DD) else Ink, label = "fg")
    val tts = remember { TextToSpeech(c) { ready = it == TextToSpeech.SUCCESS } }

    DisposableEffect(Unit) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { if (id.endsWith("last")) finished++ }
            @Deprecated("Deprecated in Java") override fun onError(id: String) {}
        })
        onDispose { tts.shutdown() }
    }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    LaunchedEffect(pager.settledPage) { prefs.edit().putInt(book.id, pager.settledPage).apply() }
    LaunchedEffect(listening, ready, pager.settledPage) {
        tts.stop()
        if (listening && ready) {
            val text = withContext(Dispatchers.IO) { lock.withLock { pageText(d, pager.settledPage) } }
            val parts = text.ifBlank { "This page has no readable text." }.chunked(3000)
            parts.forEachIndexed { i, t ->
                tts.speak(t, TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) "$i-last" else "$i")
            }
        }
    }
    LaunchedEffect(finished) {
        if (finished > 0 && listening) {
            if (pager.currentPage < count - 1) pager.animateScrollToPage(pager.currentPage + 1) else listening = false
        }
    }

    Column(Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text("←", fontSize = 24.sp, color = fg) }
            Text(book.title, Modifier.weight(1f), color = fg, maxLines = 1, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
            Text("${pager.currentPage + 1}/$count", Modifier.padding(end = 12.dp), color = fg, fontSize = 13.sp)
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            val text by produceState<String?>(null, page) {
                value = withContext(Dispatchers.IO) { lock.withLock { runCatching { pageText(d, page) }.getOrDefault("") } }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 12.dp)) {
                val t = text
                if (t != null && t.isBlank()) {
                    // Scanned or picture-only page: show it as it looks
                    val img by produceState<ImageBitmap?>(null, page) {
                        value = withContext(Dispatchers.IO) { lock.withLock { runCatching { renderPage(book.pdf(c), page, 1080).asImageBitmap() }.getOrNull() } }
                    }
                    img?.let { Image(it, "Page ${page + 1}", Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth) }
                } else if (t != null) {
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontFamily = FontFamily.Serif, fontSize = (size * 2.2f).sp, color = Red)) { append(t.take(1)) }
                        append(t.drop(1))
                    }, color = fg, fontSize = size.sp, lineHeight = (size * 1.65f).sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            Pill { Text("%d:%02d".format(seconds / 60, seconds % 60), color = Color.White) }
            val x by animateDpAsState(if (listening) 72.dp else 0.dp, label = "mode")
            Box(Modifier.clip(CircleShape).background(Color.Black).padding(4.dp)) {
                Box(Modifier.offset(x = x).size(72.dp, 40.dp).background(Color.White, CircleShape))
                Row {
                    listOf("Read", "Listen").forEachIndexed { i, label ->
                        val on = listening == (i == 1)
                        Box(Modifier.size(72.dp, 40.dp).clip(CircleShape).clickable { listening = i == 1 }, Alignment.Center) {
                            Text(label, color = if (on) Color.Black else Color.White)
                        }
                    }
                }
            }
            Pill({ theme = (theme + 1) % 3; prefs.edit().putInt("theme", theme).apply() }) { Text("☀", color = Color.White, fontSize = 20.sp) }
            Pill({ size = if (size >= 26) 15 else size + 2; prefs.edit().putInt("size", size).apply() }) { Text("Aa", color = Color.White) }
        }
    }
}

@Composable
private fun Pill(onClick: () -> Unit = {}, content: @Composable () -> Unit) =
    Box(Modifier.height(48.dp).widthIn(min = 48.dp).clip(CircleShape).background(Color.Black)
        .clickable(onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) { content() }
