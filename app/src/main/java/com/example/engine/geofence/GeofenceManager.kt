package com.example.engine.geofence

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.domain.model.PlaceSettings
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeofenceManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val client by lazy { LocationServices.getGeofencingClient(context) }

    private fun pendingIntent(): PendingIntent {
        val intent = Intent(context, GeofenceBroadcastReceiver::class.java).apply {
            action = ACTION_GEOFENCE_EVENT
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, 1001, intent, flags)
    }

    suspend fun registerPlaceGeofence(place: PlaceSettings): Boolean {
        if (place.lat == 0.0 && place.lng == 0.0) return false
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return false

        val geofence = Geofence.Builder()
            .setRequestId(WORKPLACE_GEOFENCE_ID)
            .setCircularRegion(
                place.lat,
                place.lng,
                place.radiusMeters.coerceIn(30, 500).toFloat()
            )
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
            .setNotificationResponsiveness(15_000)
            .build()

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        return try {
            client.removeGeofences(listOf(WORKPLACE_GEOFENCE_ID)).await()
            client.addGeofences(request, pendingIntent()).await()
            Log.i("DawamGeofence", "Registered geofence at ${place.lat},${place.lng} r=${place.radiusMeters}")
            true
        } catch (se: SecurityException) {
            Log.w("DawamGeofence", "Missing location permission for geofence", se)
            false
        } catch (e: Exception) {
            Log.e("DawamGeofence", "Failed to register geofence", e)
            false
        }
    }

    suspend fun unregisterGeofence() {
        try {
            client.removeGeofences(listOf(WORKPLACE_GEOFENCE_ID)).await()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val WORKPLACE_GEOFENCE_ID = "dawam_workplace"
        const val ACTION_GEOFENCE_EVENT = "com.example.action.GEOFENCE_EVENT"
    }
}
