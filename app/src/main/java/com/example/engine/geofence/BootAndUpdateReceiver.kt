package com.example.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.data.local.AppPreferences
import com.example.data.repository.FirestoreCollections
import com.example.di.FirebaseClients
import com.example.domain.model.PlaceSettings
import com.example.service.AttendanceForegroundService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class BootAndUpdateReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BootEntryPoint {
        fun prefs(): AppPreferences
        fun geofenceManager(): GeofenceManager
        fun firebaseClients(): FirebaseClients
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            BootEntryPoint::class.java
        )

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val state = entryPoint.prefs().stateFlow.first()
                if (state.personId.isNotBlank()) {
                    try {
                        val db = entryPoint.firebaseClients().firestore
                        val place = db
                            ?.collection(FirestoreCollections.SETTINGS)?.document("place")
                            ?.get()?.await()
                            ?.toObject(PlaceSettings::class.java)
                        if (place != null) {
                            entryPoint.geofenceManager().registerPlaceGeofence(place)
                        }
                    } catch (_: Exception) {
                    }
                    val svcIntent = Intent(context, AttendanceForegroundService::class.java).apply {
                        this.action = AttendanceForegroundService.ACTION_START_MONITORING
                    }
                    try {
                        ContextCompat.startForegroundService(context, svcIntent)
                    } catch (_: Exception) {
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
