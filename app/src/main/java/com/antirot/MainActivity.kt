package com.antirot

import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.*

val Red = Color(0xFFC90702)
val Paper = Color.White
val Ink = Color(0xFF37352F)
val Muted = Color(0xFF8B8983)
val Soft = Color(0xFFF4F3F1)

@OptIn(ExperimentalTextApi::class)
private val Playfair = FontFamily(listOf(400, 500, 600, 700).flatMap { w ->
    listOf(R.font.playfair to FontStyle.Normal, R.font.playfair_italic to FontStyle.Italic).map { (res, st) ->
        Font(res, FontWeight(w), st, variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    }
})

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        val bar = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        super.onCreate(s)
        PDFBoxResourceLoader.init(applicationContext)
        setContent {
            val t = Typography()
            MaterialTheme(
                colorScheme = lightColorScheme(primary = Ink, background = Paper, surface = Paper, surfaceContainerHigh = Paper,
                    secondaryContainer = Soft, onSurface = Ink),
                typography = Typography(bodyLarge = t.bodyLarge.copy(fontFamily = Playfair, letterSpacing = 0.sp),
                    bodyMedium = t.bodyMedium.copy(fontFamily = Playfair), bodySmall = t.bodySmall.copy(fontFamily = Playfair),
                    titleMedium = t.titleMedium.copy(fontFamily = Playfair), labelLarge = t.labelLarge.copy(fontFamily = Playfair),
                    labelMedium = t.labelMedium.copy(fontFamily = Playfair), headlineSmall = t.headlineSmall.copy(fontFamily = Playfair))
            ) {
                var open by remember { mutableStateOf<Book?>(null) }
                var tab by remember { mutableIntStateOf(0) }
                LaunchedEffect(Unit) {
                    val uri = intent?.data
                    if (s == null && uri != null) {
                        val b = withContext(Dispatchers.IO) { importBook(applicationContext, uri, "Unsorted") }
                        if (b == null) Toast.makeText(applicationContext, "Couldn't open that file", Toast.LENGTH_SHORT).show()
                        else {
                            saveBooks(applicationContext, loadBooks(applicationContext) + b)
                            getSharedPreferences("lib", 0).edit().putString("last", b.id).apply()
                            open = b
                        }
                    }
                }
                AnimatedContent(open, label = "screen", transitionSpec = {
                    fadeIn(tween(300)) + scaleIn(tween(300), 0.96f) togetherWith fadeOut(tween(150))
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
fun IconBtn(icon: ImageVector, label: String, tint: Color = Ink, onClick: () -> Unit) =
    IconButton(onClick) { Icon(icon, label, tint = tint) }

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
            val b = withContext(Dispatchers.IO) { importBook(c, uri, if (filter == "All") "Unsorted" else filter) }
            if (b == null) Toast.makeText(c, "Couldn't open that file", Toast.LENGTH_SHORT).show()
            else { books = loadBooks(c) + b; saveBooks(c, books) }
        }
    }
    fun add() = picker.launch(if (tab == 2) arrayOf("text/markdown", "text/x-markdown", "text/plain", "application/octet-stream") else arrayOf("application/pdf"))

    Box(Modifier.fillMaxSize().background(Paper)) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val hour = java.time.LocalTime.now().hour
        val hello = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (tab == 0) "cupiditas" else "Your collection", fontSize = 13.sp, color = Muted)
                Text(listOf(hello, "Library", "Documents")[tab], fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink)
            }
            Surface({ add() }, Modifier.padding(end = 12.dp).size(48.dp), shape = CircleShape, color = Paper, shadowElevation = 8.dp) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, "Add", tint = Ink) }
            }
        }
        val pdfs = books.filter { !it.md }.reversed()
        val docs = books.filter { it.md }.reversed()
        fun List<Book>.filtered() = this.filter { (filter == "All" || it.shelf == filter) && it.title.contains(query, true) }
        LazyColumn(Modifier.weight(1f).drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(listOf(Paper, Color.Transparent), endY = 20.dp.toPx()), size = size.copy(height = 20.dp.toPx()))
        }, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (tab != 0) {
                item {
                    TextField(query, { query = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) }, placeholder = { Text("Search", color = Muted) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Soft, unfocusedContainerColor = Soft,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                }
                item {
                    LazyRow(Modifier.bleed(), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("All") + shelves) {
                            val on = filter == it
                            Text(it, Modifier.clip(CircleShape).background(if (on) Ink else Soft).clickable { filter = it }
                                .padding(horizontal = 18.dp, vertical = 9.dp), fontSize = 13.sp, color = if (on) Paper else Ink)
                        }
                    }
                }
            }
            if (tab == 0) {
                val last = books.find { it.id == c.getSharedPreferences("lib", 0).getString("last", null) }
                if (last != null) {
                    item { Heading("Continue reading") }
                    item { BookRow(last, { onOpen(last) }, { editing = last }) }
                }
                if (pdfs.isNotEmpty()) {
                    item { Heading("Recently added") }
                    item {
                        LazyRow(Modifier.bleed(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(pdfs.take(10), key = { it.id }) { Tile(it, Modifier.width(112.dp), { onOpen(it) }, { editing = it }) }
                        }
                    }
                }
                val others = docs.filter { it.id != last?.id }.take(4)
                if (others.isNotEmpty()) item { Heading("Documents") }
                items(others, key = { it.id }) { BookRow(it, { onOpen(it) }, { editing = it }) }
            }
            if (tab == 1) items(pdfs.filtered().chunked(3)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { Tile(it, Modifier.weight(1f), { onOpen(it) }, { editing = it }) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (tab == 2) items(docs.filtered(), key = { it.id }) { BookRow(it, { onOpen(it) }, { editing = it }) }
            if ((tab == 0 && books.isEmpty()) || (tab == 1 && pdfs.filtered().isEmpty()) || (tab == 2 && docs.filtered().isEmpty()))
                item {
                    val narrowed = query.isNotEmpty() || filter != "All"
                    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (narrowed) Icons.Rounded.Search else Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(40.dp), tint = Muted)
                        Text(if (narrowed) "Nothing here yet" else "Your shelf is empty", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                        Text(if (narrowed) "Try another search or category." else if (tab == 2) "Add a Markdown file to start reading." else "Add a PDF from your downloads.",
                            fontSize = 14.sp, color = Muted, textAlign = TextAlign.Center)
                        if (!narrowed) Button({ add() }, colors = ButtonDefaults.buttonColors(containerColor = Ink)) { Text("Add file") }
                    }
                }
        }
    }
        Surface(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
            shape = CircleShape, color = Paper.copy(alpha = 0.97f), shadowElevation = 8.dp) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(Icons.Rounded.Home to "Home", Icons.AutoMirrored.Rounded.MenuBook to "Library", Icons.Rounded.Description to "Documents")
                    .forEachIndexed { i, (icon, label) ->
                        Row(Modifier.clip(CircleShape).background(if (tab == i) Soft else Paper)
                            .clickable { filter = "All"; query = ""; onTab(i) }.animateContentSize().padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, label, tint = if (tab == i) Red else Muted)
                            if (tab == i) Text(label, Modifier.padding(start = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                        }
                    }
            }
        }
    }

    editing?.let { b ->
        var fresh by remember(b.id) { mutableStateOf("") }
        fun move(shelf: String) {
            books = books.map { if (it.id == b.id) it.copy(shelf = shelf) else it }; saveBooks(c, books); editing = null
        }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Category") },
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
            }) { Text("Remove file", color = Red) } })
    }
}

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Muted)

