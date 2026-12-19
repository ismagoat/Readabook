package app.readabook.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Notes et surlignages, enregistrés automatiquement à chaque modification. */
class NotesStore(context: Context, private val scope: CoroutineScope) {
    private val store = AtomicFile(File(context.filesDir, "notes.json"))
    private val saved = load()
    private val _notes = MutableStateFlow(saved.first)
    private val _highlights = MutableStateFlow(saved.second)
    val notes: StateFlow<List<Note>> = _notes
    val highlights: StateFlow<List<Highlight>> = _highlights
    private var pendingSave: Job? = null

    fun create(bookId: String?, page: Int?, body: String = ""): Note {
        val links = if (bookId != null) listOf(NoteLink(bookId, page?.let { listOf(it..it) } ?: emptyList())) else emptyList()
        val note = Note(UUID.randomUUID().toString(), body, links)
        _notes.update { listOf(note) + it }
        persist()
        return note
    }

    fun setBody(id: String, body: String) = change(id) { it.copy(body = body) }

    fun setPages(id: String, bookId: String, ranges: List<IntRange>) = change(id) { note ->
        val others = note.links.filterNot { it.bookId == bookId }
        note.copy(links = others + NoteLink(bookId, mergeRanges(ranges)))
    }

    fun addPage(id: String, bookId: String, page: Int) = change(id) { note ->
        val current = note.link(bookId)?.ranges.orEmpty()
        note.copy(links = note.links.filterNot { it.bookId == bookId } + NoteLink(bookId, mergeRanges(current + listOf(page..page))))
    }

    fun unlink(id: String, bookId: String) = change(id) { note -> note.copy(links = note.links.filterNot { it.bookId == bookId }) }

    fun setGroup(ids: Set<String>, group: String?) {
        _notes.update { list -> list.map { if (it.id in ids) it.copy(group = group?.trim()?.ifEmpty { null }) else it } }
        persist()
    }

    /** Ajoute une citation à la note voulue, à la note de la page courante, ou à une nouvelle note. Renvoie son id. */
    fun quote(bookId: String, page: Int, text: String, preferred: String?): String {
        val target = _notes.value.firstOrNull { it.id == preferred }
            ?: _notes.value.filter { it.coversPage(bookId, page) }.maxByOrNull { it.updatedAt }
        val quote = formatQuote(text, page)
        if (target == null) return create(bookId, page, quote).id
        val body = if (target.body.isBlank()) quote else target.body.trimEnd() + "\n\n" + quote
        change(target.id) { it.copy(body = body) }
        addPage(target.id, bookId, page)
        return target.id
    }

    fun delete(ids: Set<String>) {
        _notes.update { list -> list.filterNot { it.id in ids } }
        persist()
    }

    /** Fusionne en une seule note, de la plus ancienne à la plus récente. Renvoie l'id de la note obtenue. */
    fun merge(ids: Set<String>): String? {
        val parts = _notes.value.filter { it.id in ids }.sortedBy { it.createdAt }
        if (parts.size < 2) return null
        val links = parts.flatMap { it.links }.groupBy { it.bookId }.map { (book, list) ->
            NoteLink(book, mergeRanges(list.flatMap { it.ranges }))
        }
        val merged = Note(
            id = UUID.randomUUID().toString(),
            body = parts.joinToString("\n\n") { it.body.trim() },
            links = links,
            group = parts.firstNotNullOfOrNull { it.group },
            createdAt = parts.first().createdAt,
        )
        _notes.update { list -> listOf(merged) + list.filterNot { it.id in ids } }
        persist()
        return merged.id
    }

    /** Photo des notes, pour proposer « Annuler » après une suppression ou une fusion. */
    fun snapshot(): List<Note> = _notes.value

    fun restore(snapshot: List<Note>) {
        _notes.value = snapshot
        persist()
    }

    fun addHighlight(h: Highlight) {
        _highlights.update { it + h }
        persist()
    }

    fun setHighlightColor(id: String, color: Int) {
        _highlights.update { list -> list.map { if (it.id == id) it.copy(color = color) else it } }
        persist()
    }

