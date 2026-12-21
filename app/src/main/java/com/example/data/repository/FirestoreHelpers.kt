package com.example.data.repository

import android.util.Log
import com.example.domain.model.Adjustment
import com.example.domain.model.AttendanceEvent
import com.example.domain.model.AuditEntry
import com.example.domain.model.BleEntry
import com.example.domain.model.DawamMessage
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GapEntry
import com.example.domain.model.GlobalSettings
import com.example.domain.model.LinkedDevice
import com.example.domain.model.MessageTemplate
import com.example.domain.model.PairingCode
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.PersonOverrides
import com.example.domain.model.PlaceSettings
import com.example.domain.model.Presence
import com.example.domain.model.StationSettings
import com.example.domain.model.TrustLevel
import com.example.domain.model.WifiFingerprintEntry
import com.example.domain.model.WitnessEntry
import com.example.domain.model.WorkSession
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.retryWhen
import java.util.Date
import kotlin.math.min

private val URL_REGEX = Regex("""https?://\S+""")

/**
 * Converts a Firestore exception into a user-facing Arabic error message,
 * detecting missing composite indexes (with clickable link) and permission denials.
 */
fun mapFirestoreErrorArabic(contextLabel: String, error: Throwable): String {
    val fsEx = error as? FirebaseFirestoreException
    val msg = error.message.orEmpty()
    val code = fsEx?.code

    return when {
        code == FirebaseFirestoreException.Code.FAILED_PRECONDITION &&
            (msg.contains("index", ignoreCase = true) || msg.contains("https://console.firebase.google.com")) -> {
            val url = URL_REGEX.find(msg)?.value
            if (url != null) {
                "هذا الاستعلام يحتاج فهرسًا ($contextLabel). افتح الرابط لإنشائه: $url"
            } else {
                "هذا الاستعلام يحتاج فهرسًا مركبًا في Firestore ($contextLabel)."
            }
        }
        code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
            msg.contains("PERMISSION_DENIED", ignoreCase = true) -> {
            "صلاحية القراءة مرفوضة ($contextLabel) من قواعد الأمان (PERMISSION_DENIED)."
        }
        code == FirebaseFirestoreException.Code.UNAVAILABLE ||
            msg.contains("UNAVAILABLE", ignoreCase = true) -> {
            "تعذر الاتصال بـ Firestore مؤقتًا ($contextLabel). جارٍ إعادة المحاولة..."
        }
        else -> {
            "تعذر تحميل $contextLabel: ${msg.ifBlank { "خطأ غير متوقع" }}"
        }
    }
}

fun isRetryableFirestoreError(error: Throwable): Boolean {
    val fsEx = error as? FirebaseFirestoreException ?: return true
    return when (fsEx.code) {
        FirebaseFirestoreException.Code.FAILED_PRECONDITION,
        FirebaseFirestoreException.Code.PERMISSION_DENIED,
        FirebaseFirestoreException.Code.UNAUTHENTICATED,
        FirebaseFirestoreException.Code.INVALID_ARGUMENT -> false
        else -> true
    }
}

fun DocumentReference.observeSnapshot(
    onError: ((Throwable) -> Unit)? = null,
    onRecovered: (() -> Unit)? = null
): Flow<DocumentSnapshot?> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
        if (error != null) {
            Log.e("DawamFirestore", "Listen error on $path: ${error.code}", error)
            onError?.invoke(error)
            close(error)
            return@addSnapshotListener
        }
        onRecovered?.invoke()
        trySend(snapshot)
    }
    awaitClose { registration.remove() }
}.retryWhen { cause, attempt ->
    if (cause is CancellationException) throw cause
    if (!isRetryableFirestoreError(cause) && attempt >= 1L) {
        // Still retry slowly for permission/index in case rules/indexes are deployed while open
        val backoffMs = min(60_000L, 15_000L * (attempt + 1))
        delay(backoffMs)
        true
    } else {
        val backoffMs = min(60_000L, 2_000L * (1L shl attempt.toInt().coerceAtMost(5)))
        Log.w("DawamFirestore", "Retrying doc listener $path in ${backoffMs}ms (attempt $attempt)")
        delay(backoffMs)
        true
    }
}

