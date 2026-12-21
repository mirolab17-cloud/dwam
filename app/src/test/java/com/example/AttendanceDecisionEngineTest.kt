package com.example

import com.example.domain.attendance.AttendanceDecisionEngine
import com.example.domain.attendance.AttendanceDecisionEngine.Decision
import com.example.domain.attendance.AttendanceDecisionEngine.SignalInputs
import com.example.domain.attendance.AttendanceDecisionEngine.Snapshot
import com.example.domain.model.Presence
import com.example.domain.model.WorkSession
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class AttendanceDecisionEngineTest {

    private val t0 = 1_700_000_000_000L
    private val min = 60_000L
    private val hour = 3_600_000L

    @Test
    fun enterWhenNoOpenSessionAndAnySignalConfirmed() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("", "OUT", 0L, 0L, 0),
            signals = SignalInputs(wifiMatched = true, stationOk = false, witnessFound = false, placeCalibrated = true),
            nowMillis = t0
        )
        assertTrue(decision is Decision.OpenSession)
        assertEquals(t0, (decision as Decision.OpenSession).startAtMillis)
        assertTrue(decision.summaryArabic.contains("Wi-Fi"))
    }

    @Test
    fun uncalibratedPlaceSkipsOpenWhenNoStationOrWitness() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("", "OUT", 0L, 0L, 0),
            signals = SignalInputs(wifiMatched = true, stationOk = false, witnessFound = false, placeCalibrated = false),
            nowMillis = t0
        )
        assertTrue(decision is Decision.StayOut)
        assertTrue((decision as Decision.StayOut).skippedUncalibrated)
    }

    @Test
    fun oneMissDoesNotCloseOrEnterTempOut() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("s_1", "IN", t0, 0L, consecutiveMisses = 0),
            signals = SignalInputs(wifiMatched = false, stationOk = false, witnessFound = false, placeCalibrated = true),
            nowMillis = t0 + 5 * min,
            missesToExit = 2,
            exitGraceMinutes = 10
        )
        assertTrue(decision is Decision.KeepWaiting)
        val wait = decision as Decision.KeepWaiting
        assertEquals(1, wait.newConsecutiveMisses)
        assertEquals("IN", wait.presenceState)
    }

    @Test
    fun twoConsecutiveMissesEnterTempOutAtLastConfirmedSignal() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("s_1", "IN", lastConfirmedInStoreAt = t0, pendingExitSinceAt = 0L, consecutiveMisses = 1),
            signals = SignalInputs(wifiMatched = false, stationOk = false, witnessFound = false, placeCalibrated = true),
            nowMillis = t0 + 10 * min,
            missesToExit = 2,
            exitGraceMinutes = 10
        )
        assertTrue(decision is Decision.EnterTempOut)
        val temp = decision as Decision.EnterTempOut
        assertEquals(2, temp.newConsecutiveMisses)
        assertEquals(t0, temp.pendingExitSinceAt)
    }

    @Test
    fun signalReturningInsideGraceRecordsGapAndKeepsSession() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("s_1", "TEMP_OUT", lastConfirmedInStoreAt = t0, pendingExitSinceAt = t0, consecutiveMisses = 2),
            signals = SignalInputs(wifiMatched = false, stationOk = true, witnessFound = false, placeCalibrated = true),
            nowMillis = t0 + 6 * min,
            missesToExit = 2,
            exitGraceMinutes = 10
        )
        assertTrue(decision is Decision.KeepInAndConfirm)
        val keep = decision as Decision.KeepInAndConfirm
        assertNotNull(keep.recordedGap)
        assertEquals(t0, keep.recordedGap?.first)
        assertEquals(t0 + 6 * min, keep.recordedGap?.second)
        assertEquals(t0 + 6 * min, keep.newLastConfirmedAt)
        assertTrue(keep.summaryArabic.contains("المحطة"))
    }

    @Test
    fun closeAfterGraceUsesLastConfirmedInStoreAtNotClosingTime() {
        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = Snapshot("s_1", "TEMP_OUT", lastConfirmedInStoreAt = t0, pendingExitSinceAt = t0, consecutiveMisses = 2),
            signals = SignalInputs(wifiMatched = false, stationOk = false, witnessFound = false, placeCalibrated = true),
            nowMillis = t0 + 25 * min,
            missesToExit = 2,
            exitGraceMinutes = 10
        )
        assertTrue(decision is Decision.CloseSession)
        assertEquals(t0, (decision as Decision.CloseSession).endAtMillis)
    }

    @Test
    fun staleSessionWithoutHeartbeatsDetectedAfterThreshold() {
        val lastTs = Timestamp(Date(t0))
        val openSession = WorkSession(id = "s_stale", personId = "p_1", startAt = lastTs, endAt = null, updatedAtServer = lastTs)
        val presence = Presence(personId = "p_1", state = "IN", openSessionId = "s_stale", lastSignalAt = lastTs)

        // Within 3h -> not stale
        assertFalse(AttendanceDecisionEngine.isSessionStale(openSession, presence, t0 + 2 * hour, staleHoursToReview = 3))
        // Past 3h -> stale
        assertTrue(AttendanceDecisionEngine.isSessionStale(openSession, presence, t0 + 3 * hour + min, staleHoursToReview = 3))
        // Closed session -> never stale
        val closed = openSession.copy(endAt = Timestamp(Date(t0 + hour)))
        assertFalse(AttendanceDecisionEngine.isSessionStale(closed, presence, t0 + 10 * hour, staleHoursToReview = 3))
    }
}
