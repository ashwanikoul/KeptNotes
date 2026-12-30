package com.keptnotes.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keptnotes.app.KeptNotesApplication
import com.keptnotes.app.icon.ThemeIconManager
import java.util.concurrent.TimeUnit

class KeptSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? KeptNotesApplication ?: return Result.success()
        val prefs = app.preferencesRepository.current()
        ThemeIconManager.syncIcon(applicationContext, prefs.themeMode)
        if (!prefs.isSignedIn || !prefs.autoSync) {
            return Result.success()
        }
        runCatching { app.notesRepository.syncWithNas() }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "kept_nas_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "kept_nas_immediate_sync"

        fun ensurePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<KeptSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }

        fun enqueueImmediateSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<KeptSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
