package com.keptnotes.app.data.repository

import android.content.Context
import com.keptnotes.app.data.local.NoteDao
import com.keptnotes.app.data.local.NoteEntity
import com.keptnotes.app.data.local.PreferencesRepository
import com.keptnotes.app.data.remote.KeptApiClient
import com.keptnotes.app.data.remote.KeptAuthException
import com.keptnotes.app.data.remote.KeptLabelWriteDto
import com.keptnotes.app.data.remote.KeptNoteWriteDto
import com.keptnotes.app.data.sync.KeptSyncWorker
import com.keptnotes.app.domain.model.ChecklistItem
import com.keptnotes.app.domain.model.KeptNote
import com.keptnotes.app.domain.model.NoteHtmlConverter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.util.UUID

sealed class SyncOutcome {
    data class Success(val routeLabel: String, val syncedCount: Int) : SyncOutcome()
    data class Offline(val reason: String) : SyncOutcome()
    data class AuthError(val message: String) : SyncOutcome()
    data object NotSignedIn : SyncOutcome()
}

class NotesRepository(
    private val context: Context,
    private val noteDao: NoteDao,
    private val preferences: PreferencesRepository,
    private val api: KeptApiClient,
) {
    private val syncMutex = Mutex()
    private val json = api.json

    val notes: Flow<List<KeptNote>> = noteDao.observeAllVisible().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getNoteById(localId: String): KeptNote? =
        noteDao.getByLocalId(localId)?.toDomain()

    suspend fun createOrUpdateNote(
        localId: String? = null,
        title: String,
        bodyText: String,
        bgColor: String = "",
        isChecklist: Boolean = false,
        checkBoxes: List<ChecklistItem> = emptyList(),
        labels: List<String> = emptyList(),
        binder: String = "",
        pinned: Boolean = false,
        archived: Boolean = false,
        trashed: Boolean = false,
    ): KeptNote {
        val nowIso = Instant.now().toString()
        val existing = localId?.let { noteDao.getByLocalId(it) }
        val resolvedLocalId = existing?.localId ?: UUID.randomUUID().toString()
        val resolvedSyncId = existing?.syncId ?: "note-${UUID.randomUUID()}"
        val cleanedCheckboxes = checkBoxes.filter { it.data.isNotBlank() || !isChecklist }
        val bodyHtml = if (isChecklist) "" else NoteHtmlConverter.plainTextToHtml(bodyText)

        val entity = NoteEntity(
            localId = resolvedLocalId,
            remoteId = existing?.remoteId,
            syncId = resolvedSyncId,
            title = title.trim(),
            bodyText = bodyText,
            bodyHtml = bodyHtml,
            bgColor = bgColor,
            isChecklist = isChecklist,
            checkBoxesJson = json.encodeToString(cleanedCheckboxes),
            labelsJson = json.encodeToString(labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()),
            binder = binder.trim(),
            pinned = pinned,
            archived = archived,
            trashed = trashed,
            locked = existing?.locked ?: false,
            sortOrder = existing?.sortOrder ?: System.currentTimeMillis(),
            createdAt = existing?.createdAt?.ifEmpty { nowIso } ?: nowIso,
            updatedAt = nowIso,
            dirty = true,
            pendingDelete = false,
        )
        noteDao.upsert(entity)
        triggerBackgroundSync()
        return entity.toDomain()
    }

    suspend fun togglePin(localId: String) {
        val existing = noteDao.getByLocalId(localId) ?: return
        noteDao.upsert(
            existing.copy(
                pinned = !existing.pinned,
                archived = if (!existing.pinned) false else existing.archived,
                updatedAt = Instant.now().toString(),
                dirty = true,
            ),
        )
        triggerBackgroundSync()
    }

    suspend fun toggleArchive(localId: String) {
        val existing = noteDao.getByLocalId(localId) ?: return
        val nextArchived = !existing.archived
        noteDao.upsert(
            existing.copy(
                archived = nextArchived,
                pinned = if (nextArchived) false else existing.pinned,
                trashed = false,
                updatedAt = Instant.now().toString(),
                dirty = true,
            ),
        )
        triggerBackgroundSync()
    }

    suspend fun moveToTrash(localId: String) {
        val existing = noteDao.getByLocalId(localId) ?: return
        noteDao.upsert(
            existing.copy(
                trashed = true,
                pinned = false,
                archived = false,
                updatedAt = Instant.now().toString(),
                dirty = true,
            ),
        )
        triggerBackgroundSync()
    }

    suspend fun restoreFromTrash(localId: String) {
        val existing = noteDao.getByLocalId(localId) ?: return
        noteDao.upsert(
            existing.copy(
                trashed = false,
                updatedAt = Instant.now().toString(),
                dirty = true,
            ),
        )
        triggerBackgroundSync()
    }

    suspend fun deletePermanently(localId: String) {
        val existing = noteDao.getByLocalId(localId) ?: return
        if (existing.remoteId == null) {
            noteDao.deleteByLocalId(localId)
        } else {
            noteDao.upsert(
                existing.copy(
                    pendingDelete = true,
                    dirty = true,
                    updatedAt = Instant.now().toString(),
                ),
            )
            triggerBackgroundSync()
        }
    }

    suspend fun emptyTrash() {
        val all = noteDao.getAll()
        for (note in all) {
            if (note.trashed && !note.pendingDelete) {
                deletePermanently(note.localId)
            }
        }
    }

    suspend fun toggleChecklistItem(localId: String, itemId: Long) {
        val existing = noteDao.getByLocalId(localId) ?: return
        val items = decodeCheckboxes(existing.checkBoxesJson).map { item ->
            if (item.id == itemId) item.copy(done = !item.done) else item
        }
        noteDao.upsert(
            existing.copy(
                checkBoxesJson = json.encodeToString(items),
                updatedAt = Instant.now().toString(),
                dirty = true,
            ),
        )
        triggerBackgroundSync()
    }

    suspend fun syncWithNas(): SyncOutcome = syncMutex.withLock {
        val prefs = preferences.current()
        if (!prefs.isSignedIn) return SyncOutcome.NotSignedIn

        val endpoint = api.resolveReachableEndpoint(
            lanUrl = prefs.lanUrl,
            tailscaleUrl = prefs.tailscaleUrl,
            preferredRoute = prefs.activeRoute,
        ).getOrElse { err ->
            val msg = err.message ?: "NAS unreachable"
            preferences.recordSyncResult(null, msg)
            return SyncOutcome.Offline(msg)
        }

        // 1. Push local pending deletes & dirty notes
        val dirtyNotes = noteDao.getDirtyOrPendingDelete()
        for (entity in dirtyNotes) {
            if (entity.pendingDelete) {
                val remoteId = entity.remoteId
                if (remoteId == null) {
                    noteDao.deleteByLocalId(entity.localId)
                    continue
                }
                val delResult = api.deleteNote(endpoint, prefs.authToken, remoteId)
                if (delResult.isSuccess) {
                    noteDao.deleteByLocalId(entity.localId)
                } else {
                    val ex = delResult.exceptionOrNull()
                    if (ex is KeptAuthException) {
                        preferences.recordSyncResult(null, ex.message)
                        return SyncOutcome.AuthError(ex.message ?: "Session expired")
                    }
                }
                continue
            }

            if (entity.locked) continue // Never overwrite server-encrypted notes from plain editor

            val dto = entity.toRemoteDto()
            val pushResult = if (entity.remoteId == null) {
                api.createNote(endpoint, prefs.authToken, dto).map { created ->
                    noteDao.upsert(
                        entity.copy(
                            remoteId = created.id,
                            syncId = created.syncId.ifBlank { entity.syncId },
                            sortOrder = if (created.sortOrder > 0.0) created.sortOrder.toLong() else entity.sortOrder,
                            createdAt = created.createdAt.ifBlank { entity.createdAt },
                            updatedAt = created.updatedAt.ifBlank { entity.updatedAt },
                            dirty = false,
                        ),
                    )
                }
            } else {
                api.updateNote(endpoint, prefs.authToken, entity.remoteId, dto).map {
                    noteDao.upsert(entity.copy(dirty = false))
                }
            }

            val ex = pushResult.exceptionOrNull()
            if (ex is KeptAuthException) {
                preferences.recordSyncResult(null, ex.message)
                return SyncOutcome.AuthError(ex.message ?: "Session expired")
            }
        }

        // 2. Pull full bootstrap snapshot from Kept NAS server
        val bootstrap = api.fetchBootstrap(endpoint, prefs.authToken).getOrElse { ex ->
            if (ex is KeptAuthException) {
                preferences.recordSyncResult(null, ex.message)
                return SyncOutcome.AuthError(ex.message ?: "Session expired")
            }
            val msg = ex.message ?: "Failed to pull notes from NAS"
            preferences.recordSyncResult(null, msg)
            return SyncOutcome.Offline(msg)
        }

        // 3. Reconcile remote notes into local Room DB
        val localAll = noteDao.getAll()
        val localByRemoteId = localAll.filter { it.remoteId != null }.associateBy { it.remoteId!! }
        val localBySyncId = localAll.associateBy { it.syncId }
        val seenRemoteIds = HashSet<Long>(bootstrap.notes.size)
        val toUpsert = mutableListOf<NoteEntity>()

        for (remote in bootstrap.notes) {
            val rId = remote.id ?: continue
            seenRemoteIds.add(rId)
            val existing = localByRemoteId[rId] ?: localBySyncId[remote.syncId]
            if (existing != null && (existing.dirty || existing.pendingDelete)) {
                continue
            }
            toUpsert.add(
                NoteEntity(
                    localId = existing?.localId ?: UUID.randomUUID().toString(),
                    remoteId = rId,
                    syncId = remote.syncId.ifBlank { existing?.syncId ?: "note-$rId" },
                    title = remote.noteTitle,
                    bodyText = NoteHtmlConverter.htmlToPlainText(remote.noteBody),
                    bodyHtml = remote.noteBody,
                    bgColor = remote.bgColor,
                    isChecklist = remote.isCbox,
                    checkBoxesJson = json.encodeToString(remote.parsedCheckboxes()),
                    labelsJson = json.encodeToString(remote.parsedLabels()),
                    binder = remote.binder,
                    pinned = remote.pinned,
                    archived = remote.archived,
                    trashed = remote.trashed,
                    locked = remote.locked,
                    sortOrder = remote.sortOrder.toLong(),
                    createdAt = remote.createdAt,
                    updatedAt = remote.updatedAt,
                    dirty = false,
                    pendingDelete = false,
                ),
            )
        }
        if (toUpsert.isNotEmpty()) {
            noteDao.upsertAll(toUpsert)
        }

        // Remove clean synced notes that were permanently deleted on the server
        for (local in localAll) {
            val rId = local.remoteId
            if (rId != null && !local.dirty && !local.pendingDelete && rId !in seenRemoteIds) {
                noteDao.deleteByLocalId(local.localId)
            }
        }

        preferences.recordSyncResult(endpoint.routeLabel, null)
        SyncOutcome.Success(endpoint.routeLabel, bootstrap.notes.size)
    }

    private suspend fun triggerBackgroundSync() {
        val prefs = preferences.current()
        if (prefs.isSignedIn && prefs.autoSync) {
            KeptSyncWorker.enqueueImmediateSync(context)
        }
    }

    private fun decodeCheckboxes(raw: String): List<ChecklistItem> =
        runCatching { json.decodeFromString<List<ChecklistItem>>(raw) }.getOrDefault(emptyList())

    private fun decodeLabels(raw: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

    private fun NoteEntity.toDomain(): KeptNote = KeptNote(
        localId = localId,
        remoteId = remoteId,
        syncId = syncId,
        title = title,
        bodyText = bodyText,
        bodyHtml = bodyHtml,
        bgColor = bgColor,
        isChecklist = isChecklist,
        checkBoxes = decodeCheckboxes(checkBoxesJson),
        labels = decodeLabels(labelsJson),
        binder = binder,
        pinned = pinned,
        archived = archived,
        trashed = trashed,
        locked = locked,
        sortOrder = sortOrder,
        createdAt = createdAt,
        updatedAt = updatedAt,
        dirty = dirty,
        pendingDelete = pendingDelete,
    )

    private fun NoteEntity.toRemoteDto(): KeptNoteWriteDto = KeptNoteWriteDto(
        id = remoteId,
        syncId = syncId,
        noteTitle = title,
        noteBody = bodyHtml.ifEmpty { NoteHtmlConverter.plainTextToHtml(bodyText) },
        bgColor = bgColor,
        checkBoxes = decodeCheckboxes(checkBoxesJson),
        isCbox = isChecklist,
        labels = decodeLabels(labelsJson).map { KeptLabelWriteDto(name = it, added = true) },
        binder = binder,
        pinned = pinned,
        archived = archived,
        trashed = trashed,
        locked = locked,
        sortOrder = sortOrder,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
