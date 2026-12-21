package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "dawam_prefs")

data class LocalRuntimeState(
    val role: String = "", // "manager" | "employee" | ""
    val personId: String = "",
    val deviceId: String = "",
    val privacyAccepted: Boolean = false,
    val wizardCompleted: Boolean = false,
    val activeOpenSessionId: String = "",
    val presenceState: String = "OUT", // "IN", "TEMP_OUT", "OUT"
    val lastConfirmedInStoreAt: Long = 0L,
    val pendingExitSinceAt: Long = 0L,
    val lastKnownStationHost: String = "",
    val lastServerOffsetMs: Long = 0L,
    val lastScanAt: Long = 0L,
    val staticSinceAt: Long = 0L,
    val autostartConfirmed: Boolean = false,
    val cachedNearbySecret: String = "",
    val cachedNearbyServiceId: String = "com.aistudio.dawam.nearby",
    val currentAppRole: String = "PRIMARY", // "PRIMARY" | "BACKUP"
    val otherAppBeatAtMs: Long = 0L,
    val consecutiveMisses: Int = 0,
    val lastCheckResultArabic: String = "",
    val lastCheckAtMs: Long = 0L,
    val stationLastSuccessAtMs: Long = 0L,
    val stationLastFailureAtMs: Long = 0L,
    val stationLastFailureReason: String = "",
    val stationLastTriedAddress: String = "",
    val stationLastDetail: String = ""
)