@Composable
fun Cover(b: Book, modifier: Modifier) {
    val c = LocalContext.current
    val img = remember(b.id) { BitmapFactory.decodeFile(b.cover(c).path)?.asImageBitmap() }
    val shape = RoundedCornerShape(6.dp)
    Box(modifier.aspectRatio(0.7f).shadow(6.dp, shape).clip(shape).background(Soft).border(1.dp, Color(0x14000000), shape), Alignment.Center) {
        if (img != null) Image(img, b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(pretty(b.title).take(1).uppercase(), fontSize = 24.sp, fontStyle = FontStyle.Italic, color = Red)
    }
}

@Composable
fun Bar(value: Float) = Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x14000000))) {
    Box(Modifier.fillMaxWidth(value).fillMaxHeight().background(Red))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(b: Book, modifier: Modifier, onOpen: () -> Unit, onEdit: () -> Unit) {
    Column(modifier.combinedClickable(onClick = onOpen, onLongClick = onEdit), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(b, Modifier.fillMaxWidth())
        val done = progress(LocalContext.current, b)
        if (done >= 0.01f) Bar(done) else Spacer(Modifier.height(3.dp))
        Text(pretty(b.title), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
    }
}

@Composable
fun BookRow(b: Book, onOpen: () -> Unit, onEdit: () -> Unit) {
    val done = progress(LocalContext.current, b)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Soft)
        .clickable(onClick = onOpen).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(b, Modifier.width(48.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(pretty(b.title), fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
            Text("${b.shelf} · " + if (done >= 0.01f) "${(done * 100).toInt()}% read" else "Not started", fontSize = 12.sp, color = Muted)
            if (done >= 0.01f) Bar(done)
        }
        IconBtn(Icons.Rounded.MoreVert, "Options", Muted, onEdit)
    }
}

/** Names that came from file names, made readable. */
fun pretty(t: String) = t.replace('_', ' ').let { if (' ' in it) it else it.replace('-', ' ') }

/** Lets a row scroll to the screen edges despite the list's side padding. */
private fun Modifier.bleed() = layout { measurable, limits ->
    val pad = 24.dp.roundToPx()
    val w = limits.maxWidth + pad * 2
    val p = measurable.measure(limits.copy(minWidth = w, maxWidth = w))
    layout(limits.maxWidth, p.height) { p.place(-pad, 0) }
}
