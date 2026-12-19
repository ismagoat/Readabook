package app.readabook.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import app.readabook.pdf.PdfPages
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

sealed interface ImportResult {
    data class Added(val book: Book) : ImportResult
    data class AlreadyThere(val book: Book) : ImportResult
    data object PasswordProtected : ImportResult
    data object Invalid : ImportResult
}

/** Les livres sont copiés dans l'espace privé de l'application : ils restent lisibles quoi qu'il arrive au fichier d'origine. */
class Library(private val context: Context, private val scope: CoroutineScope) {

    private val root = File(context.filesDir, "books").apply { mkdirs() }
    private val store = AtomicFile(File(context.filesDir, "library.json"))
    private val writeLock = Mutex()
    private val rawStore = runCatching { String(store.readFully()) }.getOrNull()
    private val _books = MutableStateFlow(load())
    val books: StateFlow<List<Book>> = _books
    private val _folders = MutableStateFlow(loadFolders())
    val folders: StateFlow<List<String>> = _folders

    fun bookDir(id: String) = File(root, id)
    fun pdfFile(id: String) = File(bookDir(id), "book.pdf")
    fun coverFile(id: String) = File(bookDir(id), "cover.jpg")
    fun book(id: String) = _books.value.firstOrNull { it.id == id }

    suspend fun import(uri: Uri, folder: String? = null): ImportResult = withContext(Dispatchers.IO) {
        val temp = File.createTempFile("import", ".pdf", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext ImportResult.Invalid
            input.use { stream ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                }
            }
            val id = digest.digest().take(10).joinToString("") { "%02x".format(it) }
            book(id)?.let { return@withContext ImportResult.AlreadyThere(it) }

            val pages = try {
                PdfPages.open(temp, scope)
            } catch (_: SecurityException) {
                return@withContext ImportResult.PasswordProtected
            } catch (_: Exception) {
                return@withContext ImportResult.Invalid
            }
            val pageCount = pages.pageCount
            if (pageCount == 0) {
                pages.close()
                return@withContext ImportResult.Invalid
            }
            val dir = bookDir(id).apply { mkdirs() }
            pages.thumbnail(0, 420)?.let { cover ->
                coverFile(id).outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            }
            pages.close()

            val (metaTitle, metaAuthor) = readMetadata(temp)
            val title = metaTitle ?: titleFromName(displayName(uri))
            val target = File(dir, "book.pdf")
            temp.copyTo(target, overwrite = true)

            val book = Book(id, title, metaAuthor, pageCount, addedAt = System.currentTimeMillis(), folder = folder)
            _books.update { listOf(book) + it }
            persist()
            ImportResult.Added(book)
        } catch (_: Exception) {
            ImportResult.Invalid
        } finally {
            temp.delete()
        }
    }

    fun updateProgress(id: String, page: Int, block: Int) {
        mutate(id) { it.copy(lastPage = page, lastBlock = block, lastReadAt = System.currentTimeMillis()) }
    }

    fun toggleBookmark(id: String, page: Int, block: Int, label: String) {
        mutate(id) { book ->
            val existing = book.bookmarks.firstOrNull { it.page == page }
            val bookmarks = if (existing != null) {
                book.bookmarks - existing
            } else {
                (book.bookmarks + Bookmark(page, block, label, System.currentTimeMillis())).sortedBy { it.page }
            }
            book.copy(bookmarks = bookmarks)
        }
    }

    fun removeBookmark(id: String, bookmark: Bookmark) = mutate(id) { it.copy(bookmarks = it.bookmarks - bookmark) }

    fun rename(id: String, title: String) = mutate(id) { it.copy(title = title.trim()) }

    fun saveZoom(id: String, locked: Boolean, scale: Float, x: Float) =
        mutate(id) { it.copy(zoomLocked = locked, zoomScale = scale, zoomX = x) }

    /** Ouvre le livre à une page précise (depuis une note par exemple). */
    fun moveTo(id: String, page: Int) = mutate(id) { it.copy(lastPage = page.coerceIn(0, it.pageCount - 1), lastBlock = -1) }

    fun addFolder(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean in _folders.value) return
        _folders.update { (it + clean).sortedBy(String::lowercase) }
        persist()
    }

    fun renameFolder(old: String, new: String) {
        val clean = new.trim()
        if (clean.isEmpty()) return
        _folders.update { list -> (list.filterNot { it == old } + clean).distinct().sortedBy(String::lowercase) }
        _books.update { list -> list.map { if (it.folder == old) it.copy(folder = clean) else it } }
        persist()
    }

    /** Les livres du dossier ne sont pas supprimés : ils en sortent simplement. */
    fun deleteFolder(name: String) {
        _folders.update { it - name }
        _books.update { list -> list.map { if (it.folder == name) it.copy(folder = null) else it } }
        persist()
    }

    fun moveToFolder(ids: Set<String>, folder: String?) {
        _books.update { list -> list.map { if (it.id in ids) it.copy(folder = folder) else it } }
        persist()
    }

    fun delete(id: String) {
        _books.update { list -> list.filterNot { it.id == id } }
        persist()
        scope.launch(Dispatchers.IO) { bookDir(id).deleteRecursively() }
    }

    private fun mutate(id: String, change: (Book) -> Book) {
        _books.update { list -> list.map { if (it.id == id) change(it) else it } }
        persist()
    }

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            writeLock.withLock {
                val snapshot = _books.value
                val out = store.startWrite()
                try {
                    out.write(
                        JSONObject()
                            .put("books", JSONArray(serialize(snapshot)))
                            .put("folders", JSONArray(_folders.value))
                            .toString().toByteArray(),
                    )
                    store.finishWrite(out)
                } catch (_: Exception) {
                    store.failWrite(out)
                }
            }
        }
    }

    private fun serialize(books: List<Book>): String = JSONArray().apply {
        books.forEach { b ->
            put(
                JSONObject()
                    .put("id", b.id).put("title", b.title).put("author", b.author ?: JSONObject.NULL)
                    .put("pageCount", b.pageCount).put("addedAt", b.addedAt).put("lastReadAt", b.lastReadAt)
                    .put("lastPage", b.lastPage).put("lastBlock", b.lastBlock)
                    .put("folder", b.folder ?: JSONObject.NULL)
                    .put("zoomLocked", b.zoomLocked).put("zoomScale", b.zoomScale.toDouble()).put("zoomX", b.zoomX.toDouble())
                    .put("bookmarks", JSONArray().apply {
                        b.bookmarks.forEach { m ->
                            put(JSONObject().put("page", m.page).put("block", m.block).put("label", m.label).put("at", m.createdAt))
                        }
                    }),
            )
        }
    }.toString()

    private fun load(): List<Book> = runCatching {
        // La version 1.0 enregistrait une simple liste de livres.
        val raw = rawStore!!.trim()
        val arr = if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw).getJSONArray("books")
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val marks = o.getJSONArray("bookmarks")
            Book(
                id = o.getString("id"),
                title = o.getString("title"),
                author = if (o.isNull("author")) null else o.getString("author"),
                pageCount = o.getInt("pageCount"),
                addedAt = o.getLong("addedAt"),
                lastReadAt = o.getLong("lastReadAt"),
                lastPage = o.getInt("lastPage"),
                lastBlock = o.getInt("lastBlock"),
                folder = if (o.isNull("folder")) null else o.optString("folder").ifEmpty { null },
                zoomLocked = o.optBoolean("zoomLocked"),
                zoomScale = o.optDouble("zoomScale", 1.0).toFloat(),
                zoomX = o.optDouble("zoomX", 0.0).toFloat(),
                bookmarks = List(marks.length()) { k ->
                    val m = marks.getJSONObject(k)
                    Bookmark(m.getInt("page"), m.getInt("block"), m.getString("label"), m.getLong("at"))
                },
            )
        }
    }.getOrDefault(emptyList())

    private fun loadFolders(): List<String> = runCatching {
        val explicit = JSONObject(rawStore!!).getJSONArray("folders")
        List(explicit.length()) { explicit.getString(it) }
    }.getOrDefault(emptyList())

    private fun readMetadata(file: File): Pair<String?, String?> = runCatching {
        PDDocument.load(file).use { doc ->
            val info = doc.documentInformation
            cleanTitle(info?.title) to info?.author?.trim()?.takeIf { it.length in 2..80 }
        }
    }.getOrDefault(null to null)

    private fun cleanTitle(raw: String?): String? {
        val t = raw?.trim() ?: return null
        val junk = t.length < 3 || t.length > 150 ||
            Regex("""\.(pdf|docx?|indd|tex|qxd)$|^untitled|^microsoft word|^sans titre""", RegexOption.IGNORE_CASE).containsMatchIn(t)
        return if (junk) null else t
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun titleFromName(name: String?): String {
        val base = name?.substringBeforeLast('.')?.replace(Regex("[_.]+|(?<=\\S)-(?=\\S)"), " ")?.trim()
        return if (base.isNullOrEmpty()) "Livre sans titre" else base.replaceFirstChar { it.uppercase() }
    }
}
