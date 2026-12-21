package com.example.domain.attendance

/**
 * Pure domain logic for side-by-side coexistence between Dawam and PalHub
 * on the same device. Unit-tested without live Firebase.
 */
object CoexistenceLogic {
    const val APP_DAWAM = "dawam"
    const val APP_PALHUB = "palhub"

    const val HEARTBEAT_INTERVAL_MS = 5 * 60_000L
    const val BEAT_FRESH_WINDOW_MS = 10 * 60_000L
    const val BACKUP_PRESENCE_CHECK_INTERVAL_MS = 15 * 60_000L

    enum class AppRole {
        PRIMARY,
        BACKUP;

        fun arabicLabel(): String = when (this) {
            PRIMARY -> "أساسي"
            BACKUP -> "احتياطي"
        }
    }

    sealed class OpenSessionDecision {
        data class Adopt(val sessionId: String) : OpenSessionDecision()
        data object CreateNew : OpenSessionDecision()
    }

    sealed class CloseSessionDecision {
        data object CloseAndClearPresence : CloseSessionDecision()
        data object AlreadyClosedSyncOut : CloseSessionDecision()
    }

    /**
     * Resolves whether [myApp] should act as PRIMARY or BACKUP.
     * An app is PRIMARY when:
     * - it is the configured [preferredApp] (default "dawam"), OR
     * - the other app's heartbeat is missing (null / <= 0) or older than/equal to 10 minutes.
     */
    fun resolveAppRole(
        preferredApp: String,
        otherAppBeatMillis: Long?,
        nowMillis: Long,
        myApp: String = APP_DAWAM
    ): AppRole {
        val normalizedPreferred = preferredApp.trim().lowercase().ifBlank { APP_DAWAM }
        val normalizedMe = myApp.trim().lowercase()
        if (normalizedPreferred == normalizedMe) {
            return AppRole.PRIMARY
        }
        if (otherAppBeatMillis == null || otherAppBeatMillis <= 0L) {
            return AppRole.PRIMARY
        }
        val ageMs = nowMillis - otherAppBeatMillis
        return if (ageMs < BEAT_FRESH_WINDOW_MS) {
            AppRole.BACKUP
        } else {
            AppRole.PRIMARY
        }
    }

    /**
     * Enforces single open session using att_presence/{personId}.openSessionId.
     * If another open session already exists, adopt it instead of creating a second one.
     */
    fun decideOnOpenSession(
        existingOpenSessionId: String?,
        requestedSessionId: String
    ): OpenSessionDecision {
        val cleanExisting = existingOpenSessionId?.trim().orEmpty()
        return if (cleanExisting.isNotEmpty() && cleanExisting != requestedSessionId) {
            OpenSessionDecision.Adopt(cleanExisting)
        } else {
            OpenSessionDecision.CreateNew
        }
    }

    /**
     * Idempotent close decision for a session transaction.
     * Closes and clears presence only if the session still exists and has endAt == null.
     */
    fun decideOnCloseSession(
        sessionExists: Boolean,
        sessionEndAtPresent: Boolean
    ): CloseSessionDecision {
        return if (sessionExists && !sessionEndAtPresent) {
            CloseSessionDecision.CloseAndClearPresence
        } else {
            CloseSessionDecision.AlreadyClosedSyncOut
        }
    }

    /**
     * Builds the exact att_devices/{uid} document written during device pairing.
     * Contains no extra fields and never touches att_people or deletes att_pairing.
     */
    fun buildDeviceClaimPayload(
        personId: String,
        app: String,
        deviceId: String,
        claimCode: String,
        claimedAt: Any
    ): Map<String, Any> = linkedMapOf(
        "personId" to personId,
        "app" to app,
        "deviceId" to deviceId,
        "claimCode" to claimCode,
        "claimedAt" to claimedAt
    )

    fun isOtherAppName(myApp: String): String =
        if (myApp == APP_DAWAM) APP_PALHUB else APP_DAWAM
}
