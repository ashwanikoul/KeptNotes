package com.keptnotes.app

import android.app.Application
import androidx.room.Room
import com.keptnotes.app.data.local.KeptDatabase
import com.keptnotes.app.data.local.PreferencesRepository
import com.keptnotes.app.data.remote.KeptApiClient
import com.keptnotes.app.data.repository.NotesRepository
import com.keptnotes.app.data.sync.KeptSyncWorker

class KeptNotesApplication : Application() {
    lateinit var database: KeptDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var apiClient: KeptApiClient
        private set
    lateinit var notesRepository: NotesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            KeptDatabase::class.java,
            "kept_notes.db",
        ).build()
        preferencesRepository = PreferencesRepository(applicationContext)
        apiClient = KeptApiClient()
        notesRepository = NotesRepository(
            context = applicationContext,
            noteDao = database.noteDao(),
            preferences = preferencesRepository,
            api = apiClient,
        )
        KeptSyncWorker.ensurePeriodicSync(applicationContext)
    }
}
