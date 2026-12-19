package app.readabook.pdf

import app.readabook.data.BlockType
import app.readabook.data.TextBlock
import app.readabook.data.formatPages
import app.readabook.data.parsePages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutAnalyzerTest {

    private fun line(text: String, y: Float, x0: Float = 72f, x1: Float = 520f, size: Float = 11f, italic: Boolean = false) =
        RawLine(text.split(" ").map { RawWord(it, italic = italic) }, x0, x1, y, size, 842f)

    /** Une page de texte courant, pour que la taille du corps de texte soit bien identifiée. */
    private fun filler(startY: Float, count: Int = 6) = List(count) { i ->
        line("ligne de corps de texte assez longue pour remplir toute la largeur $i", startY + i * 14f)
    }

    @Test
    fun `recolle les mots coupes en fin de ligne`() {
        val blocks = LayoutAnalyzer.analyze(
            listOf(listOf(line("Il aimait la littéra-", 200f), line("ture et les voyages.", 214f, x1 = 300f))),
        )
        assertEquals("Il aimait la littérature et les voyages.", blocks.single().text)
    }

    @Test
    fun `garde le tiret d un mot compose`() {
        val blocks = LayoutAnalyzer.analyze(
            listOf(listOf(line("Il partit pour Saint-", 200f), line("Malo au matin.", 214f, x1 = 300f))),
        )
        assertEquals("Il partit pour Saint-Malo au matin.", blocks.single().text)
    }

    @Test
    fun `un retrait de premiere ligne ouvre un paragraphe`() {
        val lines = filler(200f, 4) + line("Un nouveau paragraphe commence ici avec un retrait bien net.", 256f, x0 = 90f) +
            filler(270f, 3)
        val blocks = LayoutAnalyzer.analyze(listOf(lines))
        assertEquals(2, blocks.size)
        assertTrue(blocks[1].text.startsWith("Un nouveau paragraphe"))
    }

    @Test
    fun `une ligne courte terminee par un point ferme le paragraphe`() {
        val lines = filler(200f, 3) + line("Fin du paragraphe.", 242f, x1 = 200f) + filler(256f, 3)
        assertEquals(2, LayoutAnalyzer.analyze(listOf(lines)).size)
    }

    @Test
    fun `retire numeros de page et titres courants`() {
        val pages = (1..5).map { n ->
            listOf(line("LE TITRE DU LIVRE", 40f, x1 = 300f)) + filler(120f) + line("$n", 810f, x0 = 290f, x1 = 300f)
        }
        val text = LayoutAnalyzer.analyze(pages).joinToString(" ") { it.text }
        assertFalse(text.contains("TITRE"))
        // Le texte de remplissage finit par « largeur 5 » : un numéro de page resté là donnerait « largeur 5 5 ».
        assertTrue(text.endsWith("largeur 5"))
    }

    @Test
    fun `retire un titre courant de chapitre present sur deux pages seulement`() {
        val pages = (1..2).map { listOf(line("Chapitre 1 — Le phare", 50f, x1 = 300f, size = 9f)) + filler(120f) }
        val text = LayoutAnalyzer.analyze(pages).joinToString(" ") { it.text }
        assertFalse(text.contains("phare"))
    }

    @Test
    fun `un paragraphe se poursuit sur la page suivante`() {
        val first = filler(120f) + line("et la phrase se termine sur la page", 204f)
        val second = listOf(line("suivante sans aucune rupture.", 120f, x1 = 300f)) + filler(134f)
        val blocks = LayoutAnalyzer.analyze(listOf(first, second))
        assertTrue(blocks.first().text.contains("sur la page suivante sans aucune rupture."))
        assertEquals(0, blocks.first().page)
    }

    @Test
    fun `reconnait les titres a leur taille`() {
        val lines = listOf(line("Chapitre 1", 100f, x1 = 200f, size = 22f)) + filler(160f)
        val blocks = LayoutAnalyzer.analyze(listOf(lines))
        assertEquals(BlockType.H1, blocks.first().type)
        assertEquals("Chapitre 1", blocks.first().text)
    }

    @Test
    fun `conserve l italique`() {
        val blocks = LayoutAnalyzer.analyze(listOf(listOf(line("Une phrase en italique.", 200f, italic = true))))
        assertTrue(blocks.single().spans.single().italic)
    }

    @Test
    fun `la recherche ignore accents et casse sans decaler les indices`() {
        val folded = foldForSearch("Été À Noël")
        assertEquals("ete a noel", folded)
        assertEquals("Été À Noël".length, folded.length)
    }

    @Test
    fun `retrouve un passage malgre cesure et ponctuation`() {
        val blocks = listOf(
            TextBlock(BlockType.PARAGRAPH, "Il aimait la littérature, et les voyages.", 0),
            TextBlock(BlockType.PARAGRAPH, "Le phare brillait au loin.", 0),
        )
        val ranges = locatePassage(blocks, 0, "la littéra ture et les voyages. Le phare")
        assertEquals(listOf(0, 1), ranges.map { it.block })
        assertEquals("la littérature, et les voyages", blocks[0].text.substring(ranges[0].start, ranges[0].end))
        assertEquals("Le phare", blocks[1].text.substring(ranges[1].start, ranges[1].end))
    }

    @Test
    fun `comprend une liste de pages`() {
        assertEquals(listOf(11..11, 29..34), parsePages("12, 30-35, abc", 100))
        assertEquals("12, 30–35", formatPages(listOf(11..11, 29..34)))
        assertEquals(listOf(98..99), parsePages("99-500", 100))
    }

    @Test
    fun `recolle les lignes extraites du pdf`() {
        assertEquals("la littérature et les voyages", cleanPdfText("la littéra-\r\nture et les\r\nvoyages"))
    }

    @Test
    fun `compte les occurrences precedentes sur la page`() {
        val blocks = listOf(
            TextBlock(BlockType.PARAGRAPH, "Autre page : ses amis.", 0),
            TextBlock(BlockType.PARAGRAPH, "Il pose ses lunettes.", 1),
            TextBlock(BlockType.PARAGRAPH, "Elle prend ses clés et ses gants.", 1),
        )
        assertEquals(1, occurrencesBefore(blocks, 2, 11, "ses"))
        assertEquals(2, occurrencesBefore(blocks, 2, 25, "ses"))
    }
}
