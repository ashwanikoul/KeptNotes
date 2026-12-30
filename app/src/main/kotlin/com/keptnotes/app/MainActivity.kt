package com.keptnotes.app

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.keptnotes.app.ui.KeptNotesApp
import com.keptnotes.app.ui.NotesViewModel

class MainActivity : ComponentActivity() {
    private lateinit var viewModel: NotesViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as KeptNotesApplication
        val factory = NotesViewModel.Factory(
            appContext = applicationContext,
            repository = app.notesRepository,
            preferences = app.preferencesRepository,
            api = app.apiClient,
            imageCache = app.imageCache,
        )
        viewModel = ViewModelProvider(this, factory)[NotesViewModel::class.java]

        handleShareIntent(intent)

        setContent {
            KeptNotesApp(viewModel = viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        (application as? KeptNotesApplication)?.syncLauncherIcon(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        (application as? KeptNotesApplication)?.syncLauncherIcon(newConfig)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            if (sharedText.isNotBlank() || sharedSubject.isNotBlank()) {
                viewModel.openNewNote(
                    isChecklist = false,
                    prefillTitle = sharedSubject,
                    prefillBody = sharedText,
                )
            }
        }
    }
}
