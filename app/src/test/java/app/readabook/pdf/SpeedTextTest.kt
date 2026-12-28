package app.readabook.pdf

import app.readabook.data.BlockType
import app.readabook.data.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTextTest {

    private fun p(text: String) = TextBlock(BlockType.PARAGRAPH, text, 0)

    @Test
    fun `la ponctuation isolee reste avec son mot`() {
        val words = speedWords("« Bonjour ! » dit-il — enfin.")
        assertEquals(listOf("« Bonjour ! »", "dit-il", "— enfin."), words.map { it.text })
    }

    @Test
    fun `espaces insecables et positions dans le texte`() {
        val text = "Quoi\u00A0? Rien\u202F!"
        val words = speedWords(text)
        assertEquals(2, words.size)
        words.forEach { assertEquals(it.text, text.substring(it.start, it.end)) }
    }

    @Test
    fun `un mot trop long passe en morceaux`() {
        val words = speedWords("anticonstitutionnellement https://exemple.fr/une/page/longue")
        assertEquals("anticonstitu-", words[0].text)
        assertEquals("tionnellement", words[1].text)
        assertTrue(words.all { it.text.length <= 19 })
    }

    @Test
    fun `lettre pivot`() {
        assertEquals(0, pivotIndex("à"))
        assertEquals(1, pivotIndex("mer"))
        assertEquals(2, pivotIndex("lecture"))
        assertEquals(4, pivotIndex("« Bonjour"))
        assertEquals(3, pivotIndex("l'arbre"))
    }

    @Test
    fun `pauses aux fins de phrase mais pas aux abreviations`() {
        val words = speedWords("M. Dupont partit. Il revint, puis dormit")
        assertFalse(words[0].endsSentence)
        assertTrue(words[2].endsSentence)
        assertTrue(words[2].weight > words[1].weight)
        assertTrue(words[4].weight > words[3].weight)
    }

    @Test
    fun `parcours du livre en sautant les images`() {
        val text = SpeedText(listOf(p("Un deux."), TextBlock(BlockType.PAGE_IMAGE, "", 1), p("Trois quatre cinq six sept. Huit.")))
        assertEquals(8, text.wordCount)
        assertEquals(SpeedPos(2, 0), text.next(SpeedPos(0, 1)))
        assertEquals(SpeedPos(0, 1), text.previous(SpeedPos(2, 0)))
        assertEquals(SpeedPos(2, 0), text.startAt(1))
        assertNull(text.next(SpeedPos(2, 5)))
        assertEquals(6, text.wordsLeft(SpeedPos(2, 0)))
        assertEquals(SpeedPos(2, 5), text.nextSentence(SpeedPos(2, 1)))
        assertEquals(SpeedPos(2, 0), text.previousSentence(SpeedPos(2, 4)))
        assertEquals(SpeedPos(0, 0), text.previousSentence(SpeedPos(2, 1)))
    }

    @Test
    fun `livre sans texte`() {
        assertNull(SpeedText(listOf(TextBlock(BlockType.PAGE_IMAGE, "", 0))).startAt(0))
    }
}
