package com.keptnotes.app.domain.model

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

@Serializable
data class ChecklistItem(
    val id: Long,
    val data: String,
    val done: Boolean = false,
    val indentLevel: Int = 0,
)

@Serializable
data class NoteImage(
    val id: String,
    val dataUrl: String = "",
    val name: String = "",
    val placement: String = "top",
    val localPath: String = "",
)

data class KeptNote(
    val localId: String,
    val remoteId: Long? = null,
    val syncId: String,
    val title: String = "",
    val bodyText: String = "",
    val bodyHtml: String = "",
    val bgColor: String = "",
    val bgImage: String = "",
    val pattern: String = "",
    val isChecklist: Boolean = false,
    val checkBoxes: List<ChecklistItem> = emptyList(),
    val images: List<NoteImage> = emptyList(),
    val labels: List<String> = emptyList(),
    val binder: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val locked: Boolean = false,
    val sortOrder: Long = System.currentTimeMillis(),
    val createdAt: String = "",
    val updatedAt: String = "",
    val dirty: Boolean = false,
    val pendingDelete: Boolean = false,
)

data class KeptColorOption(
    val name: String,
    val hex: String,
    val argb: Long,
    val isDark: Boolean,
) {
    val color: Color get() = Color(argb)
}

/**
 * Curated official Kept palette matching `shared/note-appearance.json` from ericerkz/kept.
 */
object KeptColorPalette {
    val options: List<KeptColorOption> = listOf(
        KeptColorOption("Default", "", 0x00000000L, false),
        KeptColorOption("Cream", "#fef7cb", 0xFFFEF7CBL, false),
        KeptColorOption("Butter", "#fff8b8", 0xFFFFF8B8L, false),
        KeptColorOption("Sunflower", "#ffd84d", 0xFFFFD84DL, false),
        KeptColorOption("Pale green", "#e6f4d7", 0xFFE6F4D7L, false),
        KeptColorOption("Sage", "#d4e2c6", 0xFFD4E2C6L, false),
        KeptColorOption("Seafoam", "#bfeedb", 0xFFBFEEDBL, false),
        KeptColorOption("Cyan", "#cbf0f8", 0xFFCBF0F8L, false),
        KeptColorOption("Pale blue", "#d2e3fc", 0xFFD2E3FCL, false),
        KeptColorOption("Periwinkle", "#abc4ff", 0xFFABC4FFL, false),
        KeptColorOption("Lilac", "#e8d7ff", 0xFFE8D7FFL, false),
        KeptColorOption("Blush", "#f2d7dc", 0xFFF2D7DCL, false),
        KeptColorOption("Coral", "#ffc2b0", 0xFFFFC2B0L, false),
        KeptColorOption("Peach", "#fedcbb", 0xFFFEDCBBL, false),
        KeptColorOption("Fog", "#e3e8ec", 0xFFE3E8ECL, false),
        KeptColorOption("Oat", "#efe4d2", 0xFFEFE4D2L, false),
        KeptColorOption("Slate", "#334155", 0xFF334155L, true),
        KeptColorOption("Navy", "#1b2d4a", 0xFF1B2D4AL, true),
        KeptColorOption("Forest", "#194a1a", 0xFF194A1AL, true),
        KeptColorOption("Plum", "#4a1a2e", 0xFF4A1A2EL, true),
        KeptColorOption("Oxblood", "#5b2121", 0xFF5B2121L, true),
        KeptColorOption("Ink", "#0f172a", 0xFF0F172AL, true),
    )

    fun parseHexColor(hex: String?): Color? {
        val cleaned = hex?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.equals("#ffffff", ignoreCase = true)) return null
        val normalized = if (cleaned.startsWith("#")) cleaned.substring(1) else cleaned
        if (normalized.length != 6) return null
        val rgb = normalized.toLongOrNull(16) ?: return null
        return Color(0xFF000000L or rgb)
    }

    fun isDarkColor(hex: String?): Boolean {
        val cleaned = hex?.trim().orEmpty().removePrefix("#")
        if (cleaned.length != 6) return false
        val rgb = cleaned.toIntOrNull(16) ?: return false
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return luma < 128.0
    }
}

object NoteHtmlConverter {
    private val blockBreakRegex = Regex("</(p|div|li|h[1-6]|blockquote|pre)>|<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("<[^>]+>")
    private val imgTagRegex = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val imgSrcRegex = Regex("src\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val multiNewlineRegex = Regex("\\n{3,}")

    fun extractInlineImageUrls(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        return imgTagRegex.findAll(html).mapNotNull { match ->
            imgSrcRegex.find(match.value)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct().toList()
    }

    fun htmlToPlainText(html: String): String {
        if (html.isBlank()) return ""
        val withBreaks = blockBreakRegex.replace(html, "\n")
        val stripped = tagRegex.replace(withBreaks, "")
        val decoded = stripped
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("\r\n", "\n")
        return multiNewlineRegex.replace(decoded, "\n\n").trim()
    }

    fun plainTextToHtml(plain: String, preserveInlineImgHtmlFrom: String = ""): String {
        val textHtml = if (plain.isBlank()) {
            ""
        } else {
            val escaped = plain
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
            escaped
                .split("\n")
                .joinToString("") { line ->
                    if (line.isEmpty()) "<p><br></p>" else "<p>$line</p>"
                }
        }
        if (preserveInlineImgHtmlFrom.isBlank()) return textHtml
        val preservedImgs = imgTagRegex.findAll(preserveInlineImgHtmlFrom).map { it.value }.toList()
        if (preservedImgs.isEmpty()) return textHtml
        return textHtml + preservedImgs.joinToString("") { "<p>$it</p>" }
    }
}
