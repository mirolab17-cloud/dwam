package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppPreferences
import com.example.data.local.DawamDao
import com.example.data.repository.FirestoreCollections
import com.example.di.FirebaseClients
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.attendance.CoexistenceLogic.CloseSessionDecision
import com.example.domain.attendance.CoexistenceLogic.OpenSessionDecision
import com.example.domain.model.TrustLevel
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val dao: DawamDao,
    private val firebase: FirebaseClients,
    private val prefs: AppPreferences
) : CoroutineWorker(appContext, params) {

    private val auth get() = firebase.auth
    private val firestore get() = firebase.firestore

    override suspend fun doWork(): Result {
        val currentAuth = auth ?: return Result.success()
        val db = firestore ?: return Result.success()
        if (currentAuth.currentUser == null) return Result.success()
        return try {
            syncReplies(db)
            syncEvents(db)
            syncReceipts(db)
            syncSessionOps(db)
            reconcilePresenceWithLocal(db)
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("DawamSyncWorker", "Sync failed, retrying with backoff", e)
            Result.retry()
        }
    }

    private suspend fun syncReplies(db: FirebaseFirestore) {
        val pending = dao.getUnsyncedReplies()
        for (reply in pending) {
            val docRef = db.collection(FirestoreCollections.MESSAGES).document(reply.msgId)
            val updates = if (reply.status == "replied") {
                mapOf(
                    "status" to "replied",
                    "repliedAt" to FieldValue.serverTimestamp(),
                    "replyOption" to reply.replyOption,
                    "replyText" to reply.replyText
                )
            } else {
                mapOf(
                    "status" to "read",
                    "readAt" to FieldValue.serverTimestamp()
                )
            }
            try {
                docRef.update(updates).await()
                dao.markReplySynced(reply.msgId)
            } catch (e: FirebaseFirestoreException) {
                // Single-reply rule: peer app may have already replied (PERMISSION_DENIED / FAILED_PRECONDITION / NOT_FOUND)
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                    e.code == FirebaseFirestoreException.Code.FAILED_PRECONDITION ||
                    e.code == FirebaseFirestoreException.Code.NOT_FOUND
                ) {
                    Log.w("DawamSyncWorker", "Reply rejected gracefully for ${reply.msgId}: ${e.code}")
                    dao.markReplySynced(reply.msgId)
                } else {
                    throw e
                }
            }
        }
    }

    private suspend fun syncEvents(db: FirebaseFirestore) {
        val pending = dao.getUnsyncedEvents()
        for (evt in pending) {
            val payloadMap = jsonObjectToMap(JSONObject(evt.payloadJson))
            val docRef = db.collection(FirestoreCollections.EVENTS).document(evt.id)
            docRef.set(
                mapOf(
                    "personId" to evt.personId,
                    "type" to evt.type,
                    "at" to Timestamp(Date(evt.atMillis)),
                    "atServer" to FieldValue.serverTimestamp(),
                    "payload" to payloadMap
                )
            ).await()
            dao.markEventSynced(evt.id)

            // Measure server clock offset to catch time_skew
            try {
                val snap = docRef.get().await()
                val serverAt = snap.getTimestamp("atServer")?.toDate()?.time
                if (serverAt != null) {
                    val skew = serverAt - evt.atMillis
                    prefs.setServerOffsetMs(skew)
                    if (abs(skew) > 120_000L) {
                        Log.w("DawamSyncWorker", "Clock skew detected: ${skew}ms")
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun syncReceipts(db: FirebaseFirestore) {
        val pending = dao.getUnsyncedReceipts()
        for (rcpt in pending) {
            val receiptMap = mapOf(
                "v" to 1,
                "sid" to rcpt.sid,
                "pid" to rcpt.pid,
                "did" to rcpt.did,
                "ts" to rcpt.ts,
                "nonce" to rcpt.nonce,
                "sig" to rcpt.sig
            )
            val eventDoc = mapOf(
                "personId" to rcpt.pid,
                "type" to "station_receipt",
                "at" to Timestamp(Date(rcpt.createdAtMillis)),
                "atServer" to FieldValue.serverTimestamp(),
                "payload" to mapOf(
                    "receipt" to receiptMap,
                    "stationTs" to rcpt.stationTs
                )
            )
            db.collection(FirestoreCollections.EVENTS).document(rcpt.id).set(eventDoc).await()
            dao.markReceiptSynced(rcpt.id)
        }
    }

    private suspend fun syncSessionOps(db: FirebaseFirestore) {
        val pending = dao.getUnsyncedSessionOps()
        for (op in pending) {
            val json = JSONObject(op.payloadJson)
            val sessRef = db.collection(FirestoreCollections.SESSIONS).document(op.sessionId)
            val presRef = db.collection(FirestoreCollections.PRESENCE).document(op.personId)

            when (op.opType) {
                "OPEN" -> {
                    val flags = jsonArrayToStrings(json.optJSONArray("flags"))
                    val sessionPayload = mapOf(
                        "personId" to op.personId,
                        "startAt" to Timestamp(Date(json.getLong("startAtMillis"))),
                        "endAt" to null,
                        "durationMinutes" to 0,
                        "trust" to json.optString("trust", TrustLevel.YELLOW),
                        "source" to "auto",
                        "flags" to flags,
                        "witnesses" to emptyList<Map<String, Any?>>(),
                        "gaps" to emptyList<Map<String, Any?>>(),
                        "note" to null,
                        "createdAtServer" to FieldValue.serverTimestamp(),
                        "updatedAtServer" to FieldValue.serverTimestamp()
                    )

                    // Transaction ensures only ONE open session across Dawam and PalHub.
                    val adoptedSession = db.runTransaction { tx ->
                        val presSnap = tx.get(presRef)
                        val existingOpen = presSnap.getString("openSessionId")
                        val existingState = presSnap.getString("state") ?: "IN"
                        when (val decision = CoexistenceLogic.decideOnOpenSession(existingOpen, op.sessionId)) {
                            is OpenSessionDecision.Adopt -> decision.sessionId to existingState
                            OpenSessionDecision.CreateNew -> {
                                tx.set(sessRef, sessionPayload, SetOptions.merge())
                                tx.set(
                                    presRef,
                                    mapOf(
                                        "state" to "IN",
                                        "openSessionId" to op.sessionId,
                                        "lastSignalAt" to FieldValue.serverTimestamp()
                                    ),
                                    SetOptions.merge()
                                )
                                null
                            }
                        }
                    }.await()

                    if (adoptedSession != null) {
                        val (adoptedId, adoptedState) = adoptedSession
                        val local = prefs.stateFlow.first()
                        prefs.updateAttendanceState(
                            openSessionId = adoptedId,
                            presenceState = adoptedState.ifBlank { "IN" },
                            lastConfirmedAt = maxOf(local.lastConfirmedInStoreAt, json.getLong("startAtMillis")),
                            pendingExitSinceAt = 0L
                        )
                    }
                }
                "UPDATE" -> {
                    val flags = jsonArrayToStrings(json.optJSONArray("flags"))
                    val witnessesArr = json.optJSONArray("witnesses")
                    val witnesses = mutableListOf<Map<String, Any?>>()
                    if (witnessesArr != null) {
                        for (i in 0 until witnessesArr.length()) {
                            val w = witnessesArr.getJSONObject(i)
                            witnesses.add(
                                mapOf(
                                    "personId" to w.getString("personId"),
                                    "at" to Timestamp(Date(w.getLong("atMillis")))
                                )
                            )
                        }
                    }
                    val gapsArr = json.optJSONArray("gaps")
                    val gaps = mutableListOf<Map<String, Any?>>()
                    if (gapsArr != null) {
                        for (i in 0 until gapsArr.length()) {
                            val g = gapsArr.getJSONObject(i)
                            gaps.add(
                                mapOf(
                                    "from" to Timestamp(Date(g.getLong("fromMillis"))),
                                    "to" to Timestamp(Date(g.getLong("toMillis")))
                                )
                            )
                        }
                    }
                    try {
                        sessRef.update(
                            mapOf(
                                "trust" to json.optString("trust", TrustLevel.YELLOW),
                                "flags" to flags,
                                "witnesses" to witnesses,
                                "gaps" to gaps,
                                "updatedAtServer" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } catch (e: FirebaseFirestoreException) {
                        if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                            Log.w("DawamSyncWorker", "Session ${op.sessionId} missing during UPDATE, skipping")
                        } else {
                            throw e
                        }
                    }
                }
                "CLOSE" -> {
                    val flags = jsonArrayToStrings(json.optJSONArray("flags"))
                    val endAtMs = json.getLong("endAtMillis")
                    val closeUpdates = mapOf(
                        "endAt" to Timestamp(Date(endAtMs)),
                        "durationMinutes" to json.optInt("durationMinutes", 0),
                        "trust" to json.optString("trust", TrustLevel.YELLOW),
                        "flags" to flags,
                        "updatedAtServer" to FieldValue.serverTimestamp()
                    )

                    // Idempotent transaction: only close if endAt == null; otherwise sync local to OUT.
                    val alreadyClosed = db.runTransaction { tx ->
                        val sessSnap = tx.get(sessRef)
                        val presSnap = tx.get(presRef)
                        val exists = sessSnap.exists()
                        val endAtPresent = exists && sessSnap.getTimestamp("endAt") != null
                        when (CoexistenceLogic.decideOnCloseSession(exists, endAtPresent)) {
                            CloseSessionDecision.CloseAndClearPresence -> {
                                tx.update(sessRef, closeUpdates)
                                val currentOpen = presSnap.getString("openSessionId")
                                if (currentOpen.isNullOrBlank() || currentOpen == op.sessionId) {
                                    tx.set(
                                        presRef,
                                        mapOf(
                                            "state" to "OUT",
                                            "openSessionId" to null,
                                            "lastSignalAt" to FieldValue.serverTimestamp()
                                        ),
                                        SetOptions.merge()
                                    )
                                }
                                false
                            }
                            CloseSessionDecision.AlreadyClosedSyncOut -> true
                        }
                    }.await()

                    if (alreadyClosed) {
                        val local = prefs.stateFlow.first()
                        if (local.activeOpenSessionId == op.sessionId || local.activeOpenSessionId.isBlank()) {
                            prefs.updateAttendanceState("", "OUT", maxOf(local.lastConfirmedInStoreAt, endAtMs), 0L)
                        }
                    }
                }
            }
            dao.markSessionOpSynced(op.id)
        }
    }

    private suspend fun reconcilePresenceWithLocal(db: FirebaseFirestore) {
        val local = prefs.stateFlow.first()
        val personId = local.personId
        if (personId.isBlank()) return
        try {
            val presSnap = db.collection(FirestoreCollections.PRESENCE).document(personId).get().await()
            if (!presSnap.exists()) return
            val remoteOpen = presSnap.getString("openSessionId").orEmpty()
            val remoteState = presSnap.getString("state") ?: if (remoteOpen.isNotBlank()) "IN" else "OUT"
            if (remoteOpen != local.activeOpenSessionId || remoteState != local.presenceState) {
                prefs.updateAttendanceState(
                    openSessionId = remoteOpen,
                    presenceState = remoteState,
                    lastConfirmedAt = local.lastConfirmedInStoreAt,
                    pendingExitSinceAt = if (remoteState == "TEMP_OUT") local.pendingExitSinceAt else 0L
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return List(arr.length()) { arr.getString(it) }
    }

    private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.get(k)
            map[k] = when (v) {
                is JSONObject -> jsonObjectToMap(v)
                is JSONArray -> List(v.length()) { idx ->
                    val elem = v.get(idx)
                    if (elem is JSONObject) jsonObjectToMap(elem) else elem
                }
                JSONObject.NULL -> null
                else -> v
            }
        }
        return map
    }

    companion object {
        private const val UNIQUE_WORK = "dawam_sync_work"

        fun enqueue(workManager: WorkManager) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}
