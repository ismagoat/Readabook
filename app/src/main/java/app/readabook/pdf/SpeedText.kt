package app.readabook.pdf

import app.readabook.data.BlockType
import app.readabook.data.ReflowDoc
import app.readabook.data.TextBlock

/**
 * Un mot de la lecture éclair. [start] et [end] le situent dans le texte de son bloc ;
 * [weight] est sa durée relative : on s'attarde sur les mots longs et les fins de phrase.
 */
data class SpeedWord(val text: String, val start: Int, val end: Int, val weight: Float, val endsSentence: Boolean)

data class SpeedPos(val block: Int, val word: Int)

private const val LONGEST = 18
private const val CHUNK = 12
private const val OPENERS = "«“\"‘([{—–-"
private const val CLOSERS = "»”\"’')]} "

/** Découpe un paragraphe en mots, ponctuation comprise : « mot ! » reste d'un seul tenant. */
fun speedWords(text: String, lastWordPause: Float = 0.6f): List<SpeedWord> {
    val ranges = ArrayList<IntArray>()
    var pending = -1
    var i = 0
    while (i < text.length) {
        if (text[i].isWhitespace()) {
            i++
            continue
        }
        val start = i
        while (i < text.length && !text[i].isWhitespace()) i++
        val hasLetters = (start until i).any { text[it].isLetterOrDigit() }
        when {
            hasLetters -> {
                ranges += intArrayOf(if (pending >= 0) pending else start, i)
                pending = -1
            }
            text[start] in OPENERS || ranges.isEmpty() -> if (pending < 0) pending = start
            else -> ranges.last()[1] = i
        }
    }
    val words = ArrayList<SpeedWord>(ranges.size)
    for ((start, end) in ranges.map { it[0] to it[1] }) {
        var from = start
        // Un mot interminable (adresse web, mot composé) ne tiendrait pas à l'écran : il passe en morceaux.
        while (end - from > LONGEST) {
            val natural = (from + 4 until from + LONGEST - 1).lastOrNull { text[it] in "-/_—–" }
            val cut = natural?.plus(1) ?: (from + CHUNK)
            words += word(text.substring(from, cut) + if (natural == null) "-" else "", from, cut)
            from = cut
        }
        words += word(text.substring(from, end), from, end)
    }
    if (words.isNotEmpty()) {
        val last = words.last()
        words[words.lastIndex] = last.copy(weight = maxOf(last.weight, 1.8f) + lastWordPause, endsSentence = true)
    }
    return words
}

private fun word(text: String, start: Int, end: Int): SpeedWord {
    val letters = text.count { it.isLetterOrDigit() }
    val last = text.trimEnd { it in CLOSERS || it.isWhitespace() }.lastOrNull()
    // « M. », « J. » : une abréviation ne termine pas la phrase.
    val abbreviation = last == '.' && letters <= 2 && text.firstOrNull { it.isLetter() }?.isUpperCase() == true
    val sentence = last != null && last in ".!?…" && !abbreviation
    val pause = when {
        sentence -> 1.2f
        last != null && last in ",;:" -> 0.5f
        else -> 0f
    }
    return SpeedWord(text, start, end, 1f + 0.05f * (letters - 6).coerceIn(0, 10) + pause, sentence)
}

/**
 * Lettre sur laquelle l'œil se pose pour reconnaître le mot d'un coup : un peu avant le milieu.
 * C'est elle qui est en rouge et qui ne bouge jamais à l'écran.
 */
fun pivotIndex(text: String): Int {
    val letters = text.indices.filter { text[it].isLetterOrDigit() }
    if (letters.isEmpty()) return (text.length - 1).coerceAtLeast(0) / 2
    val rank = when (letters.size) {
        1 -> 0
        in 2..5 -> 1
        in 6..9 -> 2
        in 10..13 -> 3
        else -> 4
    }
    return letters[rank]
}

/** Le livre vu comme une suite de mots. À construire hors du fil principal. */
class SpeedText(private val blocks: List<TextBlock>) {
    constructor(doc: ReflowDoc) : this(doc.blocks)

    private val before = IntArray(blocks.size + 1)
    private val cache = HashMap<Int, List<SpeedWord>>()

    /** Durée moyenne d'un mot : elle permet à la vitesse affichée d'être la vitesse réelle, pauses comprises. */
    val meanWeight: Float
    val wordCount: Int get() = before.last()

    init {
        var weight = 0.0
        blocks.indices.forEach { i ->
            val words = split(i)
            before[i + 1] = before[i] + words.size
            words.forEach { weight += it.weight }
        }
        meanWeight = if (wordCount == 0) 1f else (weight / wordCount).toFloat()
    }

    private fun split(block: Int): List<SpeedWord> {
        val b = blocks[block]
        return when (b.type) {
            BlockType.PARAGRAPH -> speedWords(b.text)
            BlockType.H1, BlockType.H2, BlockType.H3 -> speedWords(b.text, lastWordPause = 1.6f)
            BlockType.PAGE_IMAGE, BlockType.FIGURE_LINK -> emptyList()
        }
    }

    fun words(block: Int): List<SpeedWord> {
        cache[block]?.let { return it }
        if (cache.size > 16) cache.clear()
        return split(block).also { cache[block] = it }
    }

    fun word(pos: SpeedPos): SpeedWord = words(pos.block)[pos.word]

    fun wordsLeft(pos: SpeedPos): Int = wordCount - before[pos.block] - pos.word

    private fun count(block: Int) = before[block + 1] - before[block]

    /** Premier mot à partir de [block] ; à défaut, le dernier passage lisible avant lui. */
    fun startAt(block: Int): SpeedPos? {
        if (wordCount == 0) return null
        val from = block.coerceIn(0, blocks.lastIndex)
        val found = (from..blocks.lastIndex).firstOrNull { count(it) > 0 } ?: (from downTo 0).first { count(it) > 0 }
        return SpeedPos(found, 0)
    }

    fun next(pos: SpeedPos): SpeedPos? {
        if (pos.word + 1 < count(pos.block)) return pos.copy(word = pos.word + 1)
        return (pos.block + 1..blocks.lastIndex).firstOrNull { count(it) > 0 }?.let { SpeedPos(it, 0) }
    }

    fun previous(pos: SpeedPos): SpeedPos? {
        if (pos.word > 0) return pos.copy(word = pos.word - 1)
        return (pos.block - 1 downTo 0).firstOrNull { count(it) > 0 }?.let { SpeedPos(it, count(it) - 1) }
    }

    fun nextSentence(pos: SpeedPos): SpeedPos {
        var p = pos
        while (!word(p).endsSentence) p = next(p) ?: return p
        return next(p) ?: p
    }

    /** Début de la phrase en cours, ou de la précédente si l'on vient à peine de la commencer. */
    fun previousSentence(pos: SpeedPos): SpeedPos {
        fun sentenceStart(from: SpeedPos): SpeedPos {
            var p = from
            while (true) {
                val q = previous(p) ?: return p
                if (word(q).endsSentence) return p
                p = q
            }
        }
        val start = sentenceStart(pos)
        val read = wordsLeft(start) - wordsLeft(pos)
        return if (read > 3) start else sentenceStart(previous(start) ?: return start)
    }
}
