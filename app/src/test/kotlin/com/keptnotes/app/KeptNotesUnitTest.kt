package com.keptnotes.app

import com.keptnotes.app.data.remote.KeptApiClient
import com.keptnotes.app.data.remote.KeptBootstrapResponse
import com.keptnotes.app.domain.model.KeptColorPalette
import com.keptnotes.app.domain.model.NoteHtmlConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeptNotesUnitTest {
    @Test
    fun htmlToPlainText_convertsParagraphsAndEntities() {
        val html = "<p>Buy milk &amp; eggs</p><p>Call &lt;Dr. Smith&gt;</p>"
        val plain = NoteHtmlConverter.htmlToPlainText(html)
        assertEquals("Buy milk & eggs\nCall <Dr. Smith>", plain)
    }

    @Test
    fun plainTextToHtml_wrapsLinesInParagraphs() {
        val html = NoteHtmlConverter.plainTextToHtml("Line 1\nLine 2 & more")
        assertEquals("<p>Line 1</p><p>Line 2 &amp; more</p>", html)
    }

    @Test
    fun colorPalette_detectsDarkAndDefaultColors() {
        assertNull(KeptColorPalette.parseHexColor(""))
        assertNull(KeptColorPalette.parseHexColor("#ffffff"))
        assertNotNull(KeptColorPalette.parseHexColor("#fef7cb"))
        assertFalse(KeptColorPalette.isDarkColor("#fef7cb"))
        assertTrue(KeptColorPalette.isDarkColor("#1b2d4a"))
    }

    @Test
    fun apiClient_normalizesUrlsAndParsesBootstrap() {
        val client = KeptApiClient()
        assertEquals("http://192.168.1.50:6767", client.normalizeUrl("192.168.1.50:6767/"))
        assertEquals("http://my-nas:6767", client.normalizeUrl("http://my-nas:6767/"))

        val sampleJson = """
            {
              "notes": [
                {
                  "id": 42,
                  "syncId": "note-abc-123",
                  "noteTitle": "Groceries",
                  "noteBody": "<p>Weekly run</p>",
                  "bgColor": "#fff8b8",
                  "isCbox": true,
                  "checkBoxes": [
                    {"id": 1, "data": "Coffee", "done": false, "indentLevel": 0},
                    {"id": 2, "data": "Oat milk", "done": true, "indentLevel": 1}
                  ],
                  "labels": ["Home", "Shopping"],
                  "pinned": true,
                  "archived": false,
                  "trashed": false,
                  "sortOrder": 1700000000000
                }
              ],
              "cursor": 7,
              "serverTime": 1700000000500
            }
        """.trimIndent()

        val parsed = client.json.decodeFromString<KeptBootstrapResponse>(sampleJson)
        assertEquals(1, parsed.notes.size)
        val note = parsed.notes.first()
        assertEquals(42L, note.id)
        assertEquals("Groceries", note.noteTitle)
        assertTrue(note.isCbox)
        assertEquals(2, note.checkBoxes.size)
        assertEquals("Oat milk", note.checkBoxes[1].data)
        assertTrue(note.checkBoxes[1].done)
        assertEquals(1, note.checkBoxes[1].indentLevel)
        assertEquals(listOf("Home", "Shopping"), note.labels)
    }
}