    fun removeHighlight(id: String) {
        _highlights.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    /** Les surlignages disparaissent avec le livre ; les notes sont conservées, sans lien vers lui. */
    fun onBookDeleted(bookId: String) {
        _highlights.update { list -> list.filterNot { it.bookId == bookId } }
        _notes.update { list -> list.map { n -> n.copy(links = n.links.filterNot { it.bookId == bookId }) } }
        persist()
    }

    private fun change(id: String, block: (Note) -> Note) {
        _notes.update { list -> list.map { if (it.id == id) block(it).copy(updatedAt = System.currentTimeMillis()) else it } }
        persist()
    }

    private fun persist() {
        pendingSave?.cancel()
        pendingSave = scope.launch(Dispatchers.IO) {
            delay(400)
            val out = store.startWrite()
            try {
                out.write(serialize().toByteArray())
                store.finishWrite(out)
            } catch (_: Exception) {
                store.failWrite(out)
            }
        }
    }

    private fun serialize(): String = JSONObject()
        .put("notes", JSONArray().apply {
            _notes.value.forEach { n ->
                put(
                    JSONObject().put("id", n.id).put("body", n.body).put("group", n.group ?: JSONObject.NULL)
                        .put("created", n.createdAt).put("updated", n.updatedAt)
                        .put("links", JSONArray().apply {
                            n.links.forEach { l ->
                                put(
                                    JSONObject().put("book", l.bookId).put("ranges", JSONArray().apply {
                                        l.ranges.forEach { put(it.first); put(it.last) }
                                    }),
                                )
                            }
                        }),
                )
            }
        })
        .put("highlights", JSONArray().apply {
            _highlights.value.forEach { h ->
                put(
                    JSONObject().put("id", h.id).put("book", h.bookId).put("page", h.page).put("text", h.text)
                        .put("color", h.color).put("at", h.createdAt).put("occ", h.occurrence)
                        .put("rects", JSONArray().apply {
                            h.rects.forEach {
                                put(it.l.toDouble()); put(it.t.toDouble()); put(it.r.toDouble()); put(it.b.toDouble())
                            }
                        }),
                )
            }
        })
        .toString()

    private fun load(): Pair<List<Note>, List<Highlight>> = runCatching {
        val root = JSONObject(String(store.readFully()))
        val notes = root.getJSONArray("notes").let { arr ->
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val links = o.getJSONArray("links")
                Note(
                    id = o.getString("id"),
                    body = o.getString("body"),
                    group = if (o.isNull("group")) null else o.getString("group"),
                    createdAt = o.getLong("created"),
                    updatedAt = o.getLong("updated"),
                    links = List(links.length()) { k ->
                        val l = links.getJSONObject(k)
                        val r = l.getJSONArray("ranges")
                        NoteLink(l.getString("book"), List(r.length() / 2) { j -> r.getInt(j * 2)..r.getInt(j * 2 + 1) })
                    },
                )
            }
        }
        val highlights = root.getJSONArray("highlights").let { arr ->
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val r = o.getJSONArray("rects")
                Highlight(
                    id = o.getString("id"),
                    bookId = o.getString("book"),
                    page = o.getInt("page"),
                    text = o.getString("text"),
                    color = o.getInt("color"),
                    createdAt = o.getLong("at"),
                    occurrence = o.optInt("occ"),
                    rects = List(r.length() / 4) { k ->
                        PageRect(
                            r.getDouble(k * 4).toFloat(), r.getDouble(k * 4 + 1).toFloat(),
                            r.getDouble(k * 4 + 2).toFloat(), r.getDouble(k * 4 + 3).toFloat(),
                        )
                    },
                )
            }
        }
        notes to highlights
    }.getOrDefault(emptyList<Note>() to emptyList())
}

fun formatQuote(text: String, page: Int): String =
    text.trim().lines().filter { it.isNotBlank() }.joinToString("\n") { "> ${it.trim()}" } + "\n(p. ${page + 1})\n"

fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
    val out = mutableListOf<IntRange>()
    for (r in ranges.sortedBy { it.first }) {
        val last = out.lastOrNull()
        if (last != null && r.first <= last.last + 1) {
            out[out.lastIndex] = last.first..maxOf(last.last, r.last)
        } else {
            out += r
        }
    }
    return out
}
