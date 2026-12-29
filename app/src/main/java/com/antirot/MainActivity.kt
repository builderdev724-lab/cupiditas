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
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
private val Inter = FontFamily(listOf(400, 500, 600, 700).map {
    Font(R.font.inter, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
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
                typography = Typography(bodyLarge = t.bodyLarge.copy(fontFamily = Inter, letterSpacing = 0.sp),
                    bodyMedium = t.bodyMedium.copy(fontFamily = Inter), labelLarge = t.labelLarge.copy(fontFamily = Inter),
                    labelMedium = t.labelMedium.copy(fontFamily = Inter), headlineSmall = t.headlineSmall.copy(fontFamily = Inter))
            ) {
                var open by remember { mutableStateOf<Book?>(null) }
                var tab by remember { mutableIntStateOf(0) }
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

    Column(Modifier.fillMaxSize().background(Paper).statusBarsPadding()) {
        val hour = java.time.LocalTime.now().hour
        val hello = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (tab == 0) "cupiditas" else "Your collection", fontSize = 13.sp, color = Muted)
                Text(listOf(hello, "Library", "Documents")[tab], fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink)
            }
            IconBtn(Icons.Outlined.Add, "Add") { add() }
        }
        val pdfs = books.filter { !it.md }.reversed()
        val docs = books.filter { it.md }.reversed()
        fun List<Book>.filtered() = this.filter { (filter == "All" || it.shelf == filter) && it.title.contains(query, true) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (tab != 0) {
                item {
                    TextField(query, { query = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) }, placeholder = { Text("Search", color = Muted) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Soft, unfocusedContainerColor = Soft,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("All") + shelves) { FilterChip(filter == it, { filter = it }, { Text(it) }) }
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
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(pdfs.take(10), key = { it.id }) { Tile(it, Modifier.width(112.dp), { onOpen(it) }, { editing = it }) }
                        }
                    }
                }
                if (docs.isNotEmpty()) item { Heading("Documents") }
                items(docs.take(4), key = { it.id }) { BookRow(it, { onOpen(it) }, { editing = it }) }
            }
            if (tab == 1) items(pdfs.filtered().chunked(3)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { Tile(it, Modifier.weight(1f), { onOpen(it) }, { editing = it }) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (tab == 2) items(docs.filtered(), key = { it.id }) { BookRow(it, { onOpen(it) }, { editing = it }) }
            if ((tab == 0 && books.isEmpty()) || (tab == 1 && pdfs.filtered().isEmpty()) || (tab == 2 && docs.filtered().isEmpty()))
                item { OutlinedButton({ add() }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("Add your first file") } }
        }
        NavigationBar(containerColor = Paper, tonalElevation = 0.dp) {
            listOf(Icons.Outlined.Home to "Home", Icons.AutoMirrored.Outlined.MenuBook to "Library", Icons.Outlined.Description to "Documents")
                .forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(tab == i, { filter = "All"; query = ""; onTab(i) }, { Icon(icon, label) }, label = { Text(label) })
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
    Box(modifier.aspectRatio(0.7f).clip(shape).background(Soft).border(1.dp, Color(0x14000000), shape), Alignment.Center) {
        if (img != null) Image(img, b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Outlined.Description, null, tint = Muted)
    }
}

@Composable
fun Bar(value: Float) = Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Soft)) {
    Box(Modifier.fillMaxWidth(value).fillMaxHeight().background(Red))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(b: Book, modifier: Modifier, onOpen: () -> Unit, onEdit: () -> Unit) {
    Column(modifier.combinedClickable(onClick = onOpen, onLongClick = onEdit), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(b, Modifier.fillMaxWidth())
        Bar(progress(LocalContext.current, b))
        Text(b.title.replace('_', ' '), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
    }
}

@Composable
fun BookRow(b: Book, onOpen: () -> Unit, onEdit: () -> Unit) {
    val done = progress(LocalContext.current, b)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Color(0x17000000), RoundedCornerShape(12.dp))
        .clickable(onClick = onOpen).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(b, Modifier.width(48.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(b.title.replace('_', ' '), fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
            Text("${b.shelf} · ${(done * 100).toInt()}%", fontSize = 12.sp, color = Muted)
            Bar(done)
        }
        IconBtn(Icons.Outlined.MoreVert, "Options", Muted, onEdit)
    }
}
