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
    fun plainTextToHtml_preservesInlineImages() {
        val originalHtml = "<p>Old text</p><p><img src=\"/api/uploads/images/photo-123.jpg\"></p>"
        val updated = NoteHtmlConverter.plainTextToHtml("New text", preserveInlineImgHtmlFrom = originalHtml)
        assertTrue(updated.contains("<p>New text</p>"))
        assertTrue(updated.contains("/api/uploads/images/photo-123.jpg"))
        assertEquals(listOf("/api/uploads/images/photo-123.jpg"), NoteHtmlConverter.extractInlineImageUrls(updated))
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
                  "noteBody": "<p>Weekly run</p><p><img src=\"/api/uploads/images/inline-pic.png\"></p>",
                  "bgColor": "#fff8b8",
                  "images": [
                    {"id": "img-1", "dataUrl": "/api/uploads/images/attached-pic.jpg", "name": "receipt.jpg", "placement": "top"}
                  ],
                  "isCbox": true,
                  "checkBoxes": [
                    {"id": 1, "data": "Coffee", "done": false, "indentLevel": 0},
                    {"id": 2, "data": "Oat milk", "done": true, "indentLevel": 1}
                  ],
                  "labels": [
                    {"id": 1, "name": "Home", "added": true},
                    {"id": 2, "name": "Shopping", "added": true},
                    {"id": 3, "name": "Removed", "added": false}
                  ],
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
        val boxes = note.parsedCheckboxes()
        assertEquals(2, boxes.size)
        assertEquals("Oat milk", boxes[1].data)
        assertTrue(boxes[1].done)
        assertEquals(1, boxes[1].indentLevel)
        assertEquals(listOf("Home", "Shopping"), note.parsedLabels())
        val imgs = note.parsedImages()
        assertEquals(2, imgs.size)
        assertEquals("/api/uploads/images/attached-pic.jpg", imgs[0].dataUrl)
        assertEquals("/api/uploads/images/inline-pic.png", imgs[1].dataUrl)
    }
}
