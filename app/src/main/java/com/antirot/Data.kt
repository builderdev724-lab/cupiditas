package com.antirot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Book(val id: String, val title: String, val shelf: String, val md: Boolean = false) {
    fun text(c: Context) = File(c.filesDir, "$id.md")
    fun pdf(c: Context) = File(c.filesDir, "$id.pdf")
    fun cover(c: Context) = File(c.filesDir, "$id.png")
}

fun loadBooks(c: Context): List<Book> {
    val a = JSONArray(c.getSharedPreferences("lib", 0).getString("books", "[]"))
    return List(a.length()) { a.getJSONObject(it).run { Book(getString("id"), getString("title"), getString("shelf"), optBoolean("md")) } }
}

fun saveBooks(c: Context, books: List<Book>) {
    val a = JSONArray()
    books.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("shelf", it.shelf).put("md", it.md)) }
    c.getSharedPreferences("lib", 0).edit().putString("books", a.toString()).apply()
}

fun renderPage(file: File, index: Int, width: Int): Bitmap =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            r.openPage(index).use { p ->
                val b = Bitmap.createBitmap(width, width * p.height / p.width, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b
            }
        }
    }

/** Copies the PDF into app storage and makes its cover. Returns null if it can't be opened. */
fun importBook(c: Context, uri: Uri, shelf: String): Book? {
    val name = c.contentResolver.query(uri, null, null, null, null)?.use {
        if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
    } ?: "Book"
    val md = name.endsWith(".md", true) || name.endsWith(".markdown", true)
    val book = Book(System.currentTimeMillis().toString(), name.substringBeforeLast('.'), shelf, md)
    if (md) return runCatching {
        c.contentResolver.openInputStream(uri)!!.use { i -> book.text(c).outputStream().use { i.copyTo(it) } }
        book
    }.getOrNull()
    return runCatching {
        c.contentResolver.openInputStream(uri)!!.use { i -> book.pdf(c).outputStream().use { i.copyTo(it) } }
        book.cover(c).outputStream().use { renderPage(book.pdf(c), 0, 360).compress(Bitmap.CompressFormat.PNG, 100, it) }
        book
    }.getOrElse { book.pdf(c).delete(); book.cover(c).delete(); null }
}

fun loadShelves(c: Context): List<String> =
    c.getSharedPreferences("lib", 0).getString("shelves", "Unsorted\nDesign\nPsychology\nNovels")!!.split("\n")

fun saveShelves(c: Context, s: List<String>) =
    c.getSharedPreferences("lib", 0).edit().putString("shelves", s.joinToString("\n")).apply()

fun progress(c: Context, b: Book): Float {
    val p = c.getSharedPreferences("lib", 0)
    val total = p.getInt("total_${b.id}", 0)
    return if (total > 0) ((p.getInt(b.id, 0) + 1f) / total).coerceAtMost(1f) else 0f
}
