package com.example.data.repository

import com.example.data.local.DawamDao
import com.example.data.local.LocalReceiptEntity
import com.example.data.local.PendingEventEntity
import com.example.data.local.PendingReplyEntity
import com.example.data.local.PendingSessionOpEntity
import com.example.domain.crypto.HmacSigner
import com.example.domain.model.Adjustment
import com.example.domain.model.AttendanceEvent
import com.example.domain.model.AuditEntry
import com.example.domain.model.DawamMessage
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GapEntry
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.model.GlobalSettings
import com.example.domain.model.LinkedDevice
import com.example.domain.model.MessageTemplate
import com.example.domain.model.MessageTemplatesDoc
import com.example.domain.model.PairingCode
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.PlaceSettings
import com.example.domain.model.Presence
import com.example.domain.model.SessionFlag
import com.example.domain.model.StationSettings
import com.example.domain.model.TrustLevel
import com.example.domain.model.WitnessEntry
import com.example.domain.model.WorkSession
import com.example.domain.station.ParsedStationPairing
import com.example.di.FirebaseClients
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DawamRepository @Inject constructor(
    private val firebase: FirebaseClients,
    private val dao: DawamDao
) {
    private val firestore get() = firebase.firestore
    private val auth get() = firebase.auth

    private val _streamErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val streamErrors: StateFlow<Map<String, String>> = _streamErrors.asStateFlow()

    private fun reportError(key: String, label: String, error: Throwable) {
        val msg = mapFirestoreErrorArabic(label, error)
        _streamErrors.update { it + (key to msg) }
    }

    private fun clearError(key: String) {
        _streamErrors.update { if (key in it) it - key else it }
    }

    private fun requireDb() = firestore
        ?: throw IllegalStateException("ملف google-services.json غير مضاف بعد.")
    // --- Real-Time Observers ---

    fun observeGlobalSettings(): Flow<GlobalSettings> {
        val db = firestore ?: return flowOf(GlobalSettings())
        return db.collection(FirestoreCollections.SETTINGS).document("global")
            .observeSnapshot(
                onError = { reportError("global", "الإعدادات العامة", it) },
                onRecovered = { clearError("global") }
            )
            .map { it?.toGlobalSettingsSafe() ?: GlobalSettings() }
            .catch { if (it is CancellationException) throw it; reportError("global", "الإعدادات العامة", it); emit(GlobalSettings()) }
    }

    fun observePlaceSettings(): Flow<PlaceSettings?> {
        val db = firestore ?: return flowOf(null)
        return db.collection(FirestoreCollections.SETTINGS).document("place")
            .observeSnapshot(
                onError = { reportError("place", "إعدادات المحل", it) },
                onRecovered = { clearError("place") }
            )
            .map { it?.toPlaceSettingsSafe() }
            .catch { if (it is CancellationException) throw it; reportError("place", "إعدادات المحل", it); emit(null) }
    }

    fun observeStationSettings(): Flow<StationSettings?> {
        val db = firestore ?: return flowOf(null)
        return db.collection(FirestoreCollections.SETTINGS).document("station")
            .observeSnapshot(
                onError = { reportError("station", "إعدادات المحطة", it) },
                onRecovered = { clearError("station") }
            )
            .map { it?.toStationSettingsSafe() }
            .catch { if (it is CancellationException) throw it; reportError("station", "إعدادات المحطة", it); emit(null) }
    }

    fun observeAdminStationSecret(): Flow<String> {
        val db = firestore ?: return flowOf("")
        return db.collection(FirestoreCollections.ADMIN_SECRETS).document("station")
            .observeSnapshot(
                onError = { reportError("station_secret", "سر المحطة", it) },
                onRecovered = { clearError("station_secret") }
            )
            .map { runCatching { it?.getString("secret").orEmpty() }.getOrDefault("") }
            .catch { if (it is CancellationException) throw it; emit("") }
    }

    fun observeMessageTemplates(): Flow<List<MessageTemplate>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.SETTINGS).document("messageTemplates")
            .observeSnapshot(
                onError = { reportError("templates", "قوالب الرسائل", it) },
                onRecovered = { clearError("templates") }
            )
            .map { it?.toMessageTemplatesSafe() ?: emptyList() }
            .catch { if (it is CancellationException) throw it; emit(emptyList()) }
    }

    fun observePeople(): Flow<List<Person>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.PEOPLE)
            .observeQuerySnapshots(
                label = "الأشخاص",
                onError = { reportError("people", "الأشخاص", it) },
                onRecovered = { clearError("people") }
            )
            .map { snap -> snap.documents.mapNotNull { it.toPersonSafe() } }
            .catch { if (it is CancellationException) throw it; reportError("people", "الأشخاص", it); emit(emptyList()) }
    }

    fun observePerson(personId: String): Flow<Person?> {
        val db = firestore ?: return flowOf(null)
        if (personId.isBlank()) return flowOf(null)
        return db.collection(FirestoreCollections.PEOPLE).document(personId)
            .observeSnapshot()
            .map { it?.toPersonSafe() }
            .catch { if (it is CancellationException) throw it; emit(null) }
    }

    fun observeAllDevices(): Flow<List<LinkedDevice>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.DEVICES)
            .observeQuerySnapshots(
                label = "الأجهزة",
                onError = { reportError("devices", "الأجهزة", it) },
                onRecovered = { clearError("devices") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toLinkedDeviceSafe() }
                    .sortedByDescending { runCatching { it.claimedAt?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; reportError("devices", "الأجهزة", it); emit(emptyList()) }
    }

    fun observeDevicesForPerson(personId: String): Flow<List<LinkedDevice>> {
        val db = firestore ?: return flowOf(emptyList())
        if (personId.isBlank()) return flowOf(emptyList())
        return db.collection(FirestoreCollections.DEVICES)
            .whereEqualTo("personId", personId)
            .observeQuerySnapshots(label = "أجهزة الشخص")
            .map { snap ->
                snap.documents.mapNotNull { it.toLinkedDeviceSafe() }
                    .sortedByDescending { runCatching { it.claimedAt?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; emit(emptyList()) }
    }

    fun observePairingCodes(): Flow<List<PairingCode>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.PAIRING)
            .observeQuerySnapshots(
                label = "أكواد الربط",
                onError = { reportError("pairing", "أكواد الربط", it) },
                onRecovered = { clearError("pairing") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toPairingCodeSafe() }
                    .sortedByDescending { runCatching { it.expiresAt?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; reportError("pairing", "أكواد الربط", it); emit(emptyList()) }
    }

    fun observePresences(): Flow<List<Presence>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.PRESENCE)
            .observeQuerySnapshots(
                label = "الحضور الآن",
                onError = { reportError("presences", "الحضور الآن", it) },
                onRecovered = { clearError("presences") }
            )
            .map { snap -> snap.documents.mapNotNull { it.toPresenceSafe() } }
            .catch { if (it is CancellationException) throw it; reportError("presences", "الحضور الآن", it); emit(emptyList()) }
    }

    fun observePresence(personId: String): Flow<Presence?> {
        val db = firestore ?: return flowOf(null)
        if (personId.isBlank()) return flowOf(null)
        return db.collection(FirestoreCollections.PRESENCE).document(personId)
            .observeSnapshot()
            .map { it?.toPresenceSafe() }
            .catch { if (it is CancellationException) throw it; emit(null) }
    }

    fun observeAllSessions(): Flow<List<WorkSession>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.SESSIONS)
            .orderBy("startAt", Query.Direction.DESCENDING)
            .limit(300)
            .observeQuerySnapshots(
                label = "الجلسات",
                onError = { reportError("sessions", "الجلسات", it) },
                onRecovered = { clearError("sessions") }
            )
            .map { snap -> snap.documents.mapNotNull { it.toWorkSessionSafe() } }
            .catch { if (it is CancellationException) throw it; reportError("sessions", "الجلسات", it); emit(emptyList()) }
    }

    fun observeSessionsForPerson(personId: String): Flow<List<WorkSession>> {
        val db = firestore ?: return flowOf(emptyList())
        if (personId.isBlank()) return flowOf(emptyList())
        return db.collection(FirestoreCollections.SESSIONS)
            .whereEqualTo("personId", personId)
            .observeQuerySnapshots(
                label = "جلسات الموظف",
                onError = { reportError("person_sessions", "جلسات الموظف", it) },
                onRecovered = { clearError("person_sessions") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toWorkSessionSafe() }
                    .sortedByDescending { runCatching { it.startAt?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; emit(emptyList()) }
    }

    fun observeEventsForPerson(personId: String): Flow<List<AttendanceEvent>> {
        val db = firestore ?: return flowOf(emptyList())
        if (personId.isBlank()) return flowOf(emptyList())
        return db.collection(FirestoreCollections.EVENTS)
            .whereEqualTo("personId", personId)
            .observeQuerySnapshots(
                label = "الأحداث",
                onError = { reportError("events", "الأحداث", it) },
                onRecovered = { clearError("events") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toAttendanceEventSafe() }
                    .sortedByDescending { runCatching { it.at?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; emit(emptyList()) }
    }

    fun observeAllHealth(): Flow<List<DeviceHealth>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.HEALTH)
            .observeQuerySnapshots(
                label = "صحة الجوالات",
                onError = { reportError("health", "صحة الجوالات", it) },
                onRecovered = { clearError("health") }
            )
            .map { snap -> snap.documents.mapNotNull { it.toDeviceHealthSafe() } }
            .catch { if (it is CancellationException) throw it; reportError("health", "صحة الجوالات", it); emit(emptyList()) }
    }

    fun observeHealth(personId: String): Flow<DeviceHealth?> {
        val db = firestore ?: return flowOf(null)
        if (personId.isBlank()) return flowOf(null)
        return db.collection(FirestoreCollections.HEALTH).document(personId)
            .observeSnapshot()
            .map { it?.toDeviceHealthSafe() }
            .catch { if (it is CancellationException) throw it; emit(null) }
    }

    fun observeAdjustments(): Flow<List<Adjustment>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.ADJUSTMENTS)
            .observeQuerySnapshots(
                label = "الحركات المالية",
                onError = { reportError("adjustments", "الحركات المالية", it) },
                onRecovered = { clearError("adjustments") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toAdjustmentSafe() }
                    .sortedByDescending { runCatching { it.date?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; reportError("adjustments", "الحركات المالية", it); emit(emptyList()) }
    }

    fun observeAudit(): Flow<List<AuditEntry>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.AUDIT)
            .orderBy("atServer", Query.Direction.DESCENDING)
            .limit(200)
            .observeQuerySnapshots(
                label = "سجل التدقيق",
                onError = { reportError("audit", "سجل التدقيق", it) },
                onRecovered = { clearError("audit") }
            )
            .map { snap -> snap.documents.mapNotNull { it.toAuditEntrySafe() } }
            .catch { if (it is CancellationException) throw it; reportError("audit", "سجل التدقيق", it); emit(emptyList()) }
    }

    fun observeAllMessages(): Flow<List<DawamMessage>> {
        val db = firestore ?: return flowOf(emptyList())
        return db.collection(FirestoreCollections.MESSAGES)
            .observeQuerySnapshots(
                label = "الرسائل",
                onError = { reportError("messages", "الرسائل", it) },
                onRecovered = { clearError("messages") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toDawamMessageSafe() }
                    .sortedByDescending { runCatching { it.createdAtServer?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; reportError("messages", "الرسائل", it); emit(emptyList()) }
    }

    fun observeMessagesForPerson(personId: String): Flow<List<DawamMessage>> {
        val db = firestore ?: return flowOf(emptyList())
        if (personId.isBlank()) return flowOf(emptyList())
        return db.collection(FirestoreCollections.MESSAGES)
            .whereEqualTo("personId", personId)
            .observeQuerySnapshots(
                label = "رسائل الموظف",
                onError = { reportError("person_messages", "رسائل الموظف", it) },
                onRecovered = { clearError("person_messages") }
            )
            .map { snap ->
                snap.documents.mapNotNull { it.toDawamMessageSafe() }
                    .sortedByDescending { runCatching { it.createdAtServer?.toDate()?.time }.getOrNull() ?: 0L }
            }
            .catch { if (it is CancellationException) throw it; emit(emptyList()) }
    }

    // --- Manager CRUD & Audit ---

    private fun actorUid(): String = auth?.currentUser?.uid ?: "unknown"

    private fun newAuditMap(
        action: String,
        targetType: String,
        targetId: String,
        before: Map<String, Any?>?,
        after: Map<String, Any?>?,
        reason: String
    ): Map<String, Any?> = mapOf(
        "actorUid" to actorUid(),
        "action" to action,
        "targetType" to targetType,
        "targetId" to targetId,
        "before" to before,
        "after" to after,
        "reason" to reason,
        "atServer" to FieldValue.serverTimestamp()
    )

    suspend fun createPerson(name: String, role: String, payConfig: PayConfig?): Result<String> = safeResult("createPerson") {
        val db = requireDb()
        val id = "p_" + UUID.randomUUID().toString().replace("-", "").take(10)
        val doc = mapOf(
            "name" to name.trim(),
            "role" to role,
            "active" to true,
            "payConfig" to payConfig
        )
        db.collection(FirestoreCollections.PEOPLE).document(id).set(doc).await()
        id
    }

    suspend fun updatePerson(person: Person): Result<Unit> = safeResult("updatePerson") {
        val db = requireDb()
        db.collection(FirestoreCollections.PEOPLE).document(person.id)
            .update(
                mapOf(
                    "name" to person.name.trim(),
                    "role" to person.role,
                    "active" to person.active,
                    "payConfig" to person.payConfig
                )
            ).await()
    }

    suspend fun generatePairingCode(personId: String, ttlHours: Int = 2): Result<String> = safeResult("generatePairingCode") {
        val db = requireDb()
        val code = HmacSigner.generateClaimCode8()
        val safeHours = ttlHours.coerceIn(1, 24)
        val expiresAt = Timestamp(Date(System.currentTimeMillis() + safeHours.toLong() * 3600_000L))
        // Write ONLY att_pairing/{code}; do NOT touch att_people.
        db.collection(FirestoreCollections.PAIRING).document(code)
            .set(mapOf("personId" to personId, "expiresAt" to expiresAt))
            .await()
        code
    }

    suspend fun revokePairingCode(code: String): Result<Unit> = safeResult("revokePairingCode") {
        val db = requireDb()
        db.collection(FirestoreCollections.PAIRING).document(code).delete().await()
    }

    suspend fun unlinkDevice(device: LinkedDevice, reason: String): Result<Unit> = safeResult("unlinkDevice") {
        val db = requireDb()
        val batch = db.batch()
        batch.delete(db.collection(FirestoreCollections.DEVICES).document(device.uid))
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "unlink_device",
                targetType = FirestoreCollections.DEVICES,
                targetId = device.uid,
                before = mapOf(
                    "personId" to device.personId,
                    "app" to device.app,
                    "deviceId" to device.deviceId
                ),
                after = null,
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun savePlaceSettings(place: PlaceSettings): Result<Unit> = safeResult("savePlaceSettings") {
        val db = requireDb()
        val wifiList = place.wifiFingerprint.map { entry ->
            mapOf(
                "bssid" to entry.bssid.lowercase(),
                "ssid" to entry.ssid,
                "avgRssi" to entry.avgRssi,
                "matchBySsid" to (entry.matchBySsid || entry.bssid.isBlank()),
                "manual" to entry.manual
            )
        }
        val bleList = place.ambientBle.map { b ->
            mapOf("id" to b.id, "avgRssi" to b.avgRssi)
        }
        val payload = mapOf(
            "lat" to place.lat,
            "lng" to place.lng,
            "radiusMeters" to place.radiusMeters,
            "wifiFingerprint" to wifiList,
            "ambientBle" to bleList,
            "wifiMatchMode" to place.wifiMatchMode.ifBlank { "any" }
        )
        db.collection(FirestoreCollections.SETTINGS).document("place").set(payload).await()
    }

    suspend fun saveStationPairing(parsed: ParsedStationPairing, host: String?): Result<Unit> = safeResult("saveStationPairing") {
        val db = requireDb()
        val batch = db.batch()
        val stationDoc = mapOf(
            "sid" to parsed.sid,
            "name" to parsed.name,
            "port" to parsed.port,
            "udp" to parsed.udp,
            "host" to host?.trim()?.takeIf { it.isNotEmpty() },
            "pairedAt" to FieldValue.serverTimestamp()
        )
        batch.set(db.collection(FirestoreCollections.SETTINGS).document("station"), stationDoc)
        batch.set(db.collection(FirestoreCollections.ADMIN_SECRETS).document("station"), mapOf("secret" to parsed.secret))
        batch.commit().await()
    }

    suspend fun updateGlobalSettingsAndRecalculate(
        newGlobal: GlobalSettings,
        allSessions: List<WorkSession>,
        peopleMap: Map<String, Person>
    ): Result<Int> = safeResult("updateGlobalSettings") {
        val db = requireDb()
        val batch = db.batch()
        batch.set(db.collection(FirestoreCollections.SETTINGS).document("global"), newGlobal)

        var updatedCount = 0
        for (s in allSessions) {
            if (s.source != "auto" || s.endAt == null) continue
            val minDuration = peopleMap[s.personId]?.payConfig?.overrides?.minSessionMinutes ?: newGlobal.minSessionMinutes
            val shouldBeVisit = s.durationMinutes < minDuration
            val hasVisit = SessionFlag.VISIT in s.flags
            if (shouldBeVisit != hasVisit) {
                val newFlags = if (shouldBeVisit) {
                    (s.flags + SessionFlag.VISIT).distinct()
                } else {
                    s.flags.filterNot { it == SessionFlag.VISIT }
                }
                batch.update(
                    db.collection(FirestoreCollections.SESSIONS).document(s.id),
                    mapOf(
                        "flags" to newFlags,
                        "updatedAtServer" to FieldValue.serverTimestamp()
                    )
                )
                updatedCount++
            }
        }
        batch.commit().await()
        updatedCount
    }

    // --- Manual Session Edits & Review Decisions (all batched with Audit!) ---

    suspend fun createManualSession(
        personId: String,
        startMillis: Long,
        endMillis: Long,
        note: String,
        reason: String
    ): Result<String> = safeResult("createManualSession") {
        val db = requireDb()
        require(endMillis > startMillis) { "وقت الانصراف يجب أن يكون بعد وقت الدخول" }
        val id = "sess_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val durationMin = ((endMillis - startMillis) / 60_000L).toInt().coerceAtLeast(1)
        val batch = db.batch()
        val sessionMap = mapOf(
            "personId" to personId,
            "startAt" to Timestamp(Date(startMillis)),
            "endAt" to Timestamp(Date(endMillis)),
            "durationMinutes" to durationMin,
            "trust" to TrustLevel.GREEN,
            "source" to "manual",
            "flags" to emptyList<String>(),
            "witnesses" to emptyList<Map<String, Any?>>(),
            "gaps" to emptyList<Map<String, Any?>>(),
            "note" to note.ifBlank { null },
            "createdAtServer" to FieldValue.serverTimestamp(),
            "updatedAtServer" to FieldValue.serverTimestamp()
        )
        batch.set(db.collection(FirestoreCollections.SESSIONS).document(id), sessionMap)
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "create_manual_session",
                targetType = FirestoreCollections.SESSIONS,
                targetId = id,
                before = null,
                after = mapOf("personId" to personId, "durationMinutes" to durationMin),
                reason = reason
            )
        )
        batch.commit().await()
        id
    }

    suspend fun editSessionTimes(
        session: WorkSession,
        newStartMillis: Long,
        newEndMillis: Long?,
        newNote: String?,
        reason: String
    ): Result<Unit> = safeResult("editSessionTimes") {
        val db = requireDb()
        if (newEndMillis != null) {
            require(newEndMillis > newStartMillis) { "وقت النهاية يجب أن يكون بعد وقت البداية" }
        }
        val duration = if (newEndMillis != null) ((newEndMillis - newStartMillis) / 60_000L).toInt() else 0
        val batch = db.batch()
        val ref = db.collection(FirestoreCollections.SESSIONS).document(session.id)
        batch.update(
            ref,
            mapOf(
                "startAt" to Timestamp(Date(newStartMillis)),
                "endAt" to newEndMillis?.let { Timestamp(Date(it)) },
                "durationMinutes" to duration,
                "note" to newNote,
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "edit_session",
                targetType = FirestoreCollections.SESSIONS,
                targetId = session.id,
                before = mapOf(
                    "startAt" to session.startAt,
                    "endAt" to session.endAt,
                    "durationMinutes" to session.durationMinutes
                ),
                after = mapOf(
                    "startAt" to Timestamp(Date(newStartMillis)),
                    "endAt" to newEndMillis?.let { Timestamp(Date(it)) },
                    "durationMinutes" to duration
                ),
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun deleteSession(session: WorkSession, reason: String): Result<Unit> = safeResult("deleteSession") {
        val db = requireDb()
        val batch = db.batch()
        batch.delete(db.collection(FirestoreCollections.SESSIONS).document(session.id))
        if (session.endAt == null) {
            batch.set(
                db.collection(FirestoreCollections.PRESENCE).document(session.personId),
                mapOf(
                    "state" to "OUT",
                    "openSessionId" to null,
                    "lastSignalAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
        }
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "delete_session",
                targetType = FirestoreCollections.SESSIONS,
                targetId = session.id,
                before = mapOf("personId" to session.personId, "durationMinutes" to session.durationMinutes),
                after = null,
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun approveOrMutateSessionFlags(
        session: WorkSession,
        newTrust: String,
        newFlags: List<String>,
        actionName: String,
        reason: String
    ): Result<Unit> = safeResult(actionName) {
        val db = requireDb()
        val batch = db.batch()
        batch.update(
            db.collection(FirestoreCollections.SESSIONS).document(session.id),
            mapOf(
                "trust" to newTrust,
                "flags" to newFlags.distinct(),
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = actionName,
                targetType = FirestoreCollections.SESSIONS,
                targetId = session.id,
                before = mapOf("trust" to session.trust, "flags" to session.flags),
                after = mapOf("trust" to newTrust, "flags" to newFlags.distinct()),
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun markSessionStale(session: WorkSession): Result<Unit> = safeResult("markSessionStale") {
        val db = requireDb()
        if (session.id.isBlank() || SessionFlag.STALE in session.flags) return@safeResult
        val newFlags = (session.flags + SessionFlag.STALE).distinct()
        db.collection(FirestoreCollections.SESSIONS).document(session.id)
            .update(
                mapOf(
                    "flags" to newFlags,
                    "trust" to TrustLevel.RED
                )
            ).await()
    }

    suspend fun closeStaleSessionAtLastSignal(
        session: WorkSession,
        lastSignalMillis: Long,
        reason: String
    ): Result<Unit> = safeResult("closeStaleSession") {
        val db = requireDb()
        val startMs = runCatching { session.startAt?.toDate()?.time }.getOrNull() ?: lastSignalMillis
        val safeEndMs = maxOf(lastSignalMillis, startMs + 60_000L)
        val durationMin = ((safeEndMs - startMs) / 60_000L).toInt().coerceAtLeast(1)
        val batch = db.batch()
        batch.update(
            db.collection(FirestoreCollections.SESSIONS).document(session.id),
            mapOf(
                "endAt" to Timestamp(Date(safeEndMs)),
                "durationMinutes" to durationMin,
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        if (session.personId.isNotBlank()) {
            batch.set(
                db.collection(FirestoreCollections.PRESENCE).document(session.personId),
                mapOf(
                    "state" to "OUT",
                    "openSessionId" to null,
                    "lastSignalAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
        }
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "close_stale_session",
                targetType = FirestoreCollections.SESSIONS,
                targetId = session.id,
                before = mapOf("endAt" to session.endAt, "flags" to session.flags),
                after = mapOf("endAt" to Timestamp(Date(safeEndMs)), "durationMinutes" to durationMin),
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun splitSession(
        session: WorkSession,
        splitAtMillis: Long,
        reason: String
    ): Result<Unit> = safeResult("splitSession") {
        val db = requireDb()
        val startMs = session.startAt?.toDate()?.time ?: error("بداية الجلسة غير معروفة")
        val endMs = session.endAt?.toDate()?.time ?: error("لا يمكن تقسيم جلسة مفتوحة")
        require(splitAtMillis in (startMs + 60_000L) until endMs) {
            "نقطة التقسيم يجب أن تكون بين البداية والنهاية"
        }
        val firstDur = ((splitAtMillis - startMs) / 60_000L).toInt()
        val secondDur = ((endMs - splitAtMillis) / 60_000L).toInt()
        val secondId = "sess_" + UUID.randomUUID().toString().replace("-", "").take(12)

        val batch = db.batch()
        batch.update(
            db.collection(FirestoreCollections.SESSIONS).document(session.id),
            mapOf(
                "endAt" to Timestamp(Date(splitAtMillis)),
                "durationMinutes" to firstDur,
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection(FirestoreCollections.SESSIONS).document(secondId),
            mapOf(
                "personId" to session.personId,
                "startAt" to Timestamp(Date(splitAtMillis)),
                "endAt" to Timestamp(Date(endMs)),
                "durationMinutes" to secondDur,
                "trust" to session.trust,
                "source" to "manual",
                "flags" to session.flags,
                "witnesses" to emptyList<Map<String, Any?>>(),
                "gaps" to emptyList<Map<String, Any?>>(),
                "note" to (session.note ?: "تقسيم من جلسة ${session.id}"),
                "createdAtServer" to FieldValue.serverTimestamp(),
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "split_session",
                targetType = FirestoreCollections.SESSIONS,
                targetId = session.id,
                before = mapOf("durationMinutes" to session.durationMinutes),
                after = mapOf("part1" to firstDur, "part2" to secondDur, "newSessionId" to secondId),
                reason = reason
            )
        )
        batch.commit().await()
    }

    suspend fun mergeSessions(
        first: WorkSession,
        second: WorkSession,
        reason: String
    ): Result<Unit> = safeResult("mergeSessions") {
        val db = requireDb()
        require(first.personId == second.personId) { "يجب أن تكون الجلستان لنفس الشخص" }
        val ordered = listOf(first, second).sortedBy { runCatching { it.startAt?.toDate()?.time }.getOrNull() ?: 0L }
        val a = ordered.getOrNull(0) ?: error("جلسة أولى غير صالحة")
        val b = ordered.getOrNull(1) ?: error("جلسة ثانية غير صالحة")
        val startMs = a.startAt?.toDate()?.time ?: error("بداية غير صالحة")
        val endMs = b.endAt?.toDate()?.time ?: error("يجب إغلاق الجلسة الثانية قبل الدمج")
        val dur = ((endMs - startMs) / 60_000L).toInt().coerceAtLeast(1)

        val batch = db.batch()
        batch.update(
            db.collection(FirestoreCollections.SESSIONS).document(a.id),
            mapOf(
                "endAt" to Timestamp(Date(endMs)),
                "durationMinutes" to dur,
                "source" to "manual",
                "flags" to (a.flags + b.flags).distinct().filterNot { it == SessionFlag.VISIT },
                "updatedAtServer" to FieldValue.serverTimestamp()
            )
        )
        batch.delete(db.collection(FirestoreCollections.SESSIONS).document(b.id))
        batch.set(
            db.collection(FirestoreCollections.AUDIT).document(),
            newAuditMap(
                action = "merge_sessions",
                targetType = FirestoreCollections.SESSIONS,
                targetId = a.id,
                before = mapOf("id1" to a.id, "id2" to b.id),
                after = mapOf("mergedId" to a.id, "durationMinutes" to dur),
                reason = reason
            )
        )
        batch.commit().await()
    }

    // --- Adjustments ---

    suspend fun addAdjustment(personId: String, type: String, amount: Double, note: String): Result<Unit> =
        safeResult("addAdjustment") {
            val db = requireDb()
            val id = "adj_" + UUID.randomUUID().toString().replace("-", "").take(10)
            db.collection(FirestoreCollections.ADJUSTMENTS).document(id).set(
                mapOf(
                    "personId" to personId,
                    "type" to type,
                    "amount" to amount,
                    "date" to Timestamp.now(),
                    "note" to note.trim()
                )
            ).await()
        }

    suspend fun deleteAdjustment(id: String): Result<Unit> = safeResult("deleteAdjustment") {
        val db = requireDb()
        db.collection(FirestoreCollections.ADJUSTMENTS).document(id).delete().await()
    }

    // --- Mandatory Messages (Admin) ---

    suspend fun sendMandatoryMessages(
        recipientPersonIds: List<String>,
        title: String,
        body: String,
        priority: String,
        requireReply: Boolean,
        replyOptions: List<String>,
        allowText: Boolean,
        showOverApps: Boolean,
        remindEveryMinutes: Int
    ): Result<String> = safeResult("sendMandatoryMessages") {
        val db = requireDb()
        require(recipientPersonIds.isNotEmpty()) { "اختر مستلماً واحداً على الأقل" }
        val groupId = "grp_" + UUID.randomUUID().toString().replace("-", "").take(10)
        val batch = db.batch()
        val uid = actorUid()

        for (pid in recipientPersonIds.distinct()) {
            val msgRef = db.collection(FirestoreCollections.MESSAGES).document()
            val payload = hashMapOf<String, Any?>(
                "personId" to pid,
                "groupId" to groupId,
                "title" to title.trim(),
                "body" to body.trim(),
                "priority" to priority,
                "requireReply" to requireReply,
                "replyOptions" to replyOptions,
                "allowText" to allowText,
                "showOverApps" to showOverApps,
                "remindEveryMinutes" to remindEveryMinutes,
                "createdBy" to uid,
                "createdAtServer" to FieldValue.serverTimestamp(),
                "status" to "sent",
                // All temporal fields MUST be created explicitly as null
                "deliveredAt" to null,
                "readAt" to null,
                "repliedAt" to null,
                "replyOption" to null,
                "replyText" to null,
                "remindNowAt" to null
            )
            batch.set(msgRef, payload)
        }
        batch.commit().await()
        groupId
    }

    suspend fun remindMessageNow(msgId: String): Result<Unit> = safeResult("remindMessageNow") {
        val db = requireDb()
        db.collection(FirestoreCollections.MESSAGES).document(msgId)
            .update("remindNowAt", FieldValue.serverTimestamp())
            .await()
    }

    suspend fun deleteMessageWithAudit(message: DawamMessage, reason: String): Result<Unit> =
        safeResult("deleteMessage") {
            val db = requireDb()
            val batch = db.batch()
            batch.delete(db.collection(FirestoreCollections.MESSAGES).document(message.id))
            batch.set(
                db.collection(FirestoreCollections.AUDIT).document(),
                newAuditMap(
                    action = "delete_message",
                    targetType = FirestoreCollections.MESSAGES,
                    targetId = message.id,
                    before = mapOf("personId" to message.personId, "title" to message.title, "status" to message.status),
                    after = null,
                    reason = reason
                )
            )
            batch.commit().await()
        }

    suspend fun saveMessageTemplates(items: List<MessageTemplate>): Result<Unit> =
        safeResult("saveMessageTemplates") {
            val db = requireDb()
            db.collection(FirestoreCollections.SETTINGS).document("messageTemplates")
                .set(MessageTemplatesDoc(items = items))
                .await()
        }

    // --- Employee / Attendance Engine Operations (Room-first) ---

    suspend fun recordEventLocally(personId: String, type: String, atMillis: Long, payload: Map<String, Any?> = emptyMap()): String {
        val eventId = "evt_" + UUID.randomUUID().toString()
        val json = JSONObject(payload).toString()
        dao.insertEvent(
            PendingEventEntity(
                id = eventId,
                personId = personId,
                type = type,
                atMillis = atMillis,
                payloadJson = json,
                synced = false
            )
        )
        return eventId
    }

    suspend fun recordStationReceiptLocally(
        sid: String,
        pid: String,
        did: String,
        ts: Long,
        nonce: String,
        sig: String,
        stationTs: Long
    ) {
        val id = "rcpt_" + UUID.randomUUID().toString()
        dao.insertReceipt(
            LocalReceiptEntity(
                id = id,
                sid = sid,
                pid = pid,
                did = did,
                ts = ts,
                nonce = nonce,
                sig = sig,
                stationTs = stationTs,
                synced = false
            )
        )
    }

    suspend fun enqueueMessageReply(
        msgId: String,
        requireReply: Boolean,
        replyOption: String?,
        replyText: String?
    ) {
        val newStatus = if (requireReply) "replied" else "read"
        dao.insertReply(
            PendingReplyEntity(
                msgId = msgId,
                status = newStatus,
                replyOption = replyOption,
                replyText = replyText?.trim()?.takeIf { it.isNotEmpty() },
                repliedAtMillis = System.currentTimeMillis(),
                synced = false
            )
        )
        dao.updateLocalMessageStatus(msgId, newStatus)
    }

    suspend fun markMessageDelivered(msgId: String) {
        val db = firestore ?: return
        try {
            db.collection(FirestoreCollections.MESSAGES).document(msgId)
                .update(
                    mapOf(
                        "status" to "delivered",
                        "deliveredAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
            // Offline, already updated by peer app, or rule rejection — ignore gracefully
        }
    }

    suspend fun enqueueSessionOpen(
        personId: String,
        sessionId: String,
        startAtMillis: Long,
        trust: String,
        flags: List<String>
    ) {
        val obj = JSONObject().apply {
            put("personId", personId)
            put("startAtMillis", startAtMillis)
            put("trust", trust)
            put("flags", JSONArray(flags))
        }
        dao.insertSessionOp(
            PendingSessionOpEntity(
                id = "op_open_$sessionId",
                sessionId = sessionId,
                personId = personId,
                opType = "OPEN",
                payloadJson = obj.toString(),
                synced = false
            )
        )
    }

    suspend fun enqueueSessionUpdate(
        personId: String,
        sessionId: String,
        trust: String,
        flags: List<String>,
        witnesses: List<Pair<String, Long>>,
        gaps: List<Pair<Long, Long>>
    ) {
        val obj = JSONObject().apply {
            put("trust", trust)
            put("flags", JSONArray(flags))
            put("witnesses", JSONArray().apply {
                witnesses.forEach { (pid, at) ->
                    put(JSONObject().put("personId", pid).put("atMillis", at))
                }
            })
            put("gaps", JSONArray().apply {
                gaps.forEach { (from, to) ->
                    put(JSONObject().put("fromMillis", from).put("toMillis", to))
                }
            })
        }
        dao.insertSessionOp(
            PendingSessionOpEntity(
                id = "op_upd_${sessionId}_${System.currentTimeMillis()}",
                sessionId = sessionId,
                personId = personId,
                opType = "UPDATE",
                payloadJson = obj.toString(),
                synced = false
            )
        )
    }

    suspend fun enqueueSessionClose(
        personId: String,
        sessionId: String,
        endAtMillis: Long,
        durationMinutes: Int,
        trust: String,
        flags: List<String>
    ) {
        val obj = JSONObject().apply {
            put("endAtMillis", endAtMillis)
            put("durationMinutes", durationMinutes)
            put("trust", trust)
            put("flags", JSONArray(flags))
        }
        dao.insertSessionOp(
            PendingSessionOpEntity(
                id = "op_close_$sessionId",
                sessionId = sessionId,
                personId = personId,
                opType = "CLOSE",
                payloadJson = obj.toString(),
                synced = false
            )
        )
    }

    suspend fun updatePresenceState(personId: String, state: String, openSessionId: String?) {
        val db = firestore ?: return
        try {
            db.collection(FirestoreCollections.PRESENCE).document(personId)
                .set(
                    mapOf(
                        "state" to state,
                        "openSessionId" to openSessionId,
                        "lastSignalAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
        } catch (_: Exception) {
        }
    }

    /**
     * Lightweight 5-minute coexistence heartbeat writing ONLY appBeats.dawam with merge,
     * preserving all other fields and appBeats.palhub.
     */
    suspend fun writeAppBeat(personId: String) {
        if (personId.isBlank()) return
        val db = firestore ?: return
        try {
            db.collection(FirestoreCollections.HEALTH).document(personId)
                .set(
                    mapOf(
                        "appBeats" to mapOf(
                            CoexistenceLogic.APP_DAWAM to FieldValue.serverTimestamp()
                        )
                    ),
                    SetOptions.merge()
                )
                .await()
        } catch (_: Exception) {
        }
    }

    suspend fun writeHealthSnapshot(health: DeviceHealth) {
        if (health.personId.isBlank()) return
        val db = firestore ?: return
        try {
            val map = mapOf(
                "lastHeartbeat" to FieldValue.serverTimestamp(),
                "permissions" to health.permissions,
                "batteryOptimizationIgnored" to health.batteryOptimizationIgnored,
                "batteryLevel" to health.batteryLevel,
                "charging" to health.charging,
                "appVersion" to health.appVersion,
                "lastScanAt" to health.lastScanAt,
                "deviceModel" to health.deviceModel,
                "notificationsGranted" to health.notificationsGranted,
                "overlayGranted" to health.overlayGranted,
                "fullScreenGranted" to health.fullScreenGranted,
                "messagesListenerAlive" to health.messagesListenerAlive,
                "appBeats" to mapOf(
                    CoexistenceLogic.APP_DAWAM to FieldValue.serverTimestamp()
                )
            )
            db.collection(FirestoreCollections.HEALTH).document(health.personId)
                .set(map, SetOptions.merge())
                .await()
        } catch (_: Exception) {
        }
    }
}
