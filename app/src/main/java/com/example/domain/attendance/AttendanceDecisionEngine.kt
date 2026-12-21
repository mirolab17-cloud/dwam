package com.example.domain.attendance

import com.example.domain.model.Presence
import com.example.domain.model.WorkSession

/**
 * Pure, Firebase-free state machine for signal-based attendance presence detection.
 *
 * Rules:
 * - Any ONE signal (Wi-Fi match, station receipt, or Nearby witness) confirms "IN".
 * - Without a calibrated place, do NOT open a session from geofence alone.
 * - While a session is open, 1 miss does NOT close or enter TEMP_OUT.
 * - Reaching [missesToExit] consecutive misses transitions IN -> TEMP_OUT with
 *   pendingExitSinceAt = lastConfirmedInStoreAt (fallback to now).
 * - If a signal returns during TEMP_OUT before exitGraceMinutes elapse, record a gap
 *   and return to IN (keeping the same session open).
 * - If no signal returns and (now - pendingExitSinceAt) >= exitGraceMinutes, close the
 *   session with endAt = lastConfirmedInStoreAt (NOT the closing check time).
 * - Manager detects stale open sessions when no signal/update arrived for > staleHoursToReview hours.
 */
object AttendanceDecisionEngine {

    data class Snapshot(
        val openSessionId: String,
        val presenceState: String, // "OUT" | "IN" | "TEMP_OUT"
        val lastConfirmedInStoreAt: Long,
        val pendingExitSinceAt: Long,
        val consecutiveMisses: Int
    )

    data class SignalInputs(
        val wifiMatched: Boolean,
        val stationOk: Boolean,
        val witnessFound: Boolean,
        val placeCalibrated: Boolean
    ) {
        val anyConfirmed: Boolean get() = wifiMatched || stationOk || witnessFound

        fun arabicSummary(): String {
            val reasons = buildList {
                if (wifiMatched) add("Wi-Fi")
                if (stationOk) add("المحطة")
                if (witnessFound) add("شاهد")
            }
            return if (reasons.isNotEmpty()) {
                "داخل المحل بسبب: ${reasons.joinToString(" / ")}"
            } else {
                "خارج المحل (لم تصل أي إشارة)"
            }
        }
    }

    sealed class Decision {
        data class StayOut(
            val summaryArabic: String,
            val skippedUncalibrated: Boolean = false
        ) : Decision()

        data class OpenSession(
            val startAtMillis: Long,
            val summaryArabic: String
        ) : Decision()

        data class KeepInAndConfirm(
            val newLastConfirmedAt: Long,
            val recordedGap: Pair<Long, Long>?,
            val summaryArabic: String
        ) : Decision()

        data class KeepWaiting(
            val newConsecutiveMisses: Int,
            val presenceState: String,
            val summaryArabic: String
        ) : Decision()

        data class EnterTempOut(
            val newConsecutiveMisses: Int,
            val pendingExitSinceAt: Long,
            val summaryArabic: String
        ) : Decision()

        data class CloseSession(
            val endAtMillis: Long,
            val summaryArabic: String
        ) : Decision()
    }

    fun evaluate(
        snapshot: Snapshot,
        signals: SignalInputs,
        nowMillis: Long,
        missesToExit: Int = 2,
        exitGraceMinutes: Int = 10
    ): Decision {
        val safeMissesToExit = missesToExit.coerceIn(1, 10)
        val safeGraceMs = exitGraceMinutes.coerceAtLeast(1) * 60_000L
        val summary = signals.arabicSummary()
        val hasOpenSession = snapshot.openSessionId.isNotBlank()

        if (!hasOpenSession) {
            if (!signals.anyConfirmed) {
                return Decision.StayOut(summaryArabic = summary)
            }
            // Do not open a session relying only on geofence when place is uncalibrated
            if (!signals.placeCalibrated && !signals.stationOk && !signals.witnessFound) {
                return Decision.StayOut(
                    summaryArabic = "المحل غير معايَر — لم تُفتح جلسة",
                    skippedUncalibrated = true
                )
            }
            return Decision.OpenSession(
                startAtMillis = nowMillis,
                summaryArabic = summary
            )
        }

        // Session is currently open
        if (signals.anyConfirmed) {
            val gap = if (snapshot.presenceState == "TEMP_OUT" && snapshot.pendingExitSinceAt > 0L) {
                snapshot.pendingExitSinceAt to nowMillis
            } else {
                null
            }
            return Decision.KeepInAndConfirm(
                newLastConfirmedAt = nowMillis,
                recordedGap = gap,
                summaryArabic = summary
            )
        }

        // Session open, NO signal confirmed
        val nextMisses = snapshot.consecutiveMisses + 1

        if (snapshot.presenceState == "TEMP_OUT") {
            val pendingSince = snapshot.pendingExitSinceAt.takeIf { it > 0L }
                ?: snapshot.lastConfirmedInStoreAt.takeIf { it > 0L }
                ?: nowMillis
            return if ((nowMillis - pendingSince) >= safeGraceMs) {
                val closeEnd = snapshot.lastConfirmedInStoreAt.takeIf { it > 0L } ?: pendingSince
                Decision.CloseSession(
                    endAtMillis = closeEnd,
                    summaryArabic = "تم إغلاق الجلسة عند آخر إشارة مؤكدة"
                )
            } else {
                Decision.KeepWaiting(
                    newConsecutiveMisses = nextMisses,
                    presenceState = "TEMP_OUT",
                    summaryArabic = "خروج مؤقت — بانتظار انتهاء المهلة"
                )
            }
        }

        // Currently IN (or unknown)
        return if (nextMisses >= safeMissesToExit) {
            val pendingExitSince = snapshot.lastConfirmedInStoreAt.takeIf { it > 0L } ?: nowMillis
            Decision.EnterTempOut(
                newConsecutiveMisses = nextMisses,
                pendingExitSinceAt = pendingExitSince,
                summaryArabic = "فشل $nextMisses فحوصات متتالية — خروج مؤقت"
            )
        } else {
            Decision.KeepWaiting(
                newConsecutiveMisses = nextMisses,
                presenceState = "IN",
                summaryArabic = "لم تصل إشارة ($nextMisses / $safeMissesToExit) — الجلسة مستمرة"
            )
        }
    }

    /**
     * Returns the best known last-signal timestamp in milliseconds for an open session:
     * prefers att_presence.lastSignalAt, then session.updatedAtServer, then session.startAt.
     */
    fun lastSignalMillisForSession(session: WorkSession, presence: Presence?): Long? {
        val presMs = runCatching { presence?.lastSignalAt?.toDate()?.time }.getOrNull()?.takeIf { it > 0L }
        val updMs = runCatching { session.updatedAtServer?.toDate()?.time }.getOrNull()?.takeIf { it > 0L }
        val startMs = runCatching { session.startAt?.toDate()?.time }.getOrNull()?.takeIf { it > 0L }
        return listOfNotNull(presMs, updMs, startMs).maxOrNull()
    }

    /**
     * Checks whether an open session is stale (no confirmed signal / heartbeat update for more than
     * [staleHoursToReview] hours).
     */
    fun isSessionStale(
        session: WorkSession,
        presence: Presence?,
        nowMillis: Long,
        staleHoursToReview: Int = 3
    ): Boolean {
        if (session.endAt != null) return false
        val thresholdMs = staleHoursToReview.coerceAtLeast(1) * 3_600_000L
        val lastMs = lastSignalMillisForSession(session, presence) ?: return false
        return (nowMillis - lastMs) > thresholdMs
    }
}
