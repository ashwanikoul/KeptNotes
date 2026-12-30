package com.keptnotes.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.keptnotes.app.data.local.AppPreferences
import com.keptnotes.app.data.local.PreferencesRepository
import com.keptnotes.app.data.local.ThemeMode
import com.keptnotes.app.data.remote.KeptApiClient
import com.keptnotes.app.data.remote.KeptAuthException
import com.keptnotes.app.data.remote.NoteImageCache
import com.keptnotes.app.data.repository.NotesRepository
import com.keptnotes.app.data.repository.SyncOutcome
import com.keptnotes.app.domain.model.ChecklistItem
import com.keptnotes.app.domain.model.KeptNote
import com.keptnotes.app.domain.model.NoteImage
import com.keptnotes.app.icon.ThemeIconManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class NotesSection { NOTES, ARCHIVE, TRASH }

sealed class AppDestination {
    data object List : AppDestination()
    data class Editor(
        val localId: String? = null,
        val initialChecklist: Boolean = false,
        val prefillTitle: String = "",
        val prefillBody: String = "",
    ) : AppDestination()
    data object Settings : AppDestination()
}

data class LoginUiState(
    val inProgress: Boolean = false,
    val requires2FA: Boolean = false,
    val error: String? = null,
)

data class NotesUiState(
    val notes: List<KeptNote> = emptyList(),
    val allLabels: List<String> = emptyList(),
    val section: NotesSection = NotesSection.NOTES,
    val selectedLabel: String? = null,
    val searchQuery: String = "",
    val preferences: AppPreferences = AppPreferences(),
    val destination: AppDestination = AppDestination.List,
    val isSyncing: Boolean = false,
    val statusBanner: String? = null,
    val loginState: LoginUiState = LoginUiState(),
)

private data class NavFilterState(
    val section: NotesSection = NotesSection.NOTES,
    val selectedLabel: String? = null,
    val searchQuery: String = "",
    val destination: AppDestination = AppDestination.List,
)

private data class SyncStatusState(
    val isSyncing: Boolean = false,
    val statusBanner: String? = null,
    val loginState: LoginUiState = LoginUiState(),
)

