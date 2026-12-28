package app.readabook.data

data class Bookmark(val page: Int, val block: Int, val label: String, val createdAt: Long)

data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val pageCount: Int,
    val addedAt: Long,
    val lastReadAt: Long = 0,
    val lastPage: Int = 0,
    val lastBlock: Int = -1,
    val bookmarks: List<Bookmark> = emptyList(),
    val folder: String? = null,
    /** Zoom verrouillé du mode Pages, retrouvé à la réouverture du livre. */
    val zoomLocked: Boolean = false,
    val zoomScale: Float = 1f,
    val zoomX: Float = 0f,
) {
    val progress: Float get() = if (pageCount <= 1) 0f else lastPage.toFloat() / (pageCount - 1)
    val started: Boolean get() = lastReadAt > 0
}

enum class BlockType { H1, H2, H3, PARAGRAPH, PAGE_IMAGE, FIGURE_LINK }

data class StyleSpan(val start: Int, val end: Int, val bold: Boolean, val italic: Boolean)

data class TextBlock(
    val type: BlockType,
    val text: String,
    val page: Int,
    val spans: List<StyleSpan> = emptyList(),
)

data class TocEntry(val title: String, val page: Int, val level: Int, val block: Int = -1)

/** Le livre vu comme un texte continu, prêt à être remis en page pour l'écran du téléphone. */
class ReflowDoc(
    val blocks: List<TextBlock>,
    val toc: List<TocEntry>,
    val language: String,
    val hasText: Boolean,
) {
    private val cumulativeChars: IntArray = IntArray(blocks.size + 1).also { acc ->
        blocks.forEachIndexed { i, b -> acc[i + 1] = acc[i] + b.text.length }
    }

    /** Dernier bloc qui commence au plus tard à [page], ou premier bloc de la page s'il y en a un. */
    fun blockForPage(page: Int): Int {
        if (blocks.isEmpty()) return 0
        var lo = 0
        var hi = blocks.lastIndex
        var firstOnOrAfter = blocks.size
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (blocks[mid].page >= page) {
                firstOnOrAfter = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        return when {
            firstOnOrAfter == blocks.size -> blocks.lastIndex
            blocks[firstOnOrAfter].page == page -> firstOnOrAfter
            else -> (firstOnOrAfter - 1).coerceAtLeast(0)
        }
    }

    /** Temps de lecture restant estimé, en minutes (≈ 1 400 signes/minute). */
    fun minutesLeftFromBlock(block: Int): Int {
        val from = block.coerceIn(0, blocks.size)
        return (cumulativeChars[blocks.size] - cumulativeChars[from]) / 1400
    }

    fun chapterTitleFor(page: Int): String? = toc.lastOrNull { it.page <= page }?.title
}

enum class ReadingMode { TEXT, PAGES }
enum class PageLayout { CONTINUOUS, PAGED }
enum class ReadingThemeId { PAPER, SEPIA, DUSK, NIGHT }
enum class ReadingFont { SERIF, SANS, AIRY }

data class ReaderPrefs(
    val mode: ReadingMode = ReadingMode.TEXT,
    val layout: PageLayout = PageLayout.CONTINUOUS,
    val theme: ReadingThemeId = ReadingThemeId.PAPER,
    val font: ReadingFont = ReadingFont.SERIF,
    val fontSize: Int = 19,
    val lineHeight: Float = 1.5f,
    val marginDp: Int = 24,
    val justify: Boolean = true,
    val cropMargins: Boolean = true,
    val tapZones: Boolean = true,
    val volumeKeys: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** -1 = luminosité du système. */
    val brightness: Float = -1f,
    val aiProvider: AiProvider = AiProvider.FREE,
    val aiKey: String = "",
    val hintsSeen: Boolean = false,
    /** Position de la bande des notes le long du bord droit : 0 = en haut, 1 = en bas. */
    val notesStripY: Float = 0.5f,
    /** Lecture éclair, en mots par minute. */
    val speedWpm: Int = 300,
)

enum class AiProvider { FREE, OPENROUTER, DEEPSEEK }

/** Pages d'un livre auxquelles une note est rattachée (indices à partir de 0). */
data class NoteLink(val bookId: String, val ranges: List<IntRange> = emptyList())

data class Note(
    val id: String,
    val body: String,
    val links: List<NoteLink> = emptyList(),
    val group: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val title: String get() = body.lineSequence().map { it.removePrefix("> ").trim() }.firstOrNull { it.isNotEmpty() } ?: "Note vide"
    fun link(bookId: String) = links.firstOrNull { it.bookId == bookId }
    fun coversPage(bookId: String, page: Int) = link(bookId)?.ranges?.any { page in it } == true
}

/** Rectangle en fractions de la page entière (0..1). */
data class PageRect(val l: Float, val t: Float, val r: Float, val b: Float)

data class Highlight(
    val id: String,
    val bookId: String,
    val page: Int,
    val text: String,
    val color: Int,
    val rects: List<PageRect> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** Quelle occurrence du texte sur sa page : un mot peut s'y trouver plusieurs fois. */
    val occurrence: Int = 0,
)

/** "12, 30-35" → pages 11 et 29..34. Les entrées invalides sont ignorées. */
fun parsePages(input: String, pageCount: Int): List<IntRange> =
    input.split(',', ';', ' ').mapNotNull { part ->
        val bits = part.trim().split('-', '–')
        val a = bits.getOrNull(0)?.trim()?.toIntOrNull() ?: return@mapNotNull null
        val b = bits.getOrNull(1)?.trim()?.toIntOrNull() ?: a
        val lo = minOf(a, b) - 1
        val hi = maxOf(a, b) - 1
        if (hi < 0 || lo >= pageCount) null else lo.coerceAtLeast(0)..hi.coerceAtMost(pageCount - 1)
    }.sortedBy { it.first }

fun formatPages(ranges: List<IntRange>): String =
    ranges.joinToString(", ") { if (it.first == it.last) "${it.first + 1}" else "${it.first + 1}–${it.last + 1}" }
