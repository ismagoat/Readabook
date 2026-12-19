package app.readabook

import android.app.Application
import app.readabook.data.Library
import app.readabook.data.NotesStore
import app.readabook.data.PrefsStore
import app.readabook.data.TextStore
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ReadabookApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var library: Library private set
    lateinit var text: TextStore private set
    lateinit var prefs: PrefsStore private set
    lateinit var notes: NotesStore private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        library = Library(this, appScope)
        text = TextStore(appScope, library)
        prefs = PrefsStore(this)
        notes = NotesStore(this, appScope)
    }

    fun deleteBook(id: String) {
        library.delete(id)
        notes.onBookDeleted(id)
    }
}
