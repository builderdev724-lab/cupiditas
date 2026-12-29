package com.antirot

import android.content.Intent
import android.speech.tts.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val renderLock = Mutex()

private fun sentences(book: java.io.File, page: Int): List<String> = runCatching {
    PDDocument.load(book).use { d ->
        PDFTextStripper().apply { startPage = page + 1; endPage = page + 1 }.getText(d)
            .replace(Regex("-\\s*\\n"), "").replace(Regex("\\s+"), " ").trim()
            .split(Regex("(?<=[.!?])\\s+")).flatMap { it.chunked(3000) }.filter { it.isNotBlank() }
    }
}.getOrDefault(emptyList())

/** Top bar shared by both readers, with bookmark toggle and bookmark list. */
@Composable
fun ReaderBar(book: Book, here: Int, label: (Int) -> String, onBack: () -> Unit, onJump: (Int) -> Unit, extra: @Composable () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("lib", 0)
    var marks by remember { mutableStateOf(prefs.getStringSet("bm_${book.id}", emptySet())!!.map { it.toInt() }.toSet()) }
    var show by remember { mutableStateOf(false) }
    fun save(m: Set<Int>) { marks = m; prefs.edit().putStringSet("bm_${book.id}", m.map { it.toString() }.toSet()).apply() }
    Row(Modifier.fillMaxWidth().background(Paper).statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onClick = onBack)
        Text(book.title.replace('_', ' '), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink)
        extra()
        val marked = here in marks
        IconBtn(if (marked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, "Bookmark", if (marked) Red else Ink) {
            save(if (marked) marks - here else marks + here)
        }
        IconBtn(Icons.Outlined.Bookmarks, "All bookmarks") { show = true }
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text("Bookmarks") },
        confirmButton = { TextButton({ show = false }) { Text("Close") } },
        text = {
            if (marks.isEmpty()) Text("Tap the bookmark icon to save your place.")
            else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(marks.sorted()) { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ show = false; onJump(m) }, Modifier.weight(1f)) { Text(label(m), Modifier.fillMaxWidth()) }
                        IconBtn(Icons.Outlined.Close, "Remove", Muted) { save(marks - m) }
                    }
                }
            }
        })
}