fun Query.observeQuerySnapshots(
    label: String = "query",
    onError: ((Throwable) -> Unit)? = null,
    onRecovered: (() -> Unit)? = null
): Flow<QuerySnapshot> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
        if (error != null) {
            Log.e("DawamFirestore", "Query listen error ($label): ${error.code}", error)
            onError?.invoke(error)
            close(error)
            return@addSnapshotListener
        }
        if (snapshot != null) {
            onRecovered?.invoke()
            trySend(snapshot)
        }
    }
    awaitClose { registration.remove() }
}.retryWhen { cause, attempt ->
    if (cause is CancellationException) throw cause
    val backoffMs = if (isRetryableFirestoreError(cause)) {
        min(60_000L, 2_000L * (1L shl attempt.toInt().coerceAtMost(5)))
    } else {
        min(60_000L, 20_000L * (attempt + 1).coerceAtMost(3))
    }
    Log.w("DawamFirestore", "Retrying query listener ($label) in ${backoffMs}ms (attempt $attempt)")
    delay(backoffMs)
    true
}

inline fun <reified T : Any> DocumentSnapshot.safeToObject(tag: String): T? {
    return runCatching {
        if (!exists()) return null
        toObject(T::class.java)
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed $tag doc id=$id: ${e.javaClass.simpleName}: ${e.message}")
    }.getOrNull()
}

// --- Tolerant primitive readers (handle Long vs Timestamp, Number vs String, null vs List) ---

private fun Any?.asSafeString(default: String = ""): String = when (this) {
    null -> default
    is String -> this
    else -> toString()
}

private fun Any?.asSafeBoolean(default: Boolean = false): Boolean = when (this) {
    is Boolean -> this
    is Number -> toInt() != 0
    is String -> this.equals("true", ignoreCase = true) || this == "1"
    else -> default
}

private fun Any?.asSafeInt(default: Int = 0): Int = when (this) {
    is Number -> toInt()
    is String -> trim().toIntOrNull() ?: trim().toDoubleOrNull()?.toInt() ?: default
    else -> default
}

private fun Any?.asSafeLong(default: Long = 0L): Long = when (this) {
    is Number -> toLong()
    is String -> trim().toLongOrNull() ?: trim().toDoubleOrNull()?.toLong() ?: default
    else -> default
}

private fun Any?.asSafeDouble(default: Double = 0.0): Double = when (this) {
    is Number -> toDouble().takeIf { it.isFinite() } ?: default
    is String -> trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: default
    else -> default
}

private fun Any?.asSafeTimestamp(): Timestamp? = when (this) {
    null -> null
    is Timestamp -> this
    is Date -> Timestamp(this)
    is Number -> {
        val v = toLong()
        if (v <= 0L) null
        else if (v > 1_000_000_000_000L) Timestamp(Date(v))
        else Timestamp(v, 0)
    }
    is Map<*, *> -> {
        val sec = (this["seconds"] ?: this["_seconds"])?.asSafeLong(0L) ?: 0L
        val nano = (this["nanoseconds"] ?: this["_nanoseconds"])?.asSafeInt(0) ?: 0
        if (sec > 0L) Timestamp(sec, nano.coerceIn(0, 999_999_999)) else null
    }
    else -> null
}

private fun Any?.asSafeStringList(default: List<String> = emptyList()): List<String> = when (this) {
    is List<*> -> mapNotNull { item -> item?.toString()?.takeIf { it.isNotBlank() } }
    else -> default
}

// --- Safe tolerant document parsers ---

fun DocumentSnapshot.toGlobalSettingsSafe(): GlobalSettings {
    if (!exists()) return GlobalSettings()
    safeToObject<GlobalSettings>("GlobalSettings")?.let { parsed ->
        return parsed.copy(
            missesToExit = parsed.missesToExit.coerceIn(1, 10),
            staleHoursToReview = parsed.staleHoursToReview.coerceIn(1, 72),
            wifiMinMatches = parsed.wifiMinMatches.coerceIn(1, 3)
        )
    }
    val d = data ?: return GlobalSettings()
    return runCatching {
        GlobalSettings(
            exitGraceMinutes = d["exitGraceMinutes"].asSafeInt(10).coerceAtLeast(1),
            minSessionMinutes = d["minSessionMinutes"].asSafeInt(60).coerceAtLeast(0),
            staticChargingMinutes = d["staticChargingMinutes"].asSafeInt(30).coerceAtLeast(1),
            wifiMatchThreshold = d["wifiMatchThreshold"].asSafeDouble(0.5).coerceIn(0.05, 1.0),
            timeSkewMaxSeconds = d["timeSkewMaxSeconds"].asSafeInt(120).coerceAtLeast(10),
            roundingMinutes = d["roundingMinutes"].asSafeInt(0),
            overnightMode = d["overnightMode"].asSafeString("start_day").ifBlank { "start_day" },
            currency = d["currency"].asSafeString("₪").ifBlank { "₪" },
            employeeCanSeeOwnPay = d["employeeCanSeeOwnPay"].asSafeBoolean(false),
            nearbyServiceId = d["nearbyServiceId"].asSafeString("com.aistudio.dawam.nearby"),
            nearbySecret = d["nearbySecret"].asSafeString(""),
            messageOverdueMinutes = d["messageOverdueMinutes"].asSafeInt(30).coerceAtLeast(1),
            preferredApp = d["preferredApp"].asSafeString("dawam").ifBlank { "dawam" },
            missesToExit = d["missesToExit"].asSafeInt(2).coerceIn(1, 10),
            staleHoursToReview = d["staleHoursToReview"].asSafeInt(3).coerceIn(1, 72),
            wifiMinMatches = d["wifiMinMatches"].asSafeInt(1).coerceIn(1, 3)
        )
    }.getOrDefault(GlobalSettings())
}

