package com.example.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class GlobalSettings(
    val exitGraceMinutes: Int = 10,
    val minSessionMinutes: Int = 60,
    val staticChargingMinutes: Int = 30,
    val wifiMatchThreshold: Double = 0.5,
    val timeSkewMaxSeconds: Int = 120,
    val roundingMinutes: Int = 0, // 0 | 5 | 15
    val overnightMode: String = "start_day", // "start_day" | "split"
    val currency: String = "₪",
    val employeeCanSeeOwnPay: Boolean = false,
    val nearbyServiceId: String = "com.aistudio.dawam.nearby",
    val nearbySecret: String = "",
    val messageOverdueMinutes: Int = 30,
    val preferredApp: String = "dawam", // "dawam" | "palhub"
    val missesToExit: Int = 2,
    val staleHoursToReview: Int = 3,
    val wifiMinMatches: Int = 1
)

@Keep
@IgnoreExtraProperties
data class WifiFingerprintEntry(
    val bssid: String = "",
    val ssid: String = "",
    val avgRssi: Double = -70.0,
    val matchBySsid: Boolean = false,
    val manual: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class BleEntry(
    val id: String = "",
    val avgRssi: Double = -75.0
)

@Keep
@IgnoreExtraProperties
data class PlaceSettings(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val radiusMeters: Int = 60,
    val wifiFingerprint: List<WifiFingerprintEntry> = emptyList(),
    val ambientBle: List<BleEntry> = emptyList(),
    val wifiMatchMode: String = "any" // "any" | "weighted"
)

@Keep
@IgnoreExtraProperties
data class StationSettings(
    val sid: String = "",
    val name: String = "",
    val port: Int = 47801,
    val udp: Int = 47800,
    val host: String? = null,
    val pairedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PersonOverrides(
    val exitGraceMinutes: Int? = null,
    val minSessionMinutes: Int? = null
)

@Keep
@IgnoreExtraProperties
data class PayConfig(
    val mode: String = "", // "hourly" | "fixed" | ""
    val hourlyRate: Double = 0.0,
    val fixedAmount: Double = 0.0,
    val fixedPeriod: String = "month", // "day" | "week" | "month"
    val expectedHours: Double = 0.0,
    val roundingMinutes: Int? = null,
    val overrides: PersonOverrides = PersonOverrides()
)

@Keep
@IgnoreExtraProperties
data class Person(
    @DocumentId val id: String = "",
    val name: String = "",
    val role: String = "employee", // "manager" | "employee"
    val active: Boolean = true,
    val payConfig: PayConfig? = null
)

@Keep
@IgnoreExtraProperties
data class LinkedDevice(
    @DocumentId val uid: String = "",
    val personId: String = "",
    val app: String = "",
    val deviceId: String = "",
    val claimCode: String = "",
    val claimedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PairingCode(
    @DocumentId val code: String = "",
    val personId: String = "",
    val expiresAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Presence(
    @DocumentId val personId: String = "",
    val state: String = "OUT", // "OUT" | "IN" | "TEMP_OUT"
    val openSessionId: String? = null,
    val lastSignalAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WitnessEntry(
    val personId: String = "",
    val at: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GapEntry(
    val from: Timestamp? = null,
    val to: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkSession(
    @DocumentId val id: String = "",
    val personId: String = "",
    val startAt: Timestamp? = null,
    val endAt: Timestamp? = null,
    val durationMinutes: Int = 0,
    val trust: String = "yellow", // "green" | "yellow" | "red"
    val source: String = "auto", // "auto" | "manual"
    val flags: List<String> = emptyList(),
    val witnesses: List<WitnessEntry> = emptyList(),
    val gaps: List<GapEntry> = emptyList(),
    val note: String? = null,
    val createdAtServer: Timestamp? = null,
    val updatedAtServer: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AttendanceEvent(
    @DocumentId val id: String = "",
    val personId: String = "",
    val type: String = "",
    val at: Timestamp? = null,
    val atServer: Timestamp? = null,
    val payload: Map<String, Any?> = emptyMap()
)

@Keep
@IgnoreExtraProperties
data class DeviceHealth(
    @DocumentId val personId: String = "",
    val lastHeartbeat: Timestamp? = null,
    val permissions: Map<String, Boolean> = emptyMap(),
    val batteryOptimizationIgnored: Boolean = false,
    val batteryLevel: Int = 0,
    val charging: Boolean = false,
    val appVersion: String = "",
    val lastScanAt: Timestamp? = null,
    val deviceModel: String = "",
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val fullScreenGranted: Boolean = false,
    val messagesListenerAlive: Timestamp? = null,
    val appBeats: Map<String, Timestamp> = emptyMap()
)

@Keep
@IgnoreExtraProperties
data class Adjustment(
    @DocumentId val id: String = "",
    val personId: String = "",
    val type: String = "advance", // "advance" | "deduction" | "bonus"
    val amount: Double = 0.0,
    val date: Timestamp? = null,
    val note: String = ""
)

@Keep
@IgnoreExtraProperties
data class AuditEntry(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val action: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val before: Map<String, Any?>? = null,
    val after: Map<String, Any?>? = null,
    val reason: String = "",
    val atServer: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DawamMessage(
    @DocumentId val id: String = "",
    val personId: String = "",
    val groupId: String = "",
    val title: String = "",
    val body: String = "",
    val priority: String = "normal", // "normal" | "urgent"
    val requireReply: Boolean = true,
    val replyOptions: List<String> = listOf("تم", "مفهوم", "لا أستطيع"),
    val allowText: Boolean = false,
    val showOverApps: Boolean = true,
    val remindEveryMinutes: Int = 5,
    val createdBy: String = "",
    val createdAtServer: Timestamp? = null,
    val status: String = "sent", // "sent" | "delivered" | "read" | "replied"
    val deliveredAt: Timestamp? = null,
    val readAt: Timestamp? = null,
    val repliedAt: Timestamp? = null,
    val replyOption: String? = null,
    val replyText: String? = null,
    val remindNowAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MessageTemplate(
    val title: String = "",
    val body: String = "",
    val replyOptions: List<String> = listOf("تم", "مفهوم", "لا أستطيع")
)

@Keep
@IgnoreExtraProperties
data class MessageTemplatesDoc(
    val items: List<MessageTemplate> = defaultMessageTemplates()
)

fun defaultMessageTemplates(): List<MessageTemplate> = listOf(
    MessageTemplate(
        title = "تذكير بفتح المحل",
        body = "يرجى التأكد من إغلاق الأبواب وتشغيل المحطة عند الوصول.",
        replyOptions = listOf("تم", "سأفعل الآن", "يوجد عطل")
    ),
    MessageTemplate(
        title = "ملاحظة إدارية عاجلة",
        body = "تواصل معي فوراً بخصوص ترتيب العمل اليوم.",
        replyOptions = listOf("تم", "مفهوم", "سأتصل حالاً")
    )
)

object SessionFlag {
    const val VISIT = "visit"
    const val STATIC_CHARGING = "static_charging"
    const val MOCK_LOCATION = "mock_location"
    const val TIME_SKEW = "time_skew"
    const val GAP = "gap"
    const val STATION_INVALID = "station_invalid"
    const val UNCOUNTED = "uncounted"
    const val STALE = "stale"
}

object TrustLevel {
    const val GREEN = "green"
    const val YELLOW = "yellow"
    const val RED = "red"
}
