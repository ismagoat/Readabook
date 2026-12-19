package app.readabook.pdf

import app.readabook.data.BlockType
import app.readabook.data.StyleSpan
import app.readabook.data.TextBlock
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

data class RawWord(val text: String, val bold: Boolean = false, val italic: Boolean = false)

/** Une ligne telle qu'elle est posée sur la page du PDF. y croît vers le bas. */
data class RawLine(
    val words: List<RawWord>,
    val x0: Float,
    val x1: Float,
    val y: Float,
    val fontSize: Float,
    val pageHeight: Float,
) {
    val text: String by lazy { words.joinToString(" ") { it.text } }
}

/**
 * Reconstruit le texte d'un livre à partir des lignes d'un PDF : retire en-têtes et numéros de page,
 * recolle les mots coupés, retrouve paragraphes et titres grâce à la géométrie des lignes.
 */
object LayoutAnalyzer {

    private val PAGE_NUMBER = Regex("""^(page\s+|p\.\s*)?[\divxlcdm]{1,6}(\s*/\s*\d+)?$""", RegexOption.IGNORE_CASE)
    private val CHAPTER = Regex(
        """^(chapitre|chapter|partie|part|livre|book|prologue|prologue|épilogue|epilogue|prologue|introduction|conclusion)(\s+([ivxlcdm]+|\d+|premier|première|un|une|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|one|two|three|four|five))?\b.{0,60}$""",
        RegexOption.IGNORE_CASE,
    )
    private val LIST_MARKER = Regex("""^([•·▪◦‣*–—-]|\d{1,3}[.)]|[a-z][.)])\s""")
    private const val TERMINAL = ".!?…:;»\"”’)]"

    fun analyze(pages: List<List<RawLine>>, pagesWithFigures: Set<Int> = emptySet()): List<TextBlock> {
        val body = bodyFontSize(pages)
        val kept = removeRunningHeaders(pages, body)
        val spacing = medianSpacing(kept, body)
        val boldBody = boldShare(kept) > 0.5f
        val out = Builder()

        val figuresAreDecoration = pagesWithFigures.size > pages.size * 0.6
        kept.forEachIndexed { pageIndex, lines ->
            if (lines.sumOf { it.text.length } < 40 && pageIndex in pagesWithFigures) {
                // Page essentiellement graphique (couverture, illustration) : on l'affiche telle quelle.
                out.flush()
                out.addRaw(TextBlock(BlockType.PAGE_IMAGE, "", pageIndex))
                lines.forEach { line -> out.addHeadingOrSkip(line, pageIndex, body) }
                return@forEachIndexed
            }

            var dropCap: String? = null
            for (segment in segments(lines)) {
                var prev: RawLine? = null
                for (line in segment.lines) {
                    if (line.words.size == 1 && line.text.length == 1 && line.fontSize >= body * 1.8f && line.text[0].isLetter()) {
                        dropCap = line.text
                        continue
                    }
                    val level = headingLevel(line, prev, body, spacing, boldBody)
                    if (level != null) {
                        out.addHeading(line, level, pageIndex, prev)
                    } else {
                        val cont = when {
                            !out.inParagraph -> false
                            dropCap != null -> false
                            prev != null && !out.lastWasHeading -> !breakBetween(prev, line, segment, spacing)
                            else -> continuesAcross(out, line, segment)
                        }
                        if (!cont) out.flush()
                        out.addLine(line, pageIndex, dropCap, segment)
                        dropCap = null
                    }
                    prev = line
                }
            }
            if (pageIndex in pagesWithFigures && !figuresAreDecoration) {
                out.pendingFigure(pageIndex)
            }
        }
        out.flush()
        return out.blocks
    }

    fun detectLanguage(blocks: List<TextBlock>): String {
        val sample = blocks.asSequence().filter { it.type == BlockType.PARAGRAPH }.take(200)
            .joinToString(" ") { it.text }.lowercase()
        val words = sample.split(Regex("""\P{L}+"""))
        val score = { list: Set<String> -> words.count { it in list } }
        val fr = score(setOf("le", "la", "les", "des", "une", "est", "dans", "pour", "que", "qui", "et"))
        val en = score(setOf("the", "of", "and", "to", "is", "in", "that", "for", "with", "was"))
        return if (fr >= en) "fr" else "en"
    }

