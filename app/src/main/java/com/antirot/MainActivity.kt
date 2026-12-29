package com.antirot

import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.*

val Red = Color(0xFFC90702)
val Paper = Color(0xFFF8F5F0)
val Ink = Color(0xFF161412)

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        PDFBoxResourceLoader.init(applicationContext)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Ink, background = Paper, surface = Paper)) {
                var open by remember { mutableStateOf<Book?>(null) }
                var tab by remember { mutableIntStateOf(0) }
                AnimatedContent(open, label = "screen", transitionSpec = {
                    val dir = if (targetState != null) 1 else -1
                    (slideInVertically(tween(420)) { dir * it / 8 } + fadeIn(tween(420))) togetherWith fadeOut(tween(200))
                }) { book ->
                    when {
                        book == null -> Shell(tab, { tab = it }) {
                            getSharedPreferences("lib", 0).edit().putString("last", it.id).apply()
                            open = it
                        }
                        book.md -> MarkdownReader(book) { open = null }
                        else -> Reader(book) { open = null }
                    }
                }
            }
        }
    }
}

@Composable
fun Shell(tab: Int, onTab: (Int) -> Unit, onOpen: (Book) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var books by remember { mutableStateOf(loadBooks(c)) }
    var shelves by remember { mutableStateOf(loadShelves(c)) }
    var filter by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Book?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val shelf = if (filter == "All") "Unsorted" else filter
            val b = withContext(Dispatchers.IO) { importBook(c, uri, shelf) }
            if (b == null) Toast.makeText(c, "Couldn't open that file", Toast.LENGTH_SHORT).show()
            else {
                books = loadBooks(c) + b; saveBooks(c, books)
                onTab(if (b.md) 2 else 1)
            }
        }
    }
    val addPdf = { picker.launch(arrayOf("application/pdf")) }
    val addMd = { picker.launch(arrayOf("text/markdown", "text/x-markdown", "text/plain", "application/octet-stream")) }

    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()) {
        AnimatedContent(tab, Modifier.weight(1f), label = "tab", transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }) { t ->
            val shown = books.filter {
                (t == 0 || it.md == (t == 2)) && (t == 0 || filter == "All" || it.shelf == filter) &&
                    (t == 0 || it.title.contains(query, true))
            }.reversed()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    val hour = java.time.LocalTime.now().hour
                    val greeting = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(listOf(greeting, "My favourite", "My written")[t], fontSize = 13.sp, color = Color.Gray)
                        Text(listOf("cupiditas", "Library", "Markdown")[t], fontFamily = FontFamily.Serif, fontSize = 44.sp, color = Ink)
                    }
                }
                if (t == 0) {
                    val lastId = c.getSharedPreferences("lib", 0).getString("last", null)
                    books.find { it.id == lastId }?.let { b ->
                        item { Heading("Continue reading") }
                        item { BookRow(b, true, { onOpen(b) }, { editing = b }) }
                    }
                    if (books.isNotEmpty()) item { Heading("Your books") }
                } else {
                    item {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("Search titles") }, shape = CircleShape)
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf("All") + shelves) { FilterChip(filter == it, { filter = it }, { Text(it) }, shape = CircleShape) }
                        }
                    }
                }
                items(shown, key = { it.id }) { b -> BookRow(b, false, { onOpen(b) }, { editing = b }) }
                if (shown.isEmpty()) item {
                    Text("Nothing here yet. Add a book to begin.", Modifier.padding(vertical = 24.dp), color = Color.Gray)
                }
                item {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                        if (t != 2) Button(addPdf, Modifier.height(52.dp)) { Text("Add PDF") }
                        if (t != 1) Button(addMd, Modifier.height(52.dp)) { Text("Add Markdown") }
                    }
                }
            }
        }
        NavigationBar(containerColor = Paper) {
            listOf("⌂" to "Home", "▤" to "Library", "✎" to "Markdown").forEachIndexed { i, (icon, label) ->
                NavigationBarItem(tab == i, { filter = "All"; query = ""; onTab(i) }, { Text(icon, fontSize = 20.sp) }, label = { Text(label) })
            }
        }
    }

    editing?.let { b ->
        var fresh by remember(b.id) { mutableStateOf("") }
        fun move(shelf: String) {
            books = books.map { if (it.id == b.id) it.copy(shelf = shelf) else it }; saveBooks(c, books); editing = null
        }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Put in category") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    shelves.forEach { s -> TextButton({ move(s) }) { Text(if (s == b.shelf) "✓ $s" else s) } }
                    OutlinedTextField(fresh, { fresh = it.replace("\n", "") }, singleLine = true, placeholder = { Text("New category") })
                }
            },
            confirmButton = { TextButton({
                val name = fresh.trim()
                if (name.isNotEmpty() && name != "All") {
                    if (name !in shelves) { shelves = shelves + name; saveShelves(c, shelves) }
                    move(name)
                }
            }) { Text("Create") } },
            dismissButton = { TextButton({
                books = books - b; saveBooks(c, books); b.pdf(c).delete(); b.cover(c).delete(); b.text(c).delete(); editing = null
            }) { Text("Remove book", color = Red) } })
    }
}

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Ink)

@Composable
fun BookRow(b: Book, big: Boolean, onOpen: () -> Unit, onEdit: () -> Unit) {
    val c = LocalContext.current
    val done = progress(c, b)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).clickable(onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (big) 96.dp else 56.dp, if (big) 148.dp else 92.dp).clipToBounds()) { Cover(b, onOpen, onEdit) }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(b.title, fontFamily = FontFamily.Serif, fontSize = if (big) 20.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
            Text("${b.shelf} · ${(done * 100).toInt()}% read", fontSize = 12.sp, color = Color.Gray)
            LinearProgressIndicator(progress = { done }, Modifier.fillMaxWidth(), color = Red)
        }
        TextButton(onEdit) { Text("⋮", fontSize = 20.sp, color = Ink) }
    }
}

@Composable
fun Cover(b: Book, onClick: () -> Unit, onHold: () -> Unit) {
    val c = LocalContext.current
    val img = remember(b.id) { BitmapFactory.decodeFile(b.cover(c).path)?.asImageBitmap() }
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.5f), label = "press")
    Column(Modifier.fillMaxSize().scale(scale).pointerInput(b) {
        detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false },
            onTap = { onClick() }, onLongPress = { onHold() })
    }) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.7f).shadow(8.dp, RoundedCornerShape(4.dp)).background(Color.White)) {
            if (img != null) Image(img, b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(if (b.md) "MD" else "PDF", Modifier.align(Alignment.Center), fontFamily = FontFamily.Serif, fontSize = 24.sp, color = Red)
        }
    }
}
