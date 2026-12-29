package com.antirot

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val renderLock = Mutex()

/** Top bar shared by both readers, with bookmark toggle and bookmark list. */
@Composable
fun ReaderBar(book: Book, here: Int, label: (Int) -> String, onBack: () -> Unit, onJump: (Int) -> Unit, extra: @Composable () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("lib", 0)
    var marks by remember { mutableStateOf(prefs.getStringSet("bm_${book.id}", emptySet())!!.map { it.toInt() }.toSet()) }
    var show by remember { mutableStateOf(false) }
    fun save(m: Set<Int>) { marks = m; prefs.edit().putStringSet("bm_${book.id}", m.map { it.toString() }.toSet()).apply() }
    Surface(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), shape = CircleShape, color = Paper, shadowElevation = 10.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Text(pretty(book.title), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink)
        extra()
        val marked = here in marks
        IconBtn(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, "Bookmark", if (marked) Red else Ink) {
            save(if (marked) marks - here else marks + here)
        }
        IconBtn(Icons.Rounded.Bookmarks, "All bookmarks") { show = true }
    }
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text("Bookmarks") },
        confirmButton = { TextButton({ show = false }) { Text("Close") } },
        text = {
            if (marks.isEmpty()) Text("Tap the bookmark icon to save your place.")
            else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(marks.sorted()) { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ show = false; onJump(m) }, Modifier.weight(1f)) { Text(label(m), Modifier.fillMaxWidth()) }
                        IconBtn(Icons.Rounded.Close, "Remove", Muted) { save(marks - m) }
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
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var sharp by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var night by remember { mutableStateOf(false) }
    var goTo by remember { mutableStateOf(false) }
    LaunchedEffect(page) { prefs.edit().putInt(book.id, page).putInt("total_${book.id}", count).apply() }

    // Zoom to [target] keeping the point under the fingers still.
    fun zoomTo(target: Float, at: androidx.compose.ui.geometry.Offset, width: Int) {
        val next = target.coerceIn(1f, 4f)
        panX = ((panX + at.x) * (next / scale) - at.x).coerceIn(0f, width * (next - 1f))
        list.dispatchRawDelta(at.y / scale - at.y / next)
        scale = next
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(if (night) Color.Black else Soft)) {
        val full = maxHeight
        val px = (constraints.maxWidth * if (sharp) 2.4f else 1.3f).toInt().coerceAtMost(2400)
        val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(-1f,0f,0f,0f,255f, 0f,-1f,0f,0f,255f, 0f,0f,-1f,0f,255f, 0f,0f,0f,1f,0f)))
        Box(Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { chrome = !chrome }, onDoubleTap = { at ->
                    val end = if (scale > 1.2f) 1f else 2.5f
                    scope.launch {
                        animate(scale, end) { v, _ -> zoomTo(v, at, size.width) }
                        sharp = end > 1.4f
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.changes.count { it.pressed } > 1) {
                            val pan = e.calculatePan()
                            zoomTo(scale * e.calculateZoom(), e.calculateCentroid(useCurrent = false), size.width)
                            panX = (panX - pan.x).coerceIn(0f, size.width * (scale - 1f))
                            list.dispatchRawDelta(-pan.y / scale)
                            e.changes.forEach { it.consume() }
                        } else e.changes.firstOrNull()?.let {
                            // positions here are screen pixels; vertical scrolling stays with the list
                            panX = (panX - it.positionChange().x).coerceIn(0f, size.width * (scale - 1f))
                        }
                    } while (e.changes.any { it.pressed })
                    sharp = scale > 1.4f
                }
            }) {
            LazyColumn(Modifier.fillMaxWidth().height(full / scale).graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = -panX; transformOrigin = TransformOrigin(0f, 0f)
            }, list, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 96.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(count) { i ->
                    val img by produceState<ImageBitmap?>(null, i, px) {
                        withContext(Dispatchers.IO) { renderLock.withLock { runCatching { renderPage(book.pdf(c), i, px).asImageBitmap() }.getOrNull() } }
                            ?.let { value = it }
                    }
                    val b = img
                    if (b != null) Image(b, "Page ${i + 1}", Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                        colorFilter = if (night) invert else null)
                    else Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(if (night) Color.Black else Paper))
                }
            }
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            ReaderBar(book, page, { "Page ${it + 1}" }, onBack, { scope.launch { list.scrollToItem(it) } }) {
                IconBtn(if (night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, "Night mode") { night = !night }
            }
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            Surface(Modifier.navigationBarsPadding().padding(12.dp), shape = CircleShape, color = Paper, shadowElevation = 12.dp) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ goTo = true }) { Text("${page + 1} of $count") }
                    Scrubber(if (count > 1) page / (count - 1f) else 0f, Modifier.weight(1f).padding(start = 8.dp, end = 16.dp)) {
                        scope.launch { list.scrollToItem((it * (count - 1)).toInt()) }
                    }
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
}

/** Thin page slider with a small round thumb. */
@Composable
private fun Scrubber(value: Float, modifier: Modifier, onSeek: (Float) -> Unit) {
    fun PointerInputScope.seek(x: Float) = onSeek((x / size.width).coerceIn(0f, 1f))
    androidx.compose.foundation.Canvas(modifier.height(44.dp)
        .pointerInput(Unit) { detectTapGestures { seek(it.x) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> seek(change.position.x) } }) {
        val x = size.width * value
        val h = 4.dp.toPx()
        drawLine(Color(0x1F000000), Offset(0f, center.y), Offset(size.width, center.y), h, StrokeCap.Round)
        drawLine(Red, Offset(0f, center.y), Offset(x, center.y), h, StrokeCap.Round)
        drawCircle(Red, 8.dp.toPx(), Offset(x, center.y))
    }
}