    // ---------------------------------------------------------------------------------------------

    private class Segment(val lines: List<RawLine>, val left: Float, val right: Float, val spacing: Float?) {
        val width get() = (right - left).coerceAtLeast(1f)
    }

    private class Builder {
        val blocks = mutableListOf<TextBlock>()
        private val text = StringBuilder()
        private val spans = mutableListOf<StyleSpan>()
        private var page = 0
        private var figures = mutableListOf<Int>()
        var inParagraph = false; private set
        var lastWasHeading = false; private set
        var lastLine: RawLine? = null; private set
        var lastRight = 0f; private set
        var lastWidth = 1f; private set
        private var headingLevel: BlockType? = null
        private var headingPage = -1
        private var headingText = StringBuilder()

        val endsTerminal: Boolean
            get() = text.isNotEmpty() && text.last() in TERMINAL

        fun addRaw(block: TextBlock) {
            flush()
            blocks += block
        }

        fun pendingFigure(page: Int) {
            figures += page
        }

        fun addHeadingOrSkip(line: RawLine, page: Int, body: Float) {
            // Une légende sous une illustration n'a pas d'intérêt à être isolée : on ne garde que les vrais titres.
            if (line.fontSize >= body * 1.12f) addHeading(line, BlockType.H2, page, null)
        }

        fun addHeading(line: RawLine, level: BlockType, page: Int, prev: RawLine?) {
            val merge = headingLevel == level && headingPage == page && prev != null && lastWasHeading
            if (!merge) {
                flush()
                headingLevel = level
                headingPage = page
                headingText = StringBuilder()
            }
            if (headingText.isNotEmpty()) headingText.append(' ')
            headingText.append(line.text.trim())
            lastWasHeading = true
            inParagraph = false
        }

        fun addLine(line: RawLine, pageIndex: Int, dropCap: String?, segment: Segment) {
            flushHeading()
            if (!inParagraph) {
                page = pageIndex
                inParagraph = true
            }
            var first = true
            if (dropCap != null) text.append(dropCap)
            for (word in line.words) {
                if (word.text.isEmpty()) continue
                if (first) {
                    joinLine(word.text, dropCap != null)
                    first = false
                } else {
                    text.append(' ')
                }
                val start = text.length
                text.append(word.text)
                if (word.bold || word.italic) addSpan(start, text.length, word.bold, word.italic)
            }
            lastLine = line
            lastRight = segment.right
            lastWidth = segment.width
            lastWasHeading = false
        }

        private fun joinLine(next: String, afterDropCap: Boolean) {
            if (text.isEmpty() || afterDropCap) return
            val last = text.last()
            when {
                last == '­' || ((last == '-' || last == '‐') && next.first().isLowerCase()) ->
                    text.setLength(text.length - 1)
                last == '-' || last == '‐' -> Unit
                else -> text.append(' ')
            }
        }

        private fun addSpan(start: Int, end: Int, bold: Boolean, italic: Boolean) {
            val last = spans.lastOrNull()
            if (last != null && last.bold == bold && last.italic == italic && start - last.end <= 1) {
                spans[spans.lastIndex] = last.copy(end = end)
            } else {
                spans += StyleSpan(start, end, bold, italic)
            }
        }

        private fun flushHeading() {
            val level = headingLevel ?: return
            blocks += TextBlock(level, headingText.toString(), headingPage)
            headingLevel = null
        }

        fun flush() {
            flushHeading()
            if (text.isNotEmpty()) {
                blocks += TextBlock(BlockType.PARAGRAPH, normalize(text.toString()), page, spans.toList())
            }
            text.setLength(0)
            spans.clear()
            inParagraph = false
            figures.forEach { blocks += TextBlock(BlockType.FIGURE_LINK, "", it) }
            figures.clear()
        }

        private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
    }

    private fun continuesAcross(out: Builder, line: RawLine, segment: Segment): Boolean {
        val prev = out.lastLine ?: return false
        if (out.lastWasHeading) return false
        val indented = line.x0 - segment.left > 0.7f * line.fontSize
        if (indented || LIST_MARKER.containsMatchIn(line.text)) return false
        val prevShort = out.lastRight - prev.x1 > 0.12f * out.lastWidth
        return !out.endsTerminal || !prevShort
    }

