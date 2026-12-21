package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppPreferences
import com.example.service.AttendanceForegroundService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Backup periodic check worker (15-min Android WorkManager minimum) that pokes
 * AttendanceForegroundService to run a full signal-based presence check even if
 * the service loop was throttled or restarted.
 */
@HiltWorker
class AttendanceCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val prefs: AppPreferences
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val state = prefs.stateFlow.first()
            if (state.personId.isNotBlank()) {
                AttendanceForegroundService.start(
                    applicationContext,
                    AttendanceForegroundService.ACTION_CHECK_NOW
                )
            }
            Result.success()
        } catch (e: Exception) {
            Log.w("DawamCheckWorker", "Periodic check trigger failed", e)
            Result.success()
        }
    }

    companion object {
        private const val UNIQUE_PERIODIC_WORK = "dawam_periodic_presence_check"

        fun schedule(workManager: WorkManager) {
            val req = PeriodicWorkRequestBuilder<AttendanceCheckWorker>(
                15, TimeUnit.MINUTES
            ).build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