class NotesViewModel(
    private val appContext: Context,
    private val repository: NotesRepository,
    private val preferences: PreferencesRepository,
    private val api: KeptApiClient,
    val imageCache: NoteImageCache,
) : ViewModel() {

    private val navFilter = MutableStateFlow(NavFilterState())
    private val syncStatus = MutableStateFlow(SyncStatusState())

    val uiState: StateFlow<NotesUiState> = combine(
        repository.notes,
        preferences.preferences,
        navFilter,
        syncStatus,
    ) { allNotes, prefs, nav, sync ->
        val labels = allNotes
            .filter { !it.trashed }
            .flatMap { it.labels }
            .distinct()
            .sortedBy { it.lowercase() }

        val query = nav.searchQuery.trim().lowercase()
        val filtered = allNotes.filter { note ->
            val inSection = when (nav.section) {
                NotesSection.NOTES -> !note.archived && !note.trashed
                NotesSection.ARCHIVE -> note.archived && !note.trashed
                NotesSection.TRASH -> note.trashed
            }
            val matchesLabel = nav.selectedLabel == null || note.labels.any { it.equals(nav.selectedLabel, ignoreCase = true) }
            val matchesQuery = query.isEmpty() ||
                note.title.lowercase().contains(query) ||
                note.bodyText.lowercase().contains(query) ||
                note.labels.any { it.lowercase().contains(query) } ||
                note.checkBoxes.any { it.data.lowercase().contains(query) }
            inSection && matchesLabel && matchesQuery
        }

        NotesUiState(
            notes = filtered,
            allLabels = labels,
            section = nav.section,
            selectedLabel = nav.selectedLabel,
            searchQuery = nav.searchQuery,
            preferences = prefs,
            destination = nav.destination,
            isSyncing = sync.isSyncing,
            statusBanner = sync.statusBanner,
            loginState = sync.loginState,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NotesUiState())

    init {
        viewModelScope.launch {
            if (preferences.current().isSignedIn) {
                syncNow(silent = true)
            }
        }
    }

    fun selectSection(section: NotesSection, label: String? = null) {
        navFilter.value = navFilter.value.copy(
            section = section,
            selectedLabel = label,
            destination = AppDestination.List,
        )
    }

    fun setSearchQuery(query: String) {
        navFilter.value = navFilter.value.copy(searchQuery = query)
    }

    fun openNewNote(isChecklist: Boolean = false, prefillTitle: String = "", prefillBody: String = "") {
        navFilter.value = navFilter.value.copy(
            destination = AppDestination.Editor(
                localId = null,
                initialChecklist = isChecklist,
                prefillTitle = prefillTitle,
                prefillBody = prefillBody,
            ),
        )
    }

    fun openNote(localId: String) {
        navFilter.value = navFilter.value.copy(destination = AppDestination.Editor(localId = localId))
    }

    fun openSettings() {
        syncStatus.value = syncStatus.value.copy(loginState = LoginUiState())
        navFilter.value = navFilter.value.copy(destination = AppDestination.Settings)
    }

    fun navigateBackToList() {
        navFilter.value = navFilter.value.copy(destination = AppDestination.List)
    }

    fun clearBanner() {
        syncStatus.value = syncStatus.value.copy(statusBanner = null)
    }

    fun toggleGridView() {
        viewModelScope.launch {
            val current = preferences.current().isGridView
            preferences.setGridView(!current)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferences.setThemeMode(mode)
            ThemeIconManager.syncIcon(appContext, mode)
        }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoSync(enabled) }
    }

    fun saveNote(
        localId: String?,
        title: String,
        bodyText: String,
        bgColor: String,
        isChecklist: Boolean,
        checkBoxes: List<ChecklistItem>,
        images: List<NoteImage>,
        labels: List<String>,
        binder: String,
        pinned: Boolean,
        archived: Boolean,
        trashed: Boolean,
    ) {
        val hasContent = title.isNotBlank() ||
            bodyText.isNotBlank() ||
            images.isNotEmpty() ||
            checkBoxes.any { it.data.isNotBlank() }
        if (localId == null && !hasContent) return

        viewModelScope.launch {
            repository.createOrUpdateNote(
                localId = localId,
                title = title,
                bodyText = bodyText,
                bgColor = bgColor,
                isChecklist = isChecklist,
                checkBoxes = checkBoxes,
                images = images,
                labels = labels,
                binder = binder,
                pinned = pinned,
                archived = archived,
                trashed = trashed,
            )
        }
    }

    suspend fun importPickedPhoto(uri: Uri): NoteImage? = imageCache.copyPickedUriToLocal(uri)

    fun toggleChecklistItem(localId: String, itemId: Long) {
        viewModelScope.launch { repository.toggleChecklistItem(localId, itemId) }
    }

    fun togglePin(localId: String) {
        viewModelScope.launch { repository.togglePin(localId) }
    }

    fun toggleArchive(localId: String) {
        viewModelScope.launch { repository.toggleArchive(localId) }
    }

    fun moveToTrash(localId: String) {
        viewModelScope.launch {
            repository.moveToTrash(localId)
            syncStatus.value = syncStatus.value.copy(statusBanner = "Moved to Trash")
        }
    }

    fun restoreFromTrash(localId: String) {
        viewModelScope.launch {
            repository.restoreFromTrash(localId)
            syncStatus.value = syncStatus.value.copy(statusBanner = "Note restored")
        }
    }

    fun deletePermanently(localId: String) {
        viewModelScope.launch {
            repository.deletePermanently(localId)
            syncStatus.value = syncStatus.value.copy(statusBanner = "Note permanently deleted")
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyTrash()
            syncStatus.value = syncStatus.value.copy(statusBanner = "Trash emptied")
        }
    }

    fun signInToNas(
        lanUrl: String,
        tailscaleUrl: String,
        username: String,
        password: String,
        totpToken: String,
    ) {
        viewModelScope.launch {
            syncStatus.value = syncStatus.value.copy(
                loginState = LoginUiState(inProgress = true),
            )
            preferences.saveServerUrls(lanUrl, tailscaleUrl)
            val result = api.login(
                lanUrl = lanUrl,
                tailscaleUrl = tailscaleUrl,
                username = username,
                password = password,
                totpToken = totpToken.ifBlank { null },
                preferredRoute = preferences.current().activeRoute,
            )
            result.fold(
                onSuccess = { (endpoint, loginResponse) ->
                    val user = loginResponse.user
                    preferences.saveSession(
                        lanUrl = lanUrl,
                        tailscaleUrl = tailscaleUrl,
                        activeRoute = endpoint.routeLabel,
                        token = loginResponse.token,
                        username = user?.username?.ifBlank { username.trim() } ?: username.trim(),
                        displayName = user?.displayName?.ifBlank { username.trim() } ?: username.trim(),
                    )
                    syncStatus.value = syncStatus.value.copy(
                        loginState = LoginUiState(inProgress = false),
                        statusBanner = "Connected via ${endpoint.routeLabel}. Syncing notes...",
                    )
                    syncNow(silent = false)
                },
                onFailure = { ex ->
                    val requires2fa = (ex as? KeptAuthException)?.requires2FA == true
                    syncStatus.value = syncStatus.value.copy(
                        loginState = LoginUiState(
                            inProgress = false,
                            requires2FA = requires2fa,
                            error = ex.message ?: "Sign in failed",
                        ),
                    )
                },
            )
        }
    }

    fun signOut() {
        viewModelScope.launch {
            preferences.clearSession()
            syncStatus.value = syncStatus.value.copy(
                statusBanner = "Signed out of NAS. Local notes remain on device.",
            )
        }
    }

    fun syncNow(silent: Boolean = false) {
        viewModelScope.launch {
            if (syncStatus.value.isSyncing) return@launch
            syncStatus.value = syncStatus.value.copy(isSyncing = true)
            val outcome = runCatching { repository.syncWithNas() }
                .getOrElse { ex -> SyncOutcome.Offline(ex.message ?: "Sync failed") }
            val banner = when (outcome) {
                is SyncOutcome.Success -> if (silent) null else "Synced ${outcome.syncedCount} notes via ${outcome.routeLabel}"
                is SyncOutcome.Offline -> if (silent) null else "Offline: ${outcome.reason}"
                is SyncOutcome.AuthError -> outcome.message
                SyncOutcome.NotSignedIn -> if (silent) null else "Connect your Synology NAS in Settings to sync"
            }
            syncStatus.value = syncStatus.value.copy(
                isSyncing = false,
                statusBanner = banner ?: syncStatus.value.statusBanner,
            )
        }
    }

    suspend fun loadNoteForEditor(localId: String): KeptNote? = repository.getNoteById(localId)

    class Factory(
        private val appContext: Context,
        private val repository: NotesRepository,
        private val preferences: PreferencesRepository,
        private val api: KeptApiClient,
        private val imageCache: NoteImageCache,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NotesViewModel(appContext, repository, preferences, api, imageCache) as T
        }
    }
}