    private fun breakBetween(prev: RawLine, line: RawLine, segment: Segment, docSpacing: Float): Boolean {
        val spacing = segment.spacing ?: docSpacing
        val gap = line.y - prev.y
        if (gap > 1.55f * spacing) return true
        if (LIST_MARKER.containsMatchIn(line.text)) return true
        val indent = line.x0 - segment.left
        val sameIndentAsPrev = abs(line.x0 - prev.x0) < 1.5f
        val shortBy = (segment.right - prev.x1) / segment.width
        if (indent > 0.7f * line.fontSize && !(sameIndentAsPrev && shortBy < 0.12f)) return true
        val prevEnds = prev.text.isNotEmpty() && prev.text.last() in TERMINAL
        return (shortBy > 0.12f && prevEnds) || shortBy > 0.30f
    }

    private fun headingLevel(line: RawLine, prev: RawLine?, body: Float, spacing: Float, boldBody: Boolean): BlockType? {
        val text = line.text.trim()
        if (text.isEmpty() || text.length > 140 || text.none { it.isLetter() }) return null
        val ratio = line.fontSize / body
        if (ratio >= 1.6f) return BlockType.H1
        if (ratio >= 1.3f) return BlockType.H2
        if (ratio >= 1.12f) return BlockType.H3
        val gapBefore = prev == null || line.y - prev.y > 1.55f * spacing
        if (!gapBefore) return null
        if (text.length <= 70 && CHAPTER.matches(text) && text.last() !in ".,;") return BlockType.H1
        val letters = text.filter { it.isLetter() }
        if (text.length <= 60 && letters.length >= 4 && letters.all { it.isUpperCase() }) return BlockType.H2
        val allBold = line.words.all { it.bold }
        if (!boldBody && allBold && text.length <= 90 && text.last() !in ".,;") return BlockType.H3
        return null
    }

    private fun segments(lines: List<RawLine>): List<Segment> {
        if (lines.isEmpty()) return emptyList()
        val groups = mutableListOf<MutableList<RawLine>>(mutableListOf())
        for (line in lines) {
            val last = groups.last().lastOrNull()
            // La lecture remonte vers le haut de la page : on change de colonne.
            if (last != null && line.y < last.y - 2f) groups += mutableListOf<RawLine>()
            groups.last() += line
        }
        val all = lines.filter { it.text.length > 20 }.ifEmpty { lines }
        val fallbackLeft = modeOf(all.map { it.x0 })
        val fallbackRight = percentile(all.map { it.x1 }, 0.9f)
        return groups.map { group ->
            val long = group.filter { it.text.length > 20 }
            val solid = long.size >= 3
            Segment(
                lines = group,
                left = if (solid) modeOf(long.map { it.x0 }) else minOf(fallbackLeft, group.minOf { it.x0 }).let { if (group.minOf { l -> l.x0 } > fallbackLeft + 100f) group.minOf { l -> l.x0 } else it },
                right = if (solid) percentile(long.map { it.x1 }, 0.9f) else fallbackRight,
                spacing = group.zipWithNext { a, b -> b.y - a.y }.filter { it > 0f }.let { if (it.size >= 3) it.sorted()[it.size / 2] else null },
            )
        }
    }

    private fun modeOf(values: List<Float>): Float =
        values.groupingBy { (it / 2f).roundToInt() }.eachCount().maxByOrNull { it.value }?.key?.times(2f) ?: 0f

    private fun percentile(values: List<Float>, p: Float): Float =
        values.sorted().let { it[((it.size - 1) * p).toInt()] }

    private fun bodyFontSize(pages: List<List<RawLine>>): Float {
        val weights = HashMap<Int, Int>()
        pages.forEach { lines ->
            lines.forEach { line ->
                val key = (line.fontSize * 2).roundToInt()
                weights[key] = (weights[key] ?: 0) + line.text.length
            }
        }
        return (weights.maxByOrNull { it.value }?.key ?: 20) / 2f
    }

    private fun medianSpacing(pages: List<List<RawLine>>, body: Float): Float {
        val gaps = pages.flatMap { lines ->
            lines.zipWithNext { a, b -> b.y - a.y }.filter { it > body * 0.8f && it < body * 3f }
        }.sorted()
        return if (gaps.isEmpty()) body * 1.2f else gaps[gaps.size / 2]
    }

