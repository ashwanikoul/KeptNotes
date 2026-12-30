package com.keptnotes.app.data.remote

import com.keptnotes.app.domain.model.ChecklistItem
import com.keptnotes.app.domain.model.NoteHtmlConverter
import com.keptnotes.app.domain.model.NoteImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.zip.GZIPInputStream

@Serializable
data class KeptLoginRequest(
    val username: String,
    val password: String,
    val totpToken: String? = null,
)

@Serializable
data class KeptUserDto(
    val id: Long = 0L,
    val username: String = "",
    val displayName: String = "",
)

@Serializable
data class KeptLoginResponse(
    val token: String = "",
    val user: KeptUserDto? = null,
    val error: String? = null,
    val requires2FA: Boolean = false,
)

@Serializable
data class KeptLabelWriteDto(
    val id: Long? = null,
    val name: String,
    val added: Boolean = true,
)

@Serializable
data class KeptLabelResponse(
    val id: Long = 0L,
    val name: String = "",
)

@Serializable
data class KeptImageWriteDto(
    val id: String,
    val dataUrl: String,
    val name: String = "",
    val placement: String = "top",
)

@Serializable
data class KeptImageUploadResponse(
    val url: String = "",
    val name: String = "",
    val size: Long = 0L,
    val type: String = "",
)

