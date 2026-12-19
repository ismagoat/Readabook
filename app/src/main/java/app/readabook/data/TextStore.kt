package app.readabook.data

import android.util.AtomicFile
import app.readabook.pdf.TextExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

sealed interface TextState {
    data class Preparing(val progress: Float) : TextState
    data class Ready(val doc: ReflowDoc) : TextState
}

/**
 * Prépare le texte de chaque livre une seule fois, en tâche de fond, puis le conserve sur le disque.
 * Le nom du fichier porte la version de l'analyse : l'améliorer relance la préparation.
 */
class TextStore(private val scope: CoroutineScope, private val library: Library) {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val jobs = HashMap<String, Job>()
    private val progress = HashMap<String, MutableStateFlow<Float>>()

    private fun cacheFile(id: String) = File(library.bookDir(id), "text-v1.json")

    /** Lance la préparation si besoin. */
    fun prepare(id: String) {
        synchronized(jobs) {
            if (cacheFile(id).exists() || jobs[id]?.isActive == true) return
            val flow = progress.getOrPut(id) { MutableStateFlow(0f) }
            jobs[id] = scope.launch(worker) {
                val doc = runCatching {
                    TextExtractor.extract(library.pdfFile(id)) { flow.value = it * 0.98f }
                }.getOrElse { ReflowDoc(emptyList(), emptyList(), "fr", false) }
                write(id, doc)
                flow.value = DONE
            }
        }
    }

    fun observe(id: String): Flow<TextState> = flow {
        if (!cacheFile(id).exists()) {
            prepare(id)
            val flow = synchronized(jobs) { progress.getValue(id) }
            flow.takeWhile { it < DONE }.collect { emit(TextState.Preparing(it)) }
        }
        val doc = withContext(Dispatchers.IO) { read(id) }
        emit(TextState.Ready(doc))
    }

    private fun write(id: String, doc: ReflowDoc) {
        val root = JSONObject()
            .put("lang", doc.language)
            .put("hasText", doc.hasText)
            .put("toc", JSONArray().apply {
                doc.toc.forEach { put(JSONArray().put(it.title).put(it.page).put(it.level).put(it.block)) }
            })
            .put("blocks", JSONArray().apply {
                doc.blocks.forEach { b ->
                    val row = JSONArray().put(b.type.ordinal).put(b.text).put(b.page)
                    if (b.spans.isNotEmpty()) {
                        row.put(JSONArray().apply {
                            b.spans.forEach { s ->
                                put(s.start); put(s.end); put((if (s.bold) 1 else 0) + (if (s.italic) 2 else 0))
                            }
                        })
                    }
                    put(row)
                }
            })
        val file = AtomicFile(cacheFile(id))
        val out = file.startWrite()
        try {
            out.write(root.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private fun read(id: String): ReflowDoc = runCatching {
        val root = JSONObject(cacheFile(id).readText())
        val toc = root.getJSONArray("toc").let { arr ->
            List(arr.length()) { i ->
                val e = arr.getJSONArray(i)
                TocEntry(e.getString(0), e.getInt(1), e.getInt(2), e.getInt(3))
            }
        }
        val types = BlockType.entries
        val blocks = root.getJSONArray("blocks").let { arr ->
            List(arr.length()) { i ->
                val b = arr.getJSONArray(i)
                val spans = b.optJSONArray(3)?.let { s ->
                    List(s.length() / 3) { k ->
                        val flags = s.getInt(k * 3 + 2)
                        StyleSpan(s.getInt(k * 3), s.getInt(k * 3 + 1), flags and 1 != 0, flags and 2 != 0)
                    }
                } ?: emptyList()
                TextBlock(types[b.getInt(0)], b.getString(1), b.getInt(2), spans)
            }
        }
        ReflowDoc(blocks, toc, root.getString("lang"), root.getBoolean("hasText"))
    }.getOrElse { ReflowDoc(emptyList(), emptyList(), "fr", false) }

    private companion object {
        const val DONE = 2f
    }
}
