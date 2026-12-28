package app.readabook.ui.reader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.readabook.data.Book
import app.readabook.data.Highlight
import app.readabook.data.PageRect
import app.readabook.data.ReflowDoc
import app.readabook.pdf.PdfPages
import app.readabook.pdf.SelectionAnchor
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Texte sélectionné, dans l'un ou l'autre mode. */
data class ReaderSelection(
    val text: String,
    val page: Int,
    // Mode Texte : position dans les blocs.
    val block: Int = -1,
    val start: Int = -1,
    val blockEnd: Int = -1,
    val end: Int = -1,
    // Mode Pages : extrémités de la sélection, et rectangles obtenus.
    val anchorA: SelectionAnchor? = null,
    val anchorB: SelectionAnchor? = null,
    val rects: List<PageRect> = emptyList(),
)

/** L'endroit où en est le lecteur, partagé entre les deux modes pour passer de l'un à l'autre sans se perdre. */
@Stable
class ReaderState(book: Book, val pages: PdfPages) {
    val pageCount = pages.pageCount

    var currentPage by mutableIntStateOf(book.lastPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)))
        private set

    /** Bloc de texte en haut de l'écran en mode Texte ; -1 si la position vient du mode Pages. */
    var currentBlock by mutableIntStateOf(book.lastBlock)
        private set

    var doc by mutableStateOf<ReflowDoc?>(null)

    /** Où revenir après un saut (sommaire, vignettes, recherche). */
    var returnPage by mutableStateOf<Int?>(null)
    private var returnBlock = -1

    /** Terme recherché, surligné dans le texte. */
    var highlight by mutableStateOf<String?>(null)

    var selection by mutableStateOf<ReaderSelection?>(null)

    /** Surlignage touché par le lecteur : la barre d'actions s'applique à lui. */
    var activeHighlight by mutableStateOf<Highlight?>(null)

    /** Masque les barres dès que le lecteur recommence à faire défiler. */
    var onReadingGesture: () -> Unit = {}

    private val _jumps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val jumps = _jumps.asSharedFlow()

    private val _turns = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val turns = _turns.asSharedFlow()

    fun reportPosition(page: Int, block: Int) {
        currentPage = page
        currentBlock = block
    }

    fun jumpTo(page: Int, block: Int = -1) {
        if (kotlin.math.abs(page - currentPage) > 1) {
            returnPage = currentPage
            returnBlock = currentBlock
        }
        currentPage = page.coerceIn(0, pageCount - 1)
        currentBlock = block
        _jumps.tryEmit(Unit)
    }

    /** Déplace la lecture sans proposer de revenir en arrière : le lecteur a réellement lu jusque-là. */
    fun moveTo(page: Int, block: Int) {
        currentPage = page.coerceIn(0, pageCount - 1)
        currentBlock = block
        _jumps.tryEmit(Unit)
    }

    fun jumpBack() {
        val page = returnPage ?: return
        returnPage = null
        currentPage = page
        currentBlock = returnBlock
        _jumps.tryEmit(Unit)
    }

    fun turn(direction: Int) {
        _turns.tryEmit(direction)
    }

    fun clearSelection() {
        selection = null
        activeHighlight = null
    }
}