@Composable
fun Reader(book: Book, onBack: () -> Unit) {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("lib", 0) }
    val scope = rememberCoroutineScope()
    val info = remember {
        runCatching {
            android.os.ParcelFileDescriptor.open(book.pdf(c), android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { r -> r.pageCount to r.openPage(0).use { it.width.toFloat() / it.height } }
            }
        }.getOrNull()
    }
    BackHandler(onBack = onBack)
    if (info == null) { LaunchedEffect(Unit) { Toast.makeText(c, "This PDF can't be opened", Toast.LENGTH_SHORT).show(); onBack() }; return }
    val (count, ratio) = info
    val list = rememberLazyListState(prefs.getInt(book.id, 0).coerceIn(0, count - 1))
    val page by remember {
        derivedStateOf {
            val l = list.layoutInfo
            l.visibleItemsInfo.firstOrNull { it.offset + it.size > l.viewportEndOffset / 3 }?.index ?: list.firstVisibleItemIndex
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var night by remember { mutableStateOf(false) }
    var goTo by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var spoken by remember { mutableStateOf<Pair<Int, List<String>>?>(null) }
    var speakPage by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var rate by remember { mutableFloatStateOf(prefs.getFloat("rate", 1f)) }
    var voice by remember { mutableStateOf(prefs.getString("voice", null)) }
    val tts = remember { TextToSpeech(c, { ready = it == TextToSpeech.SUCCESS }, "com.google.android.tts") }
    fun english() = runCatching {
        tts.voices.filter { it.locale.language == "en" && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenByDescending { it.locale.country == "IN" }.thenBy { it.name })
    }.getOrDefault(emptyList())

    DisposableEffect(Unit) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { done = id }
            @Deprecated("Deprecated in Java") override fun onError(id: String) {}
        })
        onDispose { tts.shutdown() }
    }
    LaunchedEffect(page) { prefs.edit().putInt(book.id, page).putInt("total_${book.id}", count).apply() }
    LaunchedEffect(playing, speakPage) {
        if (!playing) return@LaunchedEffect
        if (spoken?.first != speakPage) {
            spoken = null
            val s = withContext(Dispatchers.IO) { sentences(book.pdf(c), speakPage) }
            index = 0
            if (s.isEmpty()) { playing = false; Toast.makeText(c, "No readable text on page ${speakPage + 1}", Toast.LENGTH_SHORT).show() }
            else spoken = speakPage to s
        }
    }
    LaunchedEffect(playing, ready, spoken, index, rate, voice) {
        tts.stop()
        val s = spoken
        if (playing && ready && s != null && index < s.second.size) {
            (english().find { it.name == voice } ?: english().firstOrNull())?.let { tts.setVoice(it) }
            tts.setSpeechRate(rate)
            tts.speak(s.second[index], TextToSpeech.QUEUE_FLUSH, null, "${s.first}:$index")
        }
    }
    LaunchedEffect(done) {
        val s = spoken ?: return@LaunchedEffect
        if (!playing || done != "${s.first}:$index") return@LaunchedEffect
        if (index < s.second.lastIndex) index++
        else if (s.first < count - 1) { speakPage = s.first + 1; list.animateScrollToItem(speakPage) }
        else playing = false
    }

    Column(Modifier.fillMaxSize().background(if (night) Color(0xFF111111) else Soft)) {
        ReaderBar(book, page, { "Page ${it + 1}" }, onBack, { scope.launch { list.scrollToItem(it) } }) {
            IconBtn(if (night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, "Night mode") { night = !night }
        }
        BoxWithConstraints(Modifier.weight(1f).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.count { it.pressed } > 1) {
                        zoom = (zoom * e.calculateZoom()).coerceIn(1f, 3f)
                        e.changes.forEach { it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }) {
            val screen = maxWidth
            val px = (constraints.maxWidth * 1.6f).toInt().coerceAtMost(1800)
            val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(-1f,0f,0f,0f,255f, 0f,-1f,0f,0f,255f, 0f,0f,-1f,0f,255f, 0f,0f,0f,1f,0f)))
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                LazyColumn(Modifier.width(screen * zoom).fillMaxHeight(), list, contentPadding = PaddingValues(8.dp)) {
                    items(count) { i ->
                        val img by produceState<ImageBitmap?>(null, i) {
                            value = withContext(Dispatchers.IO) { renderLock.withLock { runCatching { renderPage(book.pdf(c), i, px).asImageBitmap() }.getOrNull() } }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val b = img
                            if (b != null) Image(b, "Page ${i + 1}", Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                                colorFilter = if (night) invert else null)
                            else Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Paper))
                            Text("${i + 1}", Modifier.padding(vertical = 10.dp), fontSize = 12.sp, color = Muted)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Paper).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            val s = spoken
            if (playing) {
                Text(s?.second?.getOrNull(index) ?: "Preparing…", fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = Ink)
                Row {
                    TextButton({ rate = if (rate >= 1.5f) 0.8f else (Math.round(rate * 10) + 1) / 10f; prefs.edit().putFloat("rate", rate).apply() }) { Text("Speed ${rate}×") }
                    TextButton({ voices = true }) { Text("Change voice") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ goTo = true }) { Text("${page + 1} / $count") }
                Slider(page.toFloat(), { scope.launch { list.scrollToItem(it.toInt()) } }, Modifier.weight(1f).padding(horizontal = 8.dp),
                    valueRange = 0f..(count - 1).coerceAtLeast(1).toFloat())
                IconBtn(if (playing) Icons.Outlined.PauseCircle else Icons.Outlined.Headphones, "Listen") {
                    if (!playing) { speakPage = page; if (spoken?.first != page) { spoken = null; index = 0 } }
                    playing = !playing
                }
            }
        }
    }
    if (goTo) {
        var text by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { goTo = false }, title = { Text("Go to page") },
            text = { OutlinedTextField(text, { text = it.filter(Char::isDigit) }, singleLine = true, placeholder = { Text("1 – $count") }) },
            confirmButton = { TextButton({ text.toIntOrNull()?.let { scope.launch { list.scrollToItem((it - 1).coerceIn(0, count - 1)) } }; goTo = false }) { Text("Go") } })
    }
    if (voices) AlertDialog(onDismissRequest = { voices = false }, title = { Text("Voice") },
        confirmButton = { TextButton({ runCatching { c.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }; voices = false }) { Text("Download voices") } },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(english()) { i, v ->
                    TextButton({ voice = v.name; prefs.edit().putString("voice", v.name).apply(); voices = false }) {
                        Text("${v.locale.displayCountry} · Voice ${i + 1}" + if (v.isNetworkConnectionRequired) " · online" else "")
                    }
                }
            }
        })
}
