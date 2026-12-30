package com.keptnotes.app

import android.app.Application
import android.content.res.Configuration
import androidx.room.Room
import com.keptnotes.app.data.local.KeptDatabase
import com.keptnotes.app.data.local.PreferencesRepository
import com.keptnotes.app.data.remote.KeptApiClient
import com.keptnotes.app.data.remote.NoteImageCache
import com.keptnotes.app.data.repository.NotesRepository
import com.keptnotes.app.data.sync.KeptSyncWorker
import com.keptnotes.app.icon.ThemeIconManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class KeptNotesApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: KeptDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var apiClient: KeptApiClient
        private set
    lateinit var imageCache: NoteImageCache
        private set
    lateinit var notesRepository: NotesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            KeptDatabase::class.java,
            "kept_notes.db",
        ).addMigrations(KeptDatabase.MIGRATION_1_2).build()
        preferencesRepository = PreferencesRepository(applicationContext)
        apiClient = KeptApiClient()
        imageCache = NoteImageCache(
            context = applicationContext,
            preferences = preferencesRepository,
            api = apiClient,
        )
        notesRepository = NotesRepository(
            context = applicationContext,
            noteDao = database.noteDao(),
            preferences = preferencesRepository,
            api = apiClient,
        )
        KeptSyncWorker.ensurePeriodicSync(applicationContext)
        syncLauncherIcon(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncLauncherIcon(newConfig)
    }

    fun syncLauncherIcon(configuration: Configuration = resources.configuration) {
        appScope.launch {
            val mode = runCatching { preferencesRepository.current().themeMode }.getOrNull() ?: return@launch
            ThemeIconManager.syncIcon(applicationContext, mode, configuration)
        }
    }
}
