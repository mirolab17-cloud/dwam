package com.example.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.service.AttendanceForegroundService
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

class GeofenceBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w("DawamGeofenceRx", "Geofence error code=${event.errorCode}")
            return
        }

        val transition = event.geofenceTransition
        val loc = event.triggeringLocation
        val isMock = if (loc != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) loc.isMock else @Suppress("DEPRECATION") loc.isFromMockProvider
        } else {
            false
        }

        when (transition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> {
                val svcIntent = Intent(context, AttendanceForegroundService::class.java).apply {
                    action = AttendanceForegroundService.ACTION_GEOFENCE_ENTER
                    putExtra(AttendanceForegroundService.EXTRA_IS_MOCK, isMock)
                }
                try {
                    ContextCompat.startForegroundService(context, svcIntent)
                } catch (e: Exception) {
                    Log.w("DawamGeofenceRx", "Failed to start FGS on geofence enter", e)
                }
            }
            Geofence.GEOFENCE_TRANSITION_EXIT -> {
                val svcIntent = Intent(context, AttendanceForegroundService::class.java).apply {
                    action = AttendanceForegroundService.ACTION_GEOFENCE_EXIT
                    putExtra(AttendanceForegroundService.EXTRA_IS_MOCK, isMock)
                }
                try {
                    ContextCompat.startForegroundService(context, svcIntent)
                } catch (e: Exception) {
                    Log.w("DawamGeofenceRx", "Failed to start FGS on geofence exit", e)
                }
            }
        }
    }
}