@Serializable
data class KeptNoteWriteDto(
    val id: Long? = null,
    val syncId: String = "",
    val noteTitle: String = "",
    val noteBody: String = "",
    val bgColor: String = "",
    val bgImage: String = "",
    val pattern: String = "",
    val checkBoxes: List<ChecklistItem> = emptyList(),
    val images: List<KeptImageWriteDto> = emptyList(),
    val isCbox: Boolean = false,
    val labels: List<KeptLabelWriteDto> = emptyList(),
    val binder: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val locked: Boolean = false,
    val sortOrder: Long = 0L,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Serializable
data class KeptNoteReadDto(
    val id: Long? = null,
    val syncId: String = "",
    val noteTitle: String = "",
    val noteBody: String = "",
    val bgColor: String = "",
    val bgImage: String = "",
    val pattern: String = "",
    val checkBoxes: List<JsonElement> = emptyList(),
    val images: List<JsonElement> = emptyList(),
    val isCbox: Boolean = false,
    val labels: List<JsonElement> = emptyList(),
    val binder: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val locked: Boolean = false,
    val sortOrder: Double = 0.0,
    val createdAt: String = "",
    val updatedAt: String = "",
) {
    fun parsedLabels(): List<String> = labels.mapNotNull { elem ->
        when (elem) {
            is JsonPrimitive -> elem.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            is JsonObject -> {
                val added = elem["added"]?.jsonPrimitive?.booleanOrNull
                if (added == false) null
                else elem["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
            else -> null
        }
    }.distinct()

    fun parsedCheckboxes(): List<ChecklistItem> = checkBoxes.mapIndexedNotNull { idx, elem ->
        val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
        val idVal = obj["id"]?.jsonPrimitive?.longOrNull
            ?: obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            ?: (idx + 1L)
        val dataVal = obj["data"]?.jsonPrimitive?.contentOrNull ?: ""
        val doneVal = obj["done"]?.jsonPrimitive?.booleanOrNull ?: false
        val indentVal = obj["indentLevel"]?.jsonPrimitive?.intOrNull ?: 0
        ChecklistItem(
            id = idVal,
            data = dataVal,
            done = doneVal,
            indentLevel = indentVal.coerceIn(0, 3),
        )
    }

    fun parsedImages(): List<NoteImage> {
        val fromArray = images.mapIndexedNotNull { idx, elem ->
            when (elem) {
                is JsonPrimitive -> {
                    val url = elem.contentOrNull?.trim().orEmpty()
                    if (url.isEmpty()) null else NoteImage(id = "img-$idx", dataUrl = url)
                }
                is JsonObject -> {
                    val url = elem["dataUrl"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: elem["url"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: ""
                    if (url.isEmpty()) null
                    else NoteImage(
                        id = elem["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "img-$idx",
                        dataUrl = url,
                        name = elem["name"]?.jsonPrimitive?.contentOrNull ?: "",
                        placement = elem["placement"]?.jsonPrimitive?.contentOrNull ?: "top",
                    )
                }
                else -> null
            }
        }
        val existingUrls = fromArray.map { it.dataUrl }.toSet()
        val fromBody = NoteHtmlConverter.extractInlineImageUrls(noteBody)
            .filter { it !in existingUrls }
            .mapIndexed { idx, url ->
                NoteImage(id = "inline-$idx", dataUrl = url, placement = "inline")
            }
        return fromArray + fromBody
    }
}

@Serializable
data class KeptBootstrapResponse(
    val notes: List<KeptNoteReadDto> = emptyList(),
    val cursor: Long = 0L,
    val serverTime: Long = 0L,
)

@Serializable
data class KeptErrorResponse(
    val error: String? = null,
    val requires2FA: Boolean = false,
)

data class ResolvedEndpoint(
    val routeLabel: String, // "LAN" or "Tailscale"
    val baseUrl: String,
)

class KeptAuthException(message: String, val requires2FA: Boolean = false) : Exception(message)
class KeptOfflineException(message: String, cause: Throwable? = null) : Exception(message, cause)

class KeptApiClient {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun resolveReachableEndpoint(
        lanUrl: String,
        tailscaleUrl: String,
        preferredRoute: String = "",
    ): Result<ResolvedEndpoint> = withContext(Dispatchers.IO) {
        val candidates = buildList {
            val lan = normalizeUrl(lanUrl)
            val ts = normalizeUrl(tailscaleUrl)
            if (preferredRoute.equals("Tailscale", ignoreCase = true)) {
                if (ts.isNotEmpty()) add(ResolvedEndpoint("Tailscale", ts))
                if (lan.isNotEmpty() && lan != ts) add(ResolvedEndpoint("LAN", lan))
            } else {
                if (lan.isNotEmpty()) add(ResolvedEndpoint("LAN", lan))
                if (ts.isNotEmpty() && ts != lan) add(ResolvedEndpoint("Tailscale", ts))
            }
        }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(KeptOfflineException("No NAS server URL configured"))
        }

        var lastError: Throwable? = null
        for (candidate in candidates) {
            try {
                val (code, _) = request("GET", "${candidate.baseUrl}/api/health", null, null, connectTimeoutMs = 3500, readTimeoutMs = 4500)
                if (code in 200..299) {
                    return@withContext Result.success(candidate)
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        Result.failure(KeptOfflineException("NAS unreachable on LAN and Tailscale", lastError))
    }

    suspend fun login(
        lanUrl: String,
        tailscaleUrl: String,
        username: String,
        password: String,
        totpToken: String? = null,
        preferredRoute: String = "",
    ): Result<Pair<ResolvedEndpoint, KeptLoginResponse>> = withContext(Dispatchers.IO) {
        val endpoint = resolveReachableEndpoint(lanUrl, tailscaleUrl, preferredRoute)
            .getOrElse { return@withContext Result.failure(it) }

        val payload = json.encodeToString(
            KeptLoginRequest(
                username = username.trim(),
                password = password,
                totpToken = totpToken?.trim()?.ifEmpty { null },
            ),
        )
        try {
            val (code, body) = request("POST", "${endpoint.baseUrl}/api/auth/login", payload, null)
            val parsed = runCatching { json.decodeFromString<KeptLoginResponse>(body) }.getOrNull()
            when (code) {
                in 200..299 -> {
                    if (parsed != null && parsed.token.isNotBlank()) {
                        Result.success(endpoint to parsed)
                    } else {
                        Result.failure(IOException(parsed?.error ?: "Unexpected login response"))
                    }
                }
                401 -> Result.failure(
                    KeptAuthException(
                        message = parsed?.error ?: "Invalid username or password",
                        requires2FA = parsed?.requires2FA == true,
                    ),
                )
                403 -> Result.failure(KeptAuthException(parsed?.error ?: "Account disabled or pending approval"))
                else -> Result.failure(IOException(parsed?.error ?: "Login failed (HTTP $code)"))
            }
        } catch (e: Exception) {
            Result.failure(KeptOfflineException("Could not reach Kept server: ${e.message}", e))
        }
    }

    suspend fun fetchBootstrap(endpoint: ResolvedEndpoint, token: String): Result<KeptBootstrapResponse> =
        withContext(Dispatchers.IO) {
            try {
                val (code, body) = request("GET", "${endpoint.baseUrl}/api/sync/bootstrap", null, token)
                when (code) {
                    in 200..299 -> Result.success(json.decodeFromString<KeptBootstrapResponse>(body))
                    401 -> Result.failure(KeptAuthException("Session expired. Please sign in again."))
                    else -> Result.failure(IOException(parseError(body) ?: "Sync pull failed (HTTP $code)"))
                }
            } catch (e: Exception) {
                Result.failure(KeptOfflineException("Sync pull failed: ${e.message}", e))
            }
        }

    suspend fun findOrCreateLabel(endpoint: ResolvedEndpoint, token: String, name: String): KeptLabelResponse? =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = json.encodeToString(mapOf("name" to name))
                val (code, body) = request("POST", "${endpoint.baseUrl}/api/labels/find-or-create", payload, token)
                if (code in 200..299) json.decodeFromString<KeptLabelResponse>(body) else null
            }.getOrNull()
        }

    suspend fun uploadImage(
        endpoint: ResolvedEndpoint,
        token: String,
        file: File,
        mimeType: String = "image/jpeg",
    ): Result<KeptImageUploadResponse> = withContext(Dispatchers.IO) {
        val boundary = "----KeptNotesBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val conn = (URL("${endpoint.baseUrl}/api/uploads/images").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            val safeName = file.name.ifBlank { "photo.jpg" }
            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"$safeName\"\r\n")
                out.writeBytes("Content-Type: $mimeType\r\n\r\n")
                file.inputStream().use { input -> input.copyTo(out) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            when (code) {
                in 200..299 -> Result.success(json.decodeFromString<KeptImageUploadResponse>(body))
                401 -> Result.failure(KeptAuthException("Session expired. Please sign in again."))
                else -> Result.failure(IOException(parseError(body) ?: "Image upload failed (HTTP $code)"))
            }
        } catch (e: Exception) {
            Result.failure(KeptOfflineException("Image upload failed: ${e.message}", e))
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadImageBytes(
        endpoint: ResolvedEndpoint,
        token: String,
        imageUrl: String,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val fullUrl = when {
            imageUrl.startsWith("http://", ignoreCase = true) ||
                imageUrl.startsWith("https://", ignoreCase = true) -> imageUrl
            imageUrl.startsWith("/") -> "${endpoint.baseUrl}$imageUrl"
            else -> "${endpoint.baseUrl}/$imageUrl"
        }
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 20000
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        try {
            val code = conn.responseCode
            if (code in 200..299) {
                val bytes = conn.inputStream.use { it.readBytes() }
                Result.success(bytes)
            } else {
                Result.failure(IOException("Image download failed (HTTP $code)"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun createNote(endpoint: ResolvedEndpoint, token: String, note: KeptNoteWriteDto): Result<KeptNoteReadDto> =
        withContext(Dispatchers.IO) {
            try {
                val payload = json.encodeToString(note)
                val (code, body) = request("POST", "${endpoint.baseUrl}/api/notes", payload, token)
                when (code) {
                    in 200..299 -> Result.success(json.decodeFromString<KeptNoteReadDto>(body))
                    401 -> Result.failure(KeptAuthException("Session expired. Please sign in again."))
                    else -> Result.failure(IOException(parseError(body) ?: "Create note failed (HTTP $code)"))
                }
            } catch (e: Exception) {
                Result.failure(KeptOfflineException("Create note failed: ${e.message}", e))
            }
        }

    suspend fun updateNote(endpoint: ResolvedEndpoint, token: String, remoteId: Long, note: KeptNoteWriteDto): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val payload = json.encodeToString(note)
                val (code, body) = request("PUT", "${endpoint.baseUrl}/api/notes/$remoteId", payload, token)
                when (code) {
                    in 200..299 -> Result.success(Unit)
                    401 -> Result.failure(KeptAuthException("Session expired. Please sign in again."))
                    404 -> Result.failure(IOException("Note not found on server (404)"))
                    else -> Result.failure(IOException(parseError(body) ?: "Update note failed (HTTP $code)"))
                }
            } catch (e: Exception) {
                Result.failure(KeptOfflineException("Update note failed: ${e.message}", e))
            }
        }

    suspend fun deleteNote(endpoint: ResolvedEndpoint, token: String, remoteId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val (code, body) = request("DELETE", "${endpoint.baseUrl}/api/notes/$remoteId", null, token)
                when (code) {
                    in 200..299, 404 -> Result.success(Unit)
                    401 -> Result.failure(KeptAuthException("Session expired. Please sign in again."))
                    else -> Result.failure(IOException(parseError(body) ?: "Delete note failed (HTTP $code)"))
                }
            } catch (e: Exception) {
                Result.failure(KeptOfflineException("Delete note failed: ${e.message}", e))
            }
        }

    private fun parseError(body: String): String? =
        runCatching { json.decodeFromString<KeptErrorResponse>(body).error }.getOrNull()

    private fun request(
        method: String,
        urlString: String,
        body: String?,
        bearerToken: String?,
        connectTimeoutMs: Int = 6000,
        readTimeoutMs: Int = 15000,
    ): Pair<Int, String> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            if (bearerToken != null) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { out ->
                    out.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val rawStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = if (rawStream != null) {
                val isGzip = conn.contentEncoding.equals("gzip", ignoreCase = true)
                val decodedStream = if (isGzip) GZIPInputStream(rawStream) else rawStream
                decodedStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                ""
            }
            code to responseText
        } finally {
            conn.disconnect()
        }
    }
}