    private fun boldShare(pages: List<List<RawLine>>): Float {
        var bold = 0L
        var total = 0L
        pages.forEach { lines ->
            lines.forEach { line ->
                line.words.forEach { word ->
                    total += word.text.length
                    if (word.bold) bold += word.text.length
                }
            }
        }
        return if (total == 0L) 0f else bold.toFloat() / total
    }

    private fun headerKey(line: RawLine): String =
        line.text.lowercase().filter { it.isLetter() }

    /** Numéros de page et titres courants : tout ce qui se répète dans les marges haute et basse. */
    private fun removeRunningHeaders(pages: List<List<RawLine>>, body: Float): List<List<RawLine>> {
        fun inMargin(line: RawLine) = line.y < line.pageHeight * 0.13f || line.y > line.pageHeight * 0.87f
        val counts = HashMap<String, Int>()
        pages.forEach { lines ->
            val seen = HashSet<String>()
            lines.filter(::inMargin).forEach { line ->
                val key = headerKey(line)
                if (key.isNotEmpty() && seen.add(key)) counts[key] = (counts[key] ?: 0) + 1
            }
        }
        return pages.map { lines ->
            lines.filterNot { line ->
                val text = line.text.trim()
                if (text.isEmpty()) return@filterNot true
                if (!inMargin(line)) return@filterNot false
                if (PAGE_NUMBER.matches(text)) return@filterNot true
                (counts[headerKey(line)] ?: 0) >= 2 && line.fontSize <= body * 1.12f && text.length < 120
            }
        }
    }
}

/** Replie casse et accents sans changer la longueur du texte : les indices restent valables. */
fun foldForSearch(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        if (c.code < 128) {
            out.append(c.lowercaseChar())
        } else {
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull() ?: c
            out.append(base.lowercaseChar())
        }
    }
    return out.toString()
}

data class BlockRange(val block: Int, val start: Int, val end: Int)

/**
 * Retrouve un passage dans le texte remis en page, à partir de [fromBlock]. La comparaison ne retient que
 * lettres et chiffres : ponctuation, tirets de césure et espaces peuvent différer d'un mode à l'autre.
 */
fun locatePassage(blocks: List<TextBlock>, fromBlock: Int, quote: String, occurrence: Int = 0, window: Int = 12): List<BlockRange> {
    val needle = foldForSearch(quote).filter { it.isLetterOrDigit() }
    if (needle.isEmpty()) return emptyList()
    val hay = StringBuilder()
    val owner = ArrayList<Long>()
    val first = fromBlock.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
    for (b in first until minOf(blocks.size, first + window)) {
        foldForSearch(blocks[b].text).forEachIndexed { i, c ->
            if (c.isLetterOrDigit()) {
                hay.append(c)
                owner += (b.toLong() shl 32) or i.toLong()
            }
        }
    }
    val first_ = hay.indexOf(needle)
    if (first_ < 0) return emptyList()
    var at = first_
    var skipped = 0
    while (skipped < occurrence) {
        val next = hay.indexOf(needle, at + needle.length)
        if (next < 0) break
        at = next
        skipped++
    }
    val ranges = LinkedHashMap<Int, IntArray>()
    for (k in at until at + needle.length) {
        val b = (owner[k] shr 32).toInt()
        val i = owner[k].toInt()
        val r = ranges.getOrPut(b) { intArrayOf(i, i + 1) }
        r[1] = i + 1
    }
    return ranges.map { (b, r) -> BlockRange(b, r[0], r[1]) }
}

/** Combien de fois [text] apparaît sur la page de ce bloc avant la position donnée. */
fun occurrencesBefore(blocks: List<TextBlock>, block: Int, offset: Int, text: String): Int {
    val needle = foldForSearch(text)
    if (needle.isEmpty()) return 0
    fun count(s: String): Int {
        var n = 0
        var at = s.indexOf(needle)
        while (at >= 0) {
            n++
            at = s.indexOf(needle, at + needle.length)
        }
        return n
    }
    val page = blocks[block].page
    val earlier = (0 until block).filter { blocks[it].page == page }.sumOf { count(foldForSearch(blocks[it].text)) }
    return earlier + count(foldForSearch(blocks[block].text).take(offset))
}
