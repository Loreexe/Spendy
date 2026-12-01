package com.loreexe.spendy.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun keepsShortNotesUnchanged() {
        val body = "# Correzioni\n\n- Sistemato il saldo."
        assertEquals(body, ReleaseNotes.preview(body))
    }

    @Test
    fun truncatesLongNotesAtALineBoundary() {
        val body = (1..80).joinToString("\n") { "Riga $it della release" }
        val preview = ReleaseNotes.preview(body)
        assertTrue(preview.length <= ReleaseNotes.PREVIEW_LIMIT + 1)
        assertTrue(preview.endsWith("…"))
        assertTrue(preview.startsWith("Riga 1 della release"))
    }

    @Test
    fun parsesHeadingsBulletsParagraphsAndCode() {
        val blocks = ReleaseNotes.blocks(
            """
            # Titolo
            ## Sezione
            - primo punto

            testo semplice
            ```
            val x = 1
            ```
            """.trimIndent(),
        )
        assertEquals(5, blocks.size)
        assertTrue(blocks[0] is ReleaseNoteBlock.Heading)
        assertTrue(blocks[1] is ReleaseNoteBlock.Heading)
        assertTrue(blocks[2] is ReleaseNoteBlock.Bullet)
        assertTrue(blocks[3] is ReleaseNoteBlock.Paragraph)
        assertTrue(blocks[4] is ReleaseNoteBlock.Code)
    }

    @Test
    fun joinsWrappedLinesAndNumberedLists() {
        val blocks = ReleaseNotes.blocks(
            """
            1. **Esporta** l'archivio
               dalle Impostazioni.

            Un paragrafo
            su due righe.
            """.trimIndent(),
        )
        assertEquals(2, blocks.size)
        val numbered = blocks[0] as ReleaseNoteBlock.Numbered
        assertEquals(1, numbered.number)
        assertEquals("**Esporta** l'archivio dalle Impostazioni.", numbered.text)
        val paragraph = blocks[1] as ReleaseNoteBlock.Paragraph
        assertEquals("Un paragrafo su due righe.", paragraph.text)
    }

    @Test
    fun emptyOrBlankNotesHaveNoBlocks() {
        assertTrue(ReleaseNotes.blocks("").isEmpty())
        assertTrue(ReleaseNotes.blocks("\n\n").isEmpty())
    }
}
