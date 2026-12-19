package app.readabook.pdf

import app.readabook.data.BlockType
import app.readabook.data.ReflowDoc
import app.readabook.data.TextBlock
import app.readabook.data.TocEntry
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

/** Transforme un fichier PDF en [ReflowDoc]. Long sur les gros livres : à appeler hors du fil principal. */
object TextExtractor {

    private const val MIN_CHARS_PER_PAGE = 40

    fun extract(pdf: File, onProgress: (Float) -> Unit): ReflowDoc {
        PDDocument.load(pdf, MemoryUsageSetting.setupMixed(48L * 1024 * 1024)).use { doc ->
            val pageCount = doc.numberOfPages
            val stripper = LineStripper()
            val pages = ArrayList<List<RawLine>>(pageCount)
            val figures = HashSet<Int>()
            for (i in 0 until pageCount) {
                pages += try {
                    stripper.linesOfPage(doc, i)
                } catch (_: Exception) {
                    emptyList()
                }
                if (hasFigure(doc.getPage(i))) figures += i
                onProgress((i + 1f) / pageCount)
            }
            val totalChars = pages.sumOf { lines -> lines.sumOf { it.text.length } }
            val hasText = pageCount > 0 && totalChars / pageCount >= MIN_CHARS_PER_PAGE
            if (!hasText) return ReflowDoc(emptyList(), readOutline(doc, emptyList()), "fr", false)

            val blocks = LayoutAnalyzer.analyze(pages, figures)
            return ReflowDoc(blocks, readOutline(doc, blocks), LayoutAnalyzer.detectLanguage(blocks), true)
        }
    }

    private fun hasFigure(page: PDPage): Boolean = try {
        val res = page.resources
        res?.xObjectNames?.any { name: COSName ->
            res.isImageXObject(name) && (res.getXObject(name) as? PDImageXObject)?.let { it.width > 96 && it.height > 96 } == true
        } == true
    } catch (_: Exception) {
        false
    }

    private fun readOutline(doc: PDDocument, blocks: List<TextBlock>): List<TocEntry> {
        val entries = mutableListOf<TocEntry>()
        fun walk(node: PDOutlineNode, level: Int) {
            for (item in node.children()) {
                if (entries.size > 2000) return
                val title = item.title?.trim().orEmpty()
                val page = try {
                    item.findDestinationPage(doc)?.let { doc.pages.indexOf(it) } ?: -1
                } catch (_: Exception) {
                    -1
                }
                if (title.isNotEmpty() && page >= 0) entries += TocEntry(title, page, level)
                if (level < 3) walk(item, level + 1)
            }
        }
        try {
            doc.documentCatalog.documentOutline?.let { walk(it, 0) }
        } catch (_: Exception) {
            // Sommaire illisible : on se rabat sur les titres détectés.
        }
        if (entries.isNotEmpty()) return entries.sortedBy { it.page }

        return blocks.mapIndexedNotNull { index, block ->
            val level = when (block.type) {
                BlockType.H1 -> 0
                BlockType.H2 -> 1
                else -> return@mapIndexedNotNull null
            }
            TocEntry(block.text, block.page, level, index)
        }
    }

    private class LineStripper : PDFTextStripper() {
        private val lines = mutableListOf<RawLine>()
        private val words = mutableListOf<RawWord>()
        private var x0 = Float.MAX_VALUE
        private var x1 = 0f
        private var y = 0f
        private var pageHeight = 0f
        private val sizes = mutableListOf<Float>()
        private val styleCache = HashMap<String, Pair<Boolean, Boolean>>()

        fun linesOfPage(doc: PDDocument, index: Int): List<RawLine> {
            lines.clear()
            startPage = index + 1
            endPage = index + 1
            getText(doc)
            flushLine()
            return lines.toList()
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (textPositions.isEmpty()) return
            val first = textPositions.first()
            val last = textPositions.last()
            val font = first.font
            val (bold, italic) = styleCache.getOrPut(font.name ?: "") {
                val name = (font.name ?: "").lowercase()
                val descriptor = font.fontDescriptor
                Pair(
                    Regex("bold|black|heavy|demi").containsMatchIn(name) || descriptor?.isForceBold == true,
                    Regex("italic|oblique").containsMatchIn(name) || descriptor?.isItalic == true,
                )
            }
            words += RawWord(text, bold, italic)
            x0 = minOf(x0, first.xDirAdj)
            x1 = maxOf(x1, last.xDirAdj + last.widthDirAdj)
            y = first.yDirAdj
            pageHeight = first.pageHeight
            textPositions.forEach { sizes += it.fontSizeInPt }
        }

        override fun writeWordSeparator() = Unit
        override fun writeLineSeparator() = flushLine()

        private fun flushLine() {
            if (words.isNotEmpty()) {
                sizes.sort()
                lines += RawLine(words.toList(), x0, x1, y, sizes[sizes.size / 2], pageHeight)
            }
            words.clear()
            sizes.clear()
            x0 = Float.MAX_VALUE
            x1 = 0f
        }
    }
}
