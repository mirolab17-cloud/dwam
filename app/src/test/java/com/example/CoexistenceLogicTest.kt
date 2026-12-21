package com.example

import com.example.data.repository.FirestoreCollections
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.attendance.CoexistenceLogic.AppRole
import com.example.domain.attendance.CoexistenceLogic.CloseSessionDecision
import com.example.domain.attendance.CoexistenceLogic.OpenSessionDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoexistenceLogicTest {

    @Test
    fun `all firestore collections use att_ prefix`() {
        assertEquals("att_admins", FirestoreCollections.ADMINS)
        assertEquals("att_settings", FirestoreCollections.SETTINGS)
        assertEquals("att_adminSecrets", FirestoreCollections.ADMIN_SECRETS)
        assertEquals("att_people", FirestoreCollections.PEOPLE)
        assertEquals("att_pairing", FirestoreCollections.PAIRING)
        assertEquals("att_devices", FirestoreCollections.DEVICES)
        assertEquals("att_presence", FirestoreCollections.PRESENCE)
        assertEquals("att_sessions", FirestoreCollections.SESSIONS)
        assertEquals("att_events", FirestoreCollections.EVENTS)
        assertEquals("att_health", FirestoreCollections.HEALTH)
        assertEquals("att_adjustments", FirestoreCollections.ADJUSTMENTS)
        assertEquals("att_audit", FirestoreCollections.AUDIT)
        assertEquals("att_messages", FirestoreCollections.MESSAGES)
    }

    @Test
    fun `dawam is primary when preferredApp is dawam or blank`() {
        val now = 1_000_000L
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("dawam", now - 1000L, now, CoexistenceLogic.APP_DAWAM)
        )
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("", now - 1000L, now, CoexistenceLogic.APP_DAWAM)
        )
    }

    @Test
    fun `dawam enters backup when palhub is preferred and its beat is fresh`() {
        val now = 1_000_000L
        val fiveMinAgo = now - 5 * 60_000L
        assertEquals(
            AppRole.BACKUP,
            CoexistenceLogic.resolveAppRole("palhub", fiveMinAgo, now, CoexistenceLogic.APP_DAWAM)
        )
        val nineMinFiftyNineSecAgo = now - (10 * 60_000L - 1_000L)
        assertEquals(
            AppRole.BACKUP,
            CoexistenceLogic.resolveAppRole("palhub", nineMinFiftyNineSecAgo, now, CoexistenceLogic.APP_DAWAM)
        )
    }

    @Test
    fun `dawam takes over as primary when palhub beat is stale or missing and returns to backup when fresh`() {
        val now = 2_000_000L
        // Missing / null
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("palhub", null, now, CoexistenceLogic.APP_DAWAM)
        )
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("palhub", 0L, now, CoexistenceLogic.APP_DAWAM)
        )
        // Stale (>= 10 min)
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("palhub", now - 10 * 60_000L, now, CoexistenceLogic.APP_DAWAM)
        )
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("palhub", now - 15 * 60_000L, now, CoexistenceLogic.APP_DAWAM)
        )
        // Returns to BACKUP once palhub resumes beating
        assertEquals(
            AppRole.BACKUP,
            CoexistenceLogic.resolveAppRole("palhub", now - 60_000L, now, CoexistenceLogic.APP_DAWAM)
        )
    }

    @Test
    fun `adopt existing open session from presence instead of creating a second one`() {
        val adopt = CoexistenceLogic.decideOnOpenSession(
            existingOpenSessionId = "sess_from_palhub",
            requestedSessionId = "sess_from_dawam"
        )
        assertEquals(OpenSessionDecision.Adopt("sess_from_palhub"), adopt)

        val createNewNull = CoexistenceLogic.decideOnOpenSession(null, "sess_from_dawam")
        assertEquals(OpenSessionDecision.CreateNew, createNewNull)

        val createNewBlank = CoexistenceLogic.decideOnOpenSession("   ", "sess_from_dawam")
        assertEquals(OpenSessionDecision.CreateNew, createNewBlank)

        val sameId = CoexistenceLogic.decideOnOpenSession("sess_same", "sess_same")
        assertEquals(OpenSessionDecision.CreateNew, sameId)
    }

    @Test
    fun `session close decision is idempotent`() {
        assertEquals(
            CloseSessionDecision.CloseAndClearPresence,
            CoexistenceLogic.decideOnCloseSession(sessionExists = true, sessionEndAtPresent = false)
        )
        assertEquals(
            CloseSessionDecision.AlreadyClosedSyncOut,
            CoexistenceLogic.decideOnCloseSession(sessionExists = true, sessionEndAtPresent = true)
        )
        assertEquals(
            CloseSessionDecision.AlreadyClosedSyncOut,
            CoexistenceLogic.decideOnCloseSession(sessionExists = false, sessionEndAtPresent = false)
        )
    }

    @Test
    fun `device claim payload contains only att_devices fields and no person fields`() {
        val payload = CoexistenceLogic.buildDeviceClaimPayload(
            personId = "p_123",
            app = CoexistenceLogic.APP_DAWAM,
            deviceId = "dev-abc",
            claimCode = "ABCD1234",
            claimedAt = "SERVER_TS"
        )
        assertEquals(
            setOf("personId", "app", "deviceId", "claimCode", "claimedAt"),
            payload.keys
        )
        assertEquals("p_123", payload["personId"])
        assertEquals("dawam", payload["app"])
        assertEquals("dev-abc", payload["deviceId"])
        assertEquals("ABCD1234", payload["claimCode"])
        assertEquals("SERVER_TS", payload["claimedAt"])
        assertFalse(payload.containsKey("authUid"))
    }

    @Test
    fun `palhub perspective mirrors role election cleanly`() {
        val now = 3_000_000L
        assertEquals(
            AppRole.BACKUP,
            CoexistenceLogic.resolveAppRole("dawam", now - 2 * 60_000L, now, CoexistenceLogic.APP_PALHUB)
        )
        assertEquals(
            AppRole.PRIMARY,
            CoexistenceLogic.resolveAppRole("dawam", now - 11 * 60_000L, now, CoexistenceLogic.APP_PALHUB)
        )
    }
}
