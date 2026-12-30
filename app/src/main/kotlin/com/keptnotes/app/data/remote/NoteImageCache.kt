package com.keptnotes.app.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.keptnotes.app.data.local.PreferencesRepository
import com.keptnotes.app.domain.model.NoteImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Loads and disk-caches note images (both local attached photos and authenticated
 * Kept NAS images from `/api/uploads/images/...` using LAN/Tailscale failover).
 */
class NoteImageCache(
    private val context: Context,
    private val preferences: PreferencesRepository,
    private val api: KeptApiClient,
) {
    private val cacheDir: File
        get() = File(context.cacheDir, "kept_images").apply { mkdirs() }

    private val localAttachmentsDir: File
        get() = File(context.filesDir, "note_images").apply { mkdirs() }

    @Volatile
    private var cachedEndpoint: ResolvedEndpoint? = null

    suspend fun copyPickedUriToLocal(uri: Uri): NoteImage? = withContext(Dispatchers.IO) {
        runCatching {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val ext = when {
                mime.contains("png", ignoreCase = true) -> "png"
                mime.contains("webp", ignoreCase = true) -> "webp"
                mime.contains("gif", ignoreCase = true) -> "gif"
                else -> "jpg"
            }
            val id = "img-${UUID.randomUUID()}"
            val outFile = File(localAttachmentsDir, "$id.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext null

            NoteImage(
                id = id,
                dataUrl = "",
                name = outFile.name,
                placement = "top",
                localPath = outFile.absolutePath,
            )
        }.getOrNull()
    }

    suspend fun loadBitmap(image: NoteImage, maxDimension: Int = 960): Bitmap? = withContext(Dispatchers.IO) {
        // 1. Check local file first (newly attached photo or already-saved file)
        if (image.localPath.isNotBlank()) {
            val localFile = File(image.localPath)
            if (localFile.exists()) {
                decodeSampledBitmap(localFile, maxDimension)?.let { return@withContext it }
            }
        }

        val url = image.dataUrl.trim()
        if (url.isEmpty()) return@withContext null

        // 2. Check disk cache
        val cacheFile = File(cacheDir, "${sha256Short(url)}.bin")
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            decodeSampledBitmap(cacheFile, maxDimension)?.let { return@withContext it }
        }

        // 3. Download from Kept NAS with Bearer token (with LAN ↔ Tailscale failover)
        val prefs = preferences.current()
        if (!prefs.isSignedIn && !url.startsWith("http")) return@withContext null

        val endpoint = cachedEndpoint ?: api.resolveReachableEndpoint(
            lanUrl = prefs.lanUrl,
            tailscaleUrl = prefs.tailscaleUrl,
            preferredRoute = prefs.activeRoute,
        ).getOrNull()?.also { cachedEndpoint = it }
            ?: return@withContext null

        val downloaded = api.downloadImageBytes(endpoint, prefs.authToken, url).getOrNull()
            ?: run {
                // Retry once by re-resolving endpoint in case device switched LAN <-> Tailscale
                cachedEndpoint = null
                val fresh = api.resolveReachableEndpoint(prefs.lanUrl, prefs.tailscaleUrl, "").getOrNull()
                    ?.also { cachedEndpoint = it }
                    ?: return@withContext null
                api.downloadImageBytes(fresh, prefs.authToken, url).getOrNull()
            }
            ?: return@withContext null

        runCatching { cacheFile.writeBytes(downloaded) }
        decodeSampledBitmap(cacheFile, maxDimension)
    }

    private fun decodeSampledBitmap(file: File, maxDimension: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val rawW = opts.outWidth
        val rawH = opts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sample = 1
        while (rawW / sample > maxDimension * 2 || rawH / sample > maxDimension * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, decodeOpts) }.getOrNull()
    }

    private fun sha256Short(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}