@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val ROLE = stringPreferencesKey("role")
        val PERSON_ID = stringPreferencesKey("person_id")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val PRIVACY_ACCEPTED = booleanPreferencesKey("privacy_accepted")
        val WIZARD_COMPLETED = booleanPreferencesKey("wizard_completed")
        val ACTIVE_SESSION_ID = stringPreferencesKey("active_session_id")
        val PRESENCE_STATE = stringPreferencesKey("presence_state")
        val LAST_CONFIRMED_AT = longPreferencesKey("last_confirmed_at")
        val PENDING_EXIT_AT = longPreferencesKey("pending_exit_at")
        val LAST_STATION_HOST = stringPreferencesKey("last_station_host")
        val SERVER_OFFSET_MS = longPreferencesKey("server_offset_ms")
        val LAST_SCAN_AT = longPreferencesKey("last_scan_at")
        val STATIC_SINCE_AT = longPreferencesKey("static_since_at")
        val AUTOSTART_CONFIRMED = booleanPreferencesKey("autostart_confirmed")
        val NEARBY_SECRET = stringPreferencesKey("nearby_secret")
        val NEARBY_SERVICE_ID = stringPreferencesKey("nearby_service_id")
        val CURRENT_APP_ROLE = stringPreferencesKey("current_app_role")
        val OTHER_APP_BEAT_AT = longPreferencesKey("other_app_beat_at")
        val CONSECUTIVE_MISSES = androidx.datastore.preferences.core.intPreferencesKey("consecutive_misses")
        val LAST_CHECK_RESULT = stringPreferencesKey("last_check_result")
        val LAST_CHECK_AT = longPreferencesKey("last_check_at")
        val STATION_LAST_SUCCESS_AT = longPreferencesKey("station_last_success_at")
        val STATION_LAST_FAILURE_AT = longPreferencesKey("station_last_failure_at")
        val STATION_LAST_FAILURE_REASON = stringPreferencesKey("station_last_failure_reason")
        val STATION_LAST_TRIED_ADDRESS = stringPreferencesKey("station_last_tried_address")
        val STATION_LAST_DETAIL = stringPreferencesKey("station_last_detail")
    }

    val stateFlow: Flow<LocalRuntimeState> = context.dataStore.data.map { prefs ->
        LocalRuntimeState(
            role = prefs[Keys.ROLE].orEmpty(),
            personId = prefs[Keys.PERSON_ID].orEmpty(),
            deviceId = prefs[Keys.DEVICE_ID].orEmpty(),
            privacyAccepted = prefs[Keys.PRIVACY_ACCEPTED] ?: false,
            wizardCompleted = prefs[Keys.WIZARD_COMPLETED] ?: false,
            activeOpenSessionId = prefs[Keys.ACTIVE_SESSION_ID].orEmpty(),
            presenceState = prefs[Keys.PRESENCE_STATE] ?: "OUT",
            lastConfirmedInStoreAt = prefs[Keys.LAST_CONFIRMED_AT] ?: 0L,
            pendingExitSinceAt = prefs[Keys.PENDING_EXIT_AT] ?: 0L,
            lastKnownStationHost = prefs[Keys.LAST_STATION_HOST].orEmpty(),
            lastServerOffsetMs = prefs[Keys.SERVER_OFFSET_MS] ?: 0L,
            lastScanAt = prefs[Keys.LAST_SCAN_AT] ?: 0L,
            staticSinceAt = prefs[Keys.STATIC_SINCE_AT] ?: 0L,
            autostartConfirmed = prefs[Keys.AUTOSTART_CONFIRMED] ?: false,
            cachedNearbySecret = prefs[Keys.NEARBY_SECRET].orEmpty(),
            cachedNearbyServiceId = prefs[Keys.NEARBY_SERVICE_ID] ?: "com.aistudio.dawam.nearby",
            currentAppRole = prefs[Keys.CURRENT_APP_ROLE] ?: "PRIMARY",
            otherAppBeatAtMs = prefs[Keys.OTHER_APP_BEAT_AT] ?: 0L,
            consecutiveMisses = prefs[Keys.CONSECUTIVE_MISSES] ?: 0,
            lastCheckResultArabic = prefs[Keys.LAST_CHECK_RESULT].orEmpty(),
            lastCheckAtMs = prefs[Keys.LAST_CHECK_AT] ?: 0L,
            stationLastSuccessAtMs = prefs[Keys.STATION_LAST_SUCCESS_AT] ?: 0L,
            stationLastFailureAtMs = prefs[Keys.STATION_LAST_FAILURE_AT] ?: 0L,
            stationLastFailureReason = prefs[Keys.STATION_LAST_FAILURE_REASON].orEmpty(),
            stationLastTriedAddress = prefs[Keys.STATION_LAST_TRIED_ADDRESS].orEmpty(),
            stationLastDetail = prefs[Keys.STATION_LAST_DETAIL].orEmpty()
        )
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.dataStore.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val newId = "dev-" + UUID.randomUUID().toString().replace("-", "").take(16)
        context.dataStore.edit { it[Keys.DEVICE_ID] = newId }
        return newId
    }

    suspend fun setSessionIdentity(role: String, personId: String) {
        context.dataStore.edit {
            it[Keys.ROLE] = role
            it[Keys.PERSON_ID] = personId
        }
    }

    suspend fun setPersonId(personId: String) {
        context.dataStore.edit { it[Keys.PERSON_ID] = personId }
    }

    suspend fun setPrivacyAccepted(accepted: Boolean) {
        context.dataStore.edit { it[Keys.PRIVACY_ACCEPTED] = accepted }
    }

    suspend fun setWizardCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.WIZARD_COMPLETED] = completed }
    }

    suspend fun setAutostartConfirmed(confirmed: Boolean) {
        context.dataStore.edit { it[Keys.AUTOSTART_CONFIRMED] = confirmed }
    }

    suspend fun updateAttendanceState(
        openSessionId: String,
        presenceState: String,
        lastConfirmedAt: Long,
        pendingExitSinceAt: Long
    ) {
        context.dataStore.edit {
            it[Keys.ACTIVE_SESSION_ID] = openSessionId
            it[Keys.PRESENCE_STATE] = presenceState
            it[Keys.LAST_CONFIRMED_AT] = lastConfirmedAt
            it[Keys.PENDING_EXIT_AT] = pendingExitSinceAt
        }
    }

    suspend fun setLastKnownStationHost(host: String) {
        context.dataStore.edit { it[Keys.LAST_STATION_HOST] = host }
    }

    suspend fun setServerOffsetMs(offsetMs: Long) {
        context.dataStore.edit { it[Keys.SERVER_OFFSET_MS] = offsetMs }
    }

    suspend fun setLastScanAt(ts: Long) {
        context.dataStore.edit { it[Keys.LAST_SCAN_AT] = ts }
    }

    suspend fun setStaticSinceAt(ts: Long) {
        context.dataStore.edit { it[Keys.STATIC_SINCE_AT] = ts }
    }

    suspend fun cacheNearbyConfig(serviceId: String, secret: String) {
        context.dataStore.edit {
            it[Keys.NEARBY_SERVICE_ID] = serviceId
            it[Keys.NEARBY_SECRET] = secret
        }
    }

    suspend fun setCoexistenceStatus(role: String, otherAppBeatAtMs: Long) {
        context.dataStore.edit {
            it[Keys.CURRENT_APP_ROLE] = role
            it[Keys.OTHER_APP_BEAT_AT] = otherAppBeatAtMs
        }
    }

    suspend fun setConsecutiveMisses(misses: Int) {
        context.dataStore.edit { it[Keys.CONSECUTIVE_MISSES] = misses.coerceAtLeast(0) }
    }

    suspend fun setLastCheckResult(summaryArabic: String, atMs: Long) {
        context.dataStore.edit {
            it[Keys.LAST_CHECK_RESULT] = summaryArabic
            it[Keys.LAST_CHECK_AT] = atMs
        }
    }

    suspend fun recordStationSuccess(address: String, detail: String, atMs: Long) {
        context.dataStore.edit {
            it[Keys.STATION_LAST_SUCCESS_AT] = atMs
            it[Keys.STATION_LAST_TRIED_ADDRESS] = address
            it[Keys.STATION_LAST_DETAIL] = detail
        }
    }

    suspend fun recordStationFailure(address: String, reasonArabic: String, atMs: Long) {
        context.dataStore.edit {
            it[Keys.STATION_LAST_FAILURE_AT] = atMs
            it[Keys.STATION_LAST_FAILURE_REASON] = reasonArabic
            it[Keys.STATION_LAST_TRIED_ADDRESS] = address
        }
    }

    suspend fun clearSessionOnSignOut() {
        context.dataStore.edit {
            it.remove(Keys.ROLE)
            it.remove(Keys.PERSON_ID)
            it.remove(Keys.ACTIVE_SESSION_ID)
            it.remove(Keys.PRESENCE_STATE)
            it.remove(Keys.LAST_CONFIRMED_AT)
            it.remove(Keys.PENDING_EXIT_AT)
            it.remove(Keys.CONSECUTIVE_MISSES)
            it.remove(Keys.CURRENT_APP_ROLE)
            it.remove(Keys.OTHER_APP_BEAT_AT)
        }
    }
}