fun DocumentSnapshot.toPlaceSettingsSafe(): PlaceSettings? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        val wifiRaw = d["wifiFingerprint"] as? List<*> ?: emptyList<Any?>()
        val wifiList = wifiRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val bssid = m["bssid"].asSafeString("").lowercase()
            val ssid = m["ssid"].asSafeString("")
            if (bssid.isBlank() && ssid.isBlank()) return@mapNotNull null
            WifiFingerprintEntry(
                bssid = bssid,
                ssid = ssid,
                avgRssi = m["avgRssi"].asSafeDouble(-70.0),
                matchBySsid = m["matchBySsid"].asSafeBoolean(bssid.isBlank()),
                manual = m["manual"].asSafeBoolean(false)
            )
        }
        val bleRaw = d["ambientBle"] as? List<*> ?: emptyList<Any?>()
        val bleList = bleRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"].asSafeString("")
            if (id.isBlank()) return@mapNotNull null
            BleEntry(id = id, avgRssi = m["avgRssi"].asSafeDouble(-75.0))
        }
        val hasModeField = d.containsKey("wifiMatchMode") && !d["wifiMatchMode"].asSafeString("").isBlank()
        // Backward compatibility: existing saved fingerprints without wifiMatchMode use legacy "weighted"
        val mode = if (hasModeField) {
            d["wifiMatchMode"].asSafeString("any").lowercase().let { if (it == "weighted") "weighted" else "any" }
        } else if (wifiList.isNotEmpty()) {
            "weighted"
        } else {
            "any"
        }
        PlaceSettings(
            lat = d["lat"].asSafeDouble(0.0),
            lng = d["lng"].asSafeDouble(0.0),
            radiusMeters = d["radiusMeters"].asSafeInt(60).coerceIn(30, 500),
            wifiFingerprint = wifiList,
            ambientBle = bleList,
            wifiMatchMode = mode
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed PlaceSettings doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toStationSettingsSafe(): StationSettings? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        StationSettings(
            sid = d["sid"].asSafeString(""),
            name = d["name"].asSafeString(""),
            port = d["port"].asSafeInt(47801),
            udp = d["udp"].asSafeInt(47800),
            host = d["host"]?.asSafeString("")?.takeIf { it.isNotBlank() },
            pairedAt = d["pairedAt"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed StationSettings doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toMessageTemplatesSafe(): List<MessageTemplate> {
    if (!exists()) return emptyList()
    return runCatching {
        val raw = data?.get("items") as? List<*> ?: return emptyList()
        raw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            MessageTemplate(
                title = m["title"].asSafeString(""),
                body = m["body"].asSafeString(""),
                replyOptions = m["replyOptions"].asSafeStringList(listOf("تم", "مفهوم", "لا أستطيع"))
            )
        }
    }.getOrDefault(emptyList())
}

fun DocumentSnapshot.toPersonSafe(): Person? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        val payMap = d["payConfig"] as? Map<*, *>
        val payConfig = payMap?.let { pm ->
            val ovMap = pm["overrides"] as? Map<*, *>
            PayConfig(
                mode = pm["mode"].asSafeString(""),
                hourlyRate = pm["hourlyRate"].asSafeDouble(0.0),
                fixedAmount = pm["fixedAmount"].asSafeDouble(0.0),
                fixedPeriod = pm["fixedPeriod"].asSafeString("month").ifBlank { "month" },
                expectedHours = pm["expectedHours"].asSafeDouble(0.0),
                roundingMinutes = pm["roundingMinutes"]?.let { it.asSafeInt(0) },
                overrides = PersonOverrides(
                    exitGraceMinutes = ovMap?.get("exitGraceMinutes")?.let { it.asSafeInt(10) },
                    minSessionMinutes = ovMap?.get("minSessionMinutes")?.let { it.asSafeInt(60) }
                )
            )
        }
        Person(
            id = id,
            name = d["name"].asSafeString(""),
            role = d["role"].asSafeString("employee").ifBlank { "employee" },
            active = d["active"].asSafeBoolean(true),
            payConfig = payConfig
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed Person doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toLinkedDeviceSafe(): LinkedDevice? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        LinkedDevice(
            uid = id,
            personId = d["personId"].asSafeString(""),
            app = d["app"].asSafeString(""),
            deviceId = d["deviceId"].asSafeString(""),
            claimCode = d["claimCode"].asSafeString(""),
            claimedAt = d["claimedAt"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed LinkedDevice doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toPairingCodeSafe(): PairingCode? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        PairingCode(
            code = id,
            personId = d["personId"].asSafeString(""),
            expiresAt = d["expiresAt"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed PairingCode doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toPresenceSafe(): Presence? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        Presence(
            personId = id,
            state = d["state"].asSafeString("OUT").ifBlank { "OUT" },
            openSessionId = d["openSessionId"]?.asSafeString("")?.takeIf { it.isNotBlank() },
            lastSignalAt = d["lastSignalAt"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed Presence doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toWorkSessionSafe(): WorkSession? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        val witnessesRaw = d["witnesses"] as? List<*> ?: emptyList<Any?>()
        val witnesses = witnessesRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            WitnessEntry(
                personId = m["personId"].asSafeString(""),
                at = m["at"].asSafeTimestamp()
            )
        }
        val gapsRaw = d["gaps"] as? List<*> ?: emptyList<Any?>()
        val gaps = gapsRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            GapEntry(
                from = m["from"].asSafeTimestamp(),
                to = m["to"].asSafeTimestamp()
            )
        }
        WorkSession(
            id = id,
            personId = d["personId"].asSafeString(""),
            startAt = d["startAt"].asSafeTimestamp(),
            endAt = d["endAt"].asSafeTimestamp(),
            durationMinutes = d["durationMinutes"].asSafeInt(0),
            trust = d["trust"].asSafeString(TrustLevel.YELLOW).ifBlank { TrustLevel.YELLOW },
            source = d["source"].asSafeString("auto").ifBlank { "auto" },
            flags = d["flags"].asSafeStringList(),
            witnesses = witnesses,
            gaps = gaps,
            note = d["note"]?.asSafeString("")?.takeIf { it.isNotBlank() },
            createdAtServer = d["createdAtServer"].asSafeTimestamp(),
            updatedAtServer = d["updatedAtServer"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed WorkSession doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toAttendanceEventSafe(): AttendanceEvent? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        @Suppress("UNCHECKED_CAST")
        val payload = (d["payload"] as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) -> k?.toString()?.let { it to v } }
            ?.toMap()
            ?: emptyMap()
        AttendanceEvent(
            id = id,
            personId = d["personId"].asSafeString(""),
            type = d["type"].asSafeString(""),
            at = d["at"].asSafeTimestamp(),
            atServer = d["atServer"].asSafeTimestamp(),
            payload = payload
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed AttendanceEvent doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toDeviceHealthSafe(): DeviceHealth? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        val permsRaw = d["permissions"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val perms = permsRaw.entries.mapNotNull { (k, v) ->
            k?.toString()?.let { it to v.asSafeBoolean(false) }
        }.toMap()
        val beatsRaw = d["appBeats"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val beats = beatsRaw.entries.mapNotNull { (k, v) ->
            val key = k?.toString() ?: return@mapNotNull null
            val ts = v.asSafeTimestamp() ?: return@mapNotNull null
            key to ts
        }.toMap()
        DeviceHealth(
            personId = id,
            lastHeartbeat = d["lastHeartbeat"].asSafeTimestamp(),
            permissions = perms,
            batteryOptimizationIgnored = d["batteryOptimizationIgnored"].asSafeBoolean(false),
            batteryLevel = d["batteryLevel"].asSafeInt(0),
            charging = d["charging"].asSafeBoolean(false),
            appVersion = d["appVersion"].asSafeString(""),
            lastScanAt = d["lastScanAt"].asSafeTimestamp(),
            deviceModel = d["deviceModel"].asSafeString(""),
            notificationsGranted = d["notificationsGranted"].asSafeBoolean(false),
            overlayGranted = d["overlayGranted"].asSafeBoolean(false),
            fullScreenGranted = d["fullScreenGranted"].asSafeBoolean(false),
            messagesListenerAlive = d["messagesListenerAlive"].asSafeTimestamp(),
            appBeats = beats
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed DeviceHealth doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toAdjustmentSafe(): Adjustment? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        Adjustment(
            id = id,
            personId = d["personId"].asSafeString(""),
            type = d["type"].asSafeString("advance").ifBlank { "advance" },
            amount = d["amount"].asSafeDouble(0.0),
            date = d["date"].asSafeTimestamp(),
            note = d["note"].asSafeString("")
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed Adjustment doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toAuditEntrySafe(): AuditEntry? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        val before = (d["before"] as? Map<*, *>)?.entries
            ?.mapNotNull { (k, v) -> k?.toString()?.let { it to v } }
            ?.toMap()
        val after = (d["after"] as? Map<*, *>)?.entries
            ?.mapNotNull { (k, v) -> k?.toString()?.let { it to v } }
            ?.toMap()
        AuditEntry(
            id = id,
            actorUid = d["actorUid"].asSafeString(""),
            action = d["action"].asSafeString(""),
            targetType = d["targetType"].asSafeString(""),
            targetId = d["targetId"].asSafeString(""),
            before = before,
            after = after,
            reason = d["reason"].asSafeString(""),
            atServer = d["atServer"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed AuditEntry doc id=$id", e)
    }.getOrNull()
}

fun DocumentSnapshot.toDawamMessageSafe(): DawamMessage? {
    if (!exists()) return null
    return runCatching {
        val d = data ?: return null
        DawamMessage(
            id = id,
            personId = d["personId"].asSafeString(""),
            groupId = d["groupId"].asSafeString(""),
            title = d["title"].asSafeString(""),
            body = d["body"].asSafeString(""),
            priority = d["priority"].asSafeString("normal").ifBlank { "normal" },
            requireReply = d["requireReply"].asSafeBoolean(true),
            replyOptions = d["replyOptions"].asSafeStringList(listOf("تم", "مفهوم", "لا أستطيع")),
            allowText = d["allowText"].asSafeBoolean(false),
            showOverApps = d["showOverApps"].asSafeBoolean(true),
            remindEveryMinutes = d["remindEveryMinutes"].asSafeInt(5).coerceAtLeast(0),
            createdBy = d["createdBy"].asSafeString(""),
            createdAtServer = d["createdAtServer"].asSafeTimestamp(),
            status = d["status"].asSafeString("sent").ifBlank { "sent" },
            deliveredAt = d["deliveredAt"].asSafeTimestamp(),
            readAt = d["readAt"].asSafeTimestamp(),
            repliedAt = d["repliedAt"].asSafeTimestamp(),
            replyOption = d["replyOption"]?.asSafeString("")?.takeIf { it.isNotBlank() },
            replyText = d["replyText"]?.asSafeString("")?.takeIf { it.isNotBlank() },
            remindNowAt = d["remindNowAt"].asSafeTimestamp()
        )
    }.onFailure { e ->
        Log.w("DawamFirestore", "Skipped malformed DawamMessage doc id=$id", e)
    }.getOrNull()
}

inline fun <T> safeResult(tag: String, block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        Log.e("DawamRepo", "Error in $tag", e)
        Result.failure(e)
    }
}

fun mapArabicAuthError(e: Throwable): String {
    val msg = e.message.orEmpty()
    return when {
        "password" in msg.lowercase() || "credential" in msg.lowercase() ->
            "بيانات الدخول غير صحيحة. تحقق من البريد الإلكتروني وكلمة المرور."
        "network" in msg.lowercase() ->
            "تعذر الاتصال بالشبكة. تحقق من اتصال الإنترنت."
        "permission" in msg.lowercase() ->
            "صلاحيات الوصول مرفوضة من قواعد Firestore."
        else -> msg.ifBlank { "حدث خطأ غير متوقع، حاول مرة أخرى." }
    }
}
