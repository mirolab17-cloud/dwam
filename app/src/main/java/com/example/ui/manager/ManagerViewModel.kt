package com.example.ui.manager

import android.content.Context
import android.location.Location
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferences
import com.example.data.local.LocalRuntimeState
import com.example.data.repository.AuthRepository
import com.example.data.repository.DawamRepository
import com.example.domain.attendance.AttendanceDecisionEngine
import com.example.domain.crypto.HmacSigner
import com.example.domain.crypto.StationReceipt
import com.example.domain.model.Adjustment
import com.example.domain.model.AttendanceEvent
import com.example.domain.model.AuditEntry
import com.example.domain.model.BleEntry
import com.example.domain.model.DawamMessage
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GlobalSettings
import com.example.domain.model.LinkedDevice
import com.example.domain.model.MessageTemplate
import com.example.domain.model.PairingCode
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.PlaceSettings
import com.example.domain.model.Presence
import com.example.domain.model.SessionFlag
import com.example.domain.model.StationSettings
import com.example.domain.model.TrustLevel
import com.example.domain.model.WifiFingerprintEntry
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.domain.payroll.PersonPayrollSummary
import com.example.domain.signals.WifiMatcher
import com.example.domain.station.StationPairingParser
import com.example.engine.geofence.GeofenceManager
import com.example.engine.signals.SignalScanner
import com.example.engine.station.StationClient
import com.example.service.AttendanceForegroundService
import com.example.util.CrashLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Collections
import javax.inject.Inject
import kotlin.math.abs

data class NowPersonCardData(
    val person: Person,
    val presence: Presence?,
    val openSession: WorkSession?,
    val health: DeviceHealth?,
    val linkedDevicesCount: Int,
    val phoneStoppedAlert: Boolean
)

data class ReceiptVerificationResult(
    val eventId: String,
    val isValidSig: Boolean,
    val hasTimeSkew: Boolean,
    val receiptTs: Long,
    val stationTs: Long
)

data class CalibratedWifiCandidate(
    val key: String, // unique key (bssid or "manual:<ssid>")
    val bssid: String,
    val ssid: String,
    val avgRssi: Double,
    val seenCount: Int,
    val totalScans: Int,
    val selected: Boolean,
    val matchBySsid: Boolean,
    val manual: Boolean = false
)

data class WifiTestResultUi(
    val isInside: Boolean,
    val matchedLines: List<String>,
    val summaryArabic: String
)

data class StationDiagnosticsUi(
    val lastSuccessAtMs: Long = 0L,
    val lastFailureAtMs: Long = 0L,
    val lastFailureReason: String = "",
    val lastTriedAddress: String = "",
    val lastDetail: String = ""
)

data class ManagerUiState(
    val managerPersonId: String = "",
    val people: List<Person> = emptyList(),
    val devices: List<LinkedDevice> = emptyList(),
    val pairingCodes: List<PairingCode> = emptyList(),
    val presences: List<Presence> = emptyList(),
    val sessions: List<WorkSession> = emptyList(),
    val healthList: List<DeviceHealth> = emptyList(),
    val adjustments: List<Adjustment> = emptyList(),
    val auditLogs: List<AuditEntry> = emptyList(),
    val messages: List<DawamMessage> = emptyList(),
    val messageTemplates: List<MessageTemplate> = emptyList(),
    val globalSettings: GlobalSettings = GlobalSettings(),
    val placeSettings: PlaceSettings? = null,
    val stationSettings: StationSettings? = null,
    val stationSecret: String = "",
    val nowCards: List<NowPersonCardData> = emptyList(),
    val reviewSessions: List<WorkSession> = emptyList(),
    val overdueMessages: List<DawamMessage> = emptyList(),
    val staleSessionIds: Set<String> = emptySet(),
    val streamErrors: Map<String, String> = emptyMap(),
    val lastCheckResultArabic: String = "",
    val lastCheckAtMs: Long = 0L,
    val stationDiagnostics: StationDiagnosticsUi = StationDiagnosticsUi(),
    val wifiCandidates: List<CalibratedWifiCandidate> = emptyList(),
    val wifiPermissionError: String? = null,
    val wifiTestResult: WifiTestResultUi? = null,
    val isBusy: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val calibrationProgress: String? = null,
    val stationPingResult: String? = null,
    val lastCrashText: String? = null
)

@HiltViewModel
class ManagerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val repository: DawamRepository,
    private val prefs: AppPreferences,
    private val signalScanner: SignalScanner,
    private val geofenceManager: GeofenceManager,
    private val stationClient: StationClient
) : ViewModel() {

    private val localActionState = MutableStateFlow(
        LocalActionState(lastCrashText = CrashLogger.readLastCrash(context))
    )
    private val markedStaleIds = Collections.synchronizedSet(mutableSetOf<String>())
    private var pendingCalibrationLocation: Location? = null
    private var pendingCalibrationBle: List<BleEntry> = emptyList()
    private val scanRssiAccumulator = mutableMapOf<String, AccumEntry>()
    private var totalCalibrationScansRun = 0

    private data class AccumEntry(
        val bssid: String,
        val ssid: String,
        val samples: MutableList<Int>,
        val seenInScans: MutableSet<Int>,
        val manual: Boolean = false
    )

    private data class LocalActionState(
        val isBusy: Boolean = false,
        val statusBanner: String? = null,
        val errorBanner: String? = null,
        val calibrationProgress: String? = null,
        val stationPingResult: String? = null,
        val wifiCandidates: List<CalibratedWifiCandidate> = emptyList(),
        val wifiPermissionError: String? = null,
        val wifiTestResult: WifiTestResultUi? = null,
        val lastCrashText: String? = null
    )

    private val coreStreams1 = combine(
        repository.observePeople(),
        repository.observePresences(),
        repository.observeAllSessions(),
        repository.observeAllHealth(),
        repository.observeAdjustments()
    ) { people, presences, sessions, health, adjustments ->
        Core1(people, presences, sessions, health, adjustments)
    }

    private val coreStreams2 = combine(
        repository.observeAudit(),
        repository.observeAllMessages(),
        repository.observeMessageTemplates(),
        repository.observeGlobalSettings(),
        repository.observePlaceSettings()
    ) { audit, messages, templates, global, place ->
        Core2(audit, messages, templates, global, place)
    }

    private val coreStreams3 = combine(
        repository.observeStationSettings(),
        repository.observeAdminStationSecret(),
        repository.observeAllDevices(),
        repository.observePairingCodes(),
        combine(prefs.stateFlow, localActionState, repository.streamErrors) { p, a, errs ->
            Triple(p, a, errs)
        }
    ) { station, secret, devices, pairingCodes, triple ->
        Core3(station, secret, devices, pairingCodes, triple.first, triple.second, triple.third)
    }

    val uiState: StateFlow<ManagerUiState> = combine(coreStreams1, coreStreams2, coreStreams3) { c1, c2, c3 ->
        val nowMs = System.currentTimeMillis()
        val uniquePeople = c1.people.distinctBy { it.id }
        val uniqueSessions = c1.sessions.distinctBy { it.id }
        val uniqueHealth = c1.health.distinctBy { it.personId }
        val uniqueAudit = c2.audit.distinctBy { it.id }
        val uniqueDevices = c3.devices.distinctBy { it.uid }
        val uniquePresences = c1.presences.distinctBy { it.personId }

        val presMap = uniquePresences.associateBy { it.personId }
        val healthMap = uniqueHealth.associateBy { it.personId }
        val devicesByPerson = uniqueDevices.groupBy { it.personId }
        val openSessionsMap = uniqueSessions.filter { it.endAt == null }.associateBy { it.personId }
        val anyInStore = uniquePresences.any { it.state == "IN" || it.state == "TEMP_OUT" }

        val activePeople = uniquePeople.filter { it.active }
        val nowCards = activePeople.map { p ->
            val h = healthMap[p.id]
            val linkedCount = devicesByPerson[p.id].orEmpty().size
            val lastHb = runCatching { h?.lastHeartbeat?.toDate()?.time }.getOrNull() ?: 0L
            val stoppedWhileOthersIn = anyInStore && linkedCount > 0 &&
                (lastHb == 0L || (nowMs - lastHb) > 30 * 60_000L)
            NowPersonCardData(
                person = p,
                presence = presMap[p.id],
                openSession = openSessionsMap[p.id],
                health = h,
                linkedDevicesCount = linkedCount,
                phoneStoppedAlert = stoppedWhileOthersIn
            )
        }

        // Detect stale open sessions (> staleHoursToReview with no new signal/update)
        val staleHours = c2.global.staleHoursToReview.coerceAtLeast(1)
        val staleIds = mutableSetOf<String>()
        val sessionsToFlagStale = mutableListOf<WorkSession>()
        for (s in uniqueSessions) {
            if (s.endAt == null && AttendanceDecisionEngine.isSessionStale(s, presMap[s.personId], nowMs, staleHours)) {
                staleIds.add(s.id)
                if (s.id.isNotBlank() && SessionFlag.STALE !in s.flags && markedStaleIds.add(s.id)) {
                    sessionsToFlagStale.add(s)
                }
            }
        }
        if (sessionsToFlagStale.isNotEmpty()) {
            viewModelScope.launch {
                sessionsToFlagStale.forEach { repository.markSessionStale(it) }
            }
        }

        // Absent witness check & problem flags
        val reviewSessions = uniqueSessions.filter { s ->
            val hasProblemFlag = s.trust == TrustLevel.RED ||
                s.id in staleIds ||
                SessionFlag.STALE in s.flags ||
                SessionFlag.STATIC_CHARGING in s.flags ||
                SessionFlag.TIME_SKEW in s.flags ||
                SessionFlag.MOCK_LOCATION in s.flags ||
                SessionFlag.STATION_INVALID in s.flags ||
                SessionFlag.GAP in s.flags ||
                SessionFlag.VISIT in s.flags
            val hasAbsentWitness = s.source == "auto" && s.witnesses.isEmpty() &&
                hasOverlappingColleagueSession(s, uniqueSessions)
            hasProblemFlag || hasAbsentWitness
        }

        val overdueMin = c2.global.messageOverdueMinutes.coerceAtLeast(1)
        val overdueMsgs = c2.messages.filter { msg ->
            val createdMs = runCatching { msg.createdAtServer?.toDate()?.time }.getOrNull()
            msg.requireReply && msg.status != "replied" &&
                createdMs != null &&
                (nowMs - createdMs) > overdueMin * 60_000L
        }

        val pState = c3.prefState
        ManagerUiState(
            managerPersonId = pState.personId,
            people = uniquePeople,
            devices = uniqueDevices,
            pairingCodes = c3.pairingCodes.distinctBy { it.code },
            presences = uniquePresences,
            sessions = uniqueSessions,
            healthList = uniqueHealth,
            adjustments = c1.adjustments.distinctBy { it.id },
            auditLogs = uniqueAudit,
            messages = c2.messages.distinctBy { it.id },
            messageTemplates = c2.templates,
            globalSettings = c2.global,
            placeSettings = c2.place,
            stationSettings = c3.station,
            stationSecret = c3.secret,
            nowCards = nowCards.distinctBy { it.person.id },
            reviewSessions = reviewSessions.distinctBy { it.id },
            overdueMessages = overdueMsgs.distinctBy { it.id },
            staleSessionIds = staleIds,
            streamErrors = c3.streamErrors,
            lastCheckResultArabic = pState.lastCheckResultArabic,
            lastCheckAtMs = pState.lastCheckAtMs,
            stationDiagnostics = StationDiagnosticsUi(
                lastSuccessAtMs = pState.stationLastSuccessAtMs,
                lastFailureAtMs = pState.stationLastFailureAtMs,
                lastFailureReason = pState.stationLastFailureReason,
                lastTriedAddress = pState.stationLastTriedAddress,
                lastDetail = pState.stationLastDetail
            ),
            wifiCandidates = c3.action.wifiCandidates,
            wifiPermissionError = c3.action.wifiPermissionError,
            wifiTestResult = c3.action.wifiTestResult,
            isBusy = c3.action.isBusy,
            statusBanner = c3.action.statusBanner,
            errorBanner = c3.action.errorBanner,
            calibrationProgress = c3.action.calibrationProgress,
            stationPingResult = c3.action.stationPingResult,
            lastCrashText = c3.action.lastCrashText
        )
    }.catch { e ->
        emit(
            ManagerUiState(
                errorBanner = "تعذر تحميل بعض البيانات حالياً: ${e.message.orEmpty()}",
                lastCrashText = CrashLogger.readLastCrash(context)
            )
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ManagerUiState(lastCrashText = CrashLogger.readLastCrash(context)))

    private fun hasOverlappingColleagueSession(target: WorkSession, all: List<WorkSession>): Boolean {
        val tStart = runCatching { target.startAt?.toDate()?.time }.getOrNull() ?: return false
        val tEnd = runCatching { target.endAt?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
        if ((tEnd - tStart) < 15 * 60_000L) return false
        return all.any { other ->
            if (other.personId == target.personId) return@any false
            val oStart = runCatching { other.startAt?.toDate()?.time }.getOrNull() ?: return@any false
            val oEnd = runCatching { other.endAt?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
            minOf(tEnd, oEnd) - maxOf(tStart, oStart) >= 15 * 60_000L
        }
    }

    fun clearBanners() {
        localActionState.update { it.copy(statusBanner = null, errorBanner = null) }
    }

    fun refreshLastCrash() {
        localActionState.update { it.copy(lastCrashText = CrashLogger.readLastCrash(context)) }
    }

    fun clearLastCrash() {
        CrashLogger.clearLastCrash(context)
        localActionState.update { it.copy(lastCrashText = null, statusBanner = "تم مسح سجل آخر عطل") }
    }

    private fun runAction(successMessage: String? = null, block: suspend () -> Result<Any?>) {
        viewModelScope.launch {
            localActionState.update { it.copy(isBusy = true, errorBanner = null, statusBanner = null) }
            val res = block()
            res.fold(
                onSuccess = {
                    localActionState.update {
                        it.copy(isBusy = false, statusBanner = successMessage)
                    }
                },
                onFailure = { e ->
                    localActionState.update {
                        it.copy(isBusy = false, errorBanner = e.message ?: "حدث خطأ أثناء العملية")
                    }
                }
            )
        }
    }

    fun activateAttendanceOnMyPhone(name: String) {
        runAction("تم تفعيل الحضور على جوالك وجارٍ الفحص الفوري") {
            val res = authRepository.activateAttendanceOnManagerPhone(name)
            if (res.isSuccess) {
                uiState.value.placeSettings?.let { geofenceManager.registerPlaceGeofence(it) }
                AttendanceForegroundService.start(context, AttendanceForegroundService.ACTION_CHECK_NOW)
            }
            res
        }
    }

    fun runPresenceCheckNow() {
        viewModelScope.launch {
            AttendanceForegroundService.start(context, AttendanceForegroundService.ACTION_CHECK_NOW)
            localActionState.update { it.copy(statusBanner = "جارٍ فحص الإشارات الآن (Wi-Fi / المحطة / شاهد)...") }
        }
    }

    fun signOut(onSignedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.signOut()
            onSignedOut()
        }
    }

    // --- People ---
    fun createPerson(name: String, role: String, payConfig: PayConfig?) {
        runAction("تمت إضافة الشخص") { repository.createPerson(name, role, payConfig) }
    }

    fun updatePerson(person: Person) {
        runAction("تم تحديث بيانات الشخص") { repository.updatePerson(person) }
    }

    fun generatePairingCode(personId: String, ttlHours: Int = 2, onCodeReady: (String) -> Unit) {
        viewModelScope.launch {
            localActionState.update { it.copy(isBusy = true, errorBanner = null) }
            repository.generatePairingCode(personId, ttlHours).fold(
                onSuccess = { code ->
                    localActionState.update { it.copy(isBusy = false, statusBanner = "تم توليد كود الربط: $code") }
                    onCodeReady(code)
                },
                onFailure = { e ->
                    localActionState.update { it.copy(isBusy = false, errorBanner = e.message) }
                }
            )
        }
    }

    fun revokePairingCode(code: String) {
        runAction("تم إلغاء كود الربط") { repository.revokePairingCode(code) }
    }

    fun unlinkDevice(device: LinkedDevice, reason: String) {
        runAction("تم فصل الجهاز") { repository.unlinkDevice(device, reason) }
    }

    // --- Sessions & Review ---
    fun createManualSession(personId: String, startMs: Long, endMs: Long, note: String, reason: String) {
        runAction("تمت إضافة الدوام اليدوي") { repository.createManualSession(personId, startMs, endMs, note, reason) }
    }

    fun editSessionTimes(session: WorkSession, startMs: Long, endMs: Long?, note: String?, reason: String) {
        runAction("تم تعديل الجلسة") { repository.editSessionTimes(session, startMs, endMs, note, reason) }
    }

    fun deleteSession(session: WorkSession, reason: String) {
        runAction("تم حذف الجلسة") { repository.deleteSession(session, reason) }
    }

    fun approveSessionAsIs(session: WorkSession, reason: String) {
        val cleanedFlags = session.flags.filterNot {
            it == SessionFlag.STATIC_CHARGING || it == SessionFlag.GAP ||
                it == SessionFlag.TIME_SKEW || it == SessionFlag.STATION_INVALID ||
                it == SessionFlag.STALE
        }
        runAction("تم اعتماد الجلسة") {
            repository.approveOrMutateSessionFlags(session, TrustLevel.GREEN, cleanedFlags, "approve_session", reason)
        }
    }

    fun closeStaleSessionAtLastSignal(session: WorkSession, reason: String) {
        val presence = uiState.value.presences.firstOrNull { it.personId == session.personId }
        val lastSignalMs = AttendanceDecisionEngine.lastSignalMillisForSession(session, presence)
            ?: System.currentTimeMillis()
        runAction("تم إغلاق الجلسة العالقة عند آخر إشارة") {
            repository.closeStaleSessionAtLastSignal(session, lastSignalMs, reason)
        }
    }

    fun toggleVisitWork(session: WorkSession, makeVisit: Boolean, reason: String) {
        val flags = if (makeVisit) {
            (session.flags + SessionFlag.VISIT).distinct()
        } else {
            session.flags.filterNot { it == SessionFlag.VISIT }
        }
        runAction(if (makeVisit) "تم تحويلها لزيارة" else "تم تحويلها لدوام محتسب") {
            repository.approveOrMutateSessionFlags(
                session,
                if (session.trust == TrustLevel.RED && !makeVisit) TrustLevel.YELLOW else session.trust,
                flags,
                if (makeVisit) "mark_visit" else "convert_to_work",
                reason
            )
        }
    }

    fun toggleUncounted(session: WorkSession, uncounted: Boolean, reason: String) {
        val flags = if (uncounted) {
            (session.flags + SessionFlag.UNCOUNTED).distinct()
        } else {
            session.flags.filterNot { it == SessionFlag.UNCOUNTED }
        }
        runAction(if (uncounted) "تم تعليم الجلسة كغير محتسبة" else "تمت إعادة احتساب الجلسة") {
            repository.approveOrMutateSessionFlags(session, session.trust, flags, "toggle_uncounted", reason)
        }
    }

    fun splitSession(session: WorkSession, splitAtMillis: Long, reason: String) {
        runAction("تم تقسيم الجلسة إلى جزأين") { repository.splitSession(session, splitAtMillis, reason) }
    }

    fun mergeSessions(first: WorkSession, second: WorkSession, reason: String) {
        runAction("تم دمج الجلستين") { repository.mergeSessions(first, second, reason) }
    }

    // --- Settings Preview & Save ---
    fun countAffectedSessions(newGlobal: GlobalSettings): Int {
        val state = uiState.value
        val peopleMap = state.people.associateBy { it.id }
        return state.sessions.count { s ->
            if (s.source != "auto" || s.endAt == null) return@count false
            val minDur = peopleMap[s.personId]?.payConfig?.overrides?.minSessionMinutes ?: newGlobal.minSessionMinutes
            val shouldBeVisit = s.durationMinutes < minDur
            shouldBeVisit != (SessionFlag.VISIT in s.flags)
        }
    }

    fun saveGlobalSettings(newGlobal: GlobalSettings) {
        val state = uiState.value
        val peopleMap = state.people.associateBy { it.id }
        runAction("تم حفظ الإعدادات وتحديث الجلسات المتأثرة") {
            repository.updateGlobalSettingsAndRecalculate(newGlobal, state.sessions, peopleMap)
        }
    }

    // --- Problem 4: Interactive Place Wi-Fi Calibration ---

    fun startOrMergePlaceCalibration(radiusMeters: Int, mergeWithExisting: Boolean) {
        viewModelScope.launch {
            val permErr = signalScanner.checkWifiScanPermissionArabic()
            if (permErr != null) {
                localActionState.update {
                    it.copy(
                        isBusy = false,
                        calibrationProgress = null,
                        wifiPermissionError = permErr,
                        errorBanner = permErr
                    )
                }
                return@launch
            }

            localActionState.update {
                it.copy(
                    isBusy = true,
                    errorBanner = null,
                    statusBanner = null,
                    wifiPermissionError = null,
                    wifiTestResult = null,
                    calibrationProgress = "جاري تحديد الموقع..."
                )
            }

            val loc = signalScanner.getCurrentLocation()
            if (loc != null) {
                pendingCalibrationLocation = loc
            } else if (pendingCalibrationLocation == null && uiState.value.placeSettings == null) {
                localActionState.update {
                    it.copy(
                        isBusy = false,
                        calibrationProgress = null,
                        errorBanner = "تعذر الحصول على الموقع الحالي. تأكد من تفعيل GPS وصلاحية الموقع."
                    )
                }
                return@launch
            }

            val prevSelections = if (mergeWithExisting) {
                localActionState.value.wifiCandidates.associateBy { it.key }
            } else {
                emptyMap()
            }

            if (!mergeWithExisting) {
                scanRssiAccumulator.clear()
                totalCalibrationScansRun = 0
            }

            val scanBaseIndex = totalCalibrationScansRun
            val scansInRound = 5
            for (step in 1..scansInRound) {
                localActionState.update {
                    it.copy(calibrationProgress = "مسح شبكات الواي فاي ($step / $scansInRound) — فاصل لتجنب خنق Android...")
                }
                val scan = signalScanner.scanWifiOnce(triggerActiveScan = true)
                val globalScanIndex = scanBaseIndex + step
                for (ap in scan) {
                    val key = ap.bssid.lowercase()
                    val entry = scanRssiAccumulator.getOrPut(key) {
                        AccumEntry(
                            bssid = key,
                            ssid = ap.ssid,
                            samples = mutableListOf(),
                            seenInScans = mutableSetOf(),
                            manual = false
                        )
                    }
                    entry.samples.add(ap.rssi)
                    entry.seenInScans.add(globalScanIndex)
                }
                totalCalibrationScansRun = globalScanIndex
                if (step < scansInRound) {
                    // 20-second delay avoids Android 4-scans-per-2-minutes Wi-Fi throttling
                    for (sec in 20 downTo 1) {
                        localActionState.update {
                            it.copy(calibrationProgress = "اكتمل المسح $step / $scansInRound — الانتظار ${sec}ث لتجنب تقييد النظام...")
                        }
                        delay(1000L)
                    }
                }
            }

            localActionState.update { it.copy(calibrationProgress = "مسح أجهزة BLE الثابتة...") }
            val bleList: List<BleEntry> = signalScanner.scanBleStationary(3000L)
            if (bleList.isNotEmpty() || !mergeWithExisting) {
                pendingCalibrationBle = bleList
            }

            val built = scanRssiAccumulator.values
                .map { acc ->
                    val avg = if (acc.samples.isNotEmpty()) acc.samples.average() else -70.0
                    val prev = prevSelections[acc.bssid]
                    CalibratedWifiCandidate(
                        key = acc.bssid,
                        bssid = acc.bssid,
                        ssid = acc.ssid.ifBlank { "" },
                        avgRssi = avg,
                        seenCount = if (acc.manual) 0 else acc.seenInScans.size.coerceAtMost(totalCalibrationScansRun),
                        totalScans = totalCalibrationScansRun.coerceAtLeast(5),
                        selected = prev?.selected ?: false,
                        matchBySsid = prev?.matchBySsid ?: acc.bssid.isBlank(),
                        manual = acc.manual
                    )
                }
                .sortedByDescending { it.avgRssi }

            // On fresh scan, pre-select strongest networks appearing in >= 4 of 5 scans, max 5 networks
            val finalCandidates = if (!mergeWithExisting) {
                val autoSelectedKeys = built
                    .filter { !it.manual && it.seenCount >= 4 }
                    .take(5)
                    .map { it.key }
                    .toSet()
                built.map { it.copy(selected = it.key in autoSelectedKeys) }
            } else {
                built
            }

            localActionState.update {
                it.copy(
                    isBusy = false,
                    calibrationProgress = null,
                    wifiCandidates = finalCandidates,
                    statusBanner = "تم رصد ${finalCandidates.size} شبكة — اختر الشبكات المطلوبة ثم اضغط حفظ البصمة."
                )
            }
        }
    }

    fun toggleCandidateSelected(key: String) {
        localActionState.update { st ->
            st.copy(
                wifiCandidates = st.wifiCandidates.map {
                    if (it.key == key) it.copy(selected = !it.selected) else it
                }
            )
        }
    }

    fun toggleCandidateMatchBySsid(key: String) {
        localActionState.update { st ->
            st.copy(
                wifiCandidates = st.wifiCandidates.map {
                    if (it.key == key && it.bssid.isNotBlank()) it.copy(matchBySsid = !it.matchBySsid) else it
                }
            )
        }
    }

    fun setAllCandidatesSelected(selected: Boolean) {
        localActionState.update { st ->
            st.copy(wifiCandidates = st.wifiCandidates.map { it.copy(selected = selected) })
        }
    }

    fun addManualWifiCandidate(ssid: String, bssid: String, rssi: Int) {
        val cleanSsid = ssid.trim()
        val cleanBssid = bssid.trim().lowercase()
        if (cleanSsid.isBlank() && cleanBssid.isBlank()) return
        val key = cleanBssid.ifBlank { "manual:${cleanSsid.lowercase()}" }
        val matchBySsid = cleanBssid.isBlank()
        scanRssiAccumulator[key] = AccumEntry(
            bssid = cleanBssid,
            ssid = cleanSsid,
            samples = mutableListOf(rssi),
            seenInScans = mutableSetOf(),
            manual = true
        )
        localActionState.update { st ->
            val withoutExisting = st.wifiCandidates.filterNot { it.key == key }
            val added = CalibratedWifiCandidate(
                key = key,
                bssid = cleanBssid,
                ssid = cleanSsid,
                avgRssi = rssi.toDouble(),
                seenCount = 0,
                totalScans = totalCalibrationScansRun.coerceAtLeast(5),
                selected = true,
                matchBySsid = matchBySsid,
                manual = true
            )
            st.copy(
                wifiCandidates = (listOf(added) + withoutExisting).sortedByDescending { it.avgRssi },
                statusBanner = "تمت إضافة الشبكة يدوياً وتحديدها"
            )
        }
    }

    fun saveSelectedPlaceCalibration(radiusMeters: Int) {
        val selected = localActionState.value.wifiCandidates.filter { it.selected }
        if (selected.isEmpty()) {
            localActionState.update { it.copy(errorBanner = "حدد شبكة واحدة على الأقل قبل الحفظ.") }
            return
        }
        val existingPlace = uiState.value.placeSettings
        val lat = pendingCalibrationLocation?.latitude ?: existingPlace?.lat ?: 0.0
        val lng = pendingCalibrationLocation?.longitude ?: existingPlace?.lng ?: 0.0
        val entries = selected.map { c ->
            WifiFingerprintEntry(
                bssid = c.bssid.lowercase(),
                ssid = c.ssid,
                avgRssi = c.avgRssi,
                matchBySsid = c.matchBySsid || c.bssid.isBlank(),
                manual = c.manual
            )
        }
        val place = PlaceSettings(
            lat = lat,
            lng = lng,
            radiusMeters = radiusMeters.coerceIn(30, 500),
            wifiFingerprint = entries,
            ambientBle = pendingCalibrationBle.ifEmpty { existingPlace?.ambientBle.orEmpty() },
            wifiMatchMode = WifiMatcher.MODE_ANY
        )
        viewModelScope.launch {
            localActionState.update { it.copy(isBusy = true, errorBanner = null) }
            repository.savePlaceSettings(place).fold(
                onSuccess = {
                    geofenceManager.registerPlaceGeofence(place)
                    localActionState.update {
                        it.copy(
                            isBusy = false,
                            statusBanner = "تم حفظ بصمة المحل (${entries.size} شبكة محددة، الوضع: any)"
                        )
                    }
                },
                onFailure = { e ->
                    localActionState.update { it.copy(isBusy = false, errorBanner = e.message) }
                }
            )
        }
    }

    fun testCurrentWifiFingerprint() {
        val place = uiState.value.placeSettings
        val fingerprint = place?.wifiFingerprint.orEmpty()
        if (fingerprint.isEmpty()) {
            localActionState.update {
                it.copy(
                    wifiTestResult = WifiTestResultUi(
                        isInside = false,
                        matchedLines = emptyList(),
                        summaryArabic = "خارج — لا توجد بصمة محفوظة بعد"
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            val permErr = signalScanner.checkWifiScanPermissionArabic()
            if (permErr != null) {
                localActionState.update { it.copy(wifiPermissionError = permErr, errorBanner = permErr) }
                return@launch
            }
            localActionState.update { it.copy(isBusy = true, wifiPermissionError = null) }
            val scanned = signalScanner.scanWifiOnce(triggerActiveScan = true)
            val result = WifiMatcher.evaluateMatch(
                scanned = scanned,
                fingerprint = fingerprint,
                wifiMatchMode = place?.wifiMatchMode ?: WifiMatcher.MODE_ANY,
                minMatches = uiState.value.globalSettings.wifiMinMatches,
                weightedThreshold = uiState.value.globalSettings.wifiMatchThreshold
            )
            val lines = result.matchedItems.map { item ->
                val name = item.entry.ssid.ifBlank { "شبكة مخفية" }
                val modeTag = if (item.entry.matchBySsid || item.entry.bssid.isBlank()) "بالاسم" else item.entry.bssid
                "$name ($modeTag): ${item.seenRssi} dBm"
            }
            val verdict = if (result.matched) {
                "داخل ✓ (تطابق ${result.matchCount} من ${fingerprint.size})"
            } else {
                "خارج ✗ (تطابق ${result.matchCount} / مطلوب ${result.minMatches} بقوة > -88 dBm)"
            }
            localActionState.update {
                it.copy(
                    isBusy = false,
                    wifiTestResult = WifiTestResultUi(
                        isInside = result.matched,
                        matchedLines = lines,
                        summaryArabic = verdict
                    )
                )
            }
        }
    }

    // --- Problem 3: Station Pairing & ping+checkin ---

    fun pairStationFromString(raw: String, optionalHost: String?) {
        val parsedRes = StationPairingParser.parse(raw)
        parsedRes.fold(
            onSuccess = { parsed ->
                viewModelScope.launch {
                    localActionState.update { it.copy(isBusy = true, errorBanner = null, stationPingResult = "جاري حفظ المحطة وتنفيذ ping + checkin...") }
                    repository.saveStationPairing(parsed, optionalHost).fold(
                        onSuccess = {
                            val st = StationSettings(
                                sid = parsed.sid,
                                name = parsed.name,
                                port = parsed.port,
                                udp = parsed.udp,
                                host = optionalHost?.trim()?.takeIf { it.isNotEmpty() }
                            )
                            val pState = prefs.stateFlow.first()
                            val outcome = stationClient.pingThenCheckin(st, pState.personId, pState.deviceId)
                            localActionState.update {
                                it.copy(
                                    isBusy = false,
                                    statusBanner = "تم ربط المحطة: ${parsed.name}",
                                    stationPingResult = outcome.summaryArabic
                                )
                            }
                        },
                        onFailure = { e ->
                            localActionState.update { it.copy(isBusy = false, errorBanner = e.message) }
                        }
                    )
                }
            },
            onFailure = { e ->
                localActionState.update { it.copy(errorBanner = e.message) }
            }
        )
    }

    fun testStationConnection(optionalHostOverride: String? = null) {
        val stBase = uiState.value.stationSettings ?: return
        val st = if (!optionalHostOverride.isNullOrBlank()) {
            stBase.copy(host = optionalHostOverride.trim())
        } else stBase
        viewModelScope.launch {
            localActionState.update { it.copy(isBusy = true, stationPingResult = "جاري البحث وتنفيذ ping ثم checkin...") }
            val pState = prefs.stateFlow.first()
            val outcome = stationClient.pingThenCheckin(st, pState.personId, pState.deviceId)
            localActionState.update {
                it.copy(
                    isBusy = false,
                    stationPingResult = outcome.summaryArabic
                )
            }
        }
    }

    // --- Station Receipt Verification for Session Detail ---
    fun verifyReceiptEvent(event: AttendanceEvent): ReceiptVerificationResult? {
        if (event.type != "station_receipt") return null
        val receiptMap = event.payload["receipt"] as? Map<*, *> ?: return null
        val secret = uiState.value.stationSecret
        val receipt = StationReceipt(
            v = (receiptMap["v"] as? Number)?.toInt() ?: 1,
            sid = receiptMap["sid"]?.toString().orEmpty(),
            pid = receiptMap["pid"]?.toString().orEmpty(),
            did = receiptMap["did"]?.toString().orEmpty(),
            ts = (receiptMap["ts"] as? Number)?.toLong() ?: 0L,
            nonce = receiptMap["nonce"]?.toString().orEmpty(),
            sig = receiptMap["sig"]?.toString().orEmpty()
        )
        val stationTs = (event.payload["stationTs"] as? Number)?.toLong() ?: receipt.ts
        val phoneTsSec = (runCatching { event.at?.toDate()?.time }.getOrNull() ?: 0L) / 1000L
        val validSig = HmacSigner.verifyStationReceipt(secret, receipt)
        val skew = abs(phoneTsSec - stationTs) > uiState.value.globalSettings.timeSkewMaxSeconds
        return ReceiptVerificationResult(
            eventId = event.id,
            isValidSig = validSig,
            hasTimeSkew = skew,
            receiptTs = receipt.ts,
            stationTs = stationTs
        )
    }

    fun observePersonEvents(personId: String) = repository.observeEventsForPerson(personId)

    // --- Adjustments & Payroll ---
    fun addAdjustment(personId: String, type: String, amount: Double, note: String) {
        runAction("تم تسجيل الحركة المالية") { repository.addAdjustment(personId, type, amount, note) }
    }

    fun deleteAdjustment(id: String) {
        runAction("تم حذف الحركة المالية") { repository.deleteAdjustment(id) }
    }

    fun summarizePayroll(
        periodKey: String,
        customStart: LocalDate? = null,
        customEnd: LocalDate? = null
    ): List<PersonPayrollSummary> {
        val state = uiState.value
        val (startMs, endMs) = PayrollCalculator.periodBoundsMillis(periodKey, customStart, customEnd)
        return state.people.map { person ->
            PayrollCalculator.summarizePerson(
                person = person,
                sessions = state.sessions,
                adjustments = state.adjustments,
                global = state.globalSettings,
                rangeStartMillis = startMs,
                rangeEndMillis = endMs
            )
        }
    }

    // --- Messages ---
    fun sendMandatoryMessages(
        recipients: List<String>,
        title: String,
        body: String,
        priority: String,
        requireReply: Boolean,
        replyOptions: List<String>,
        allowText: Boolean,
        showOverApps: Boolean,
        remindEveryMinutes: Int
    ) {
        runAction("تم إرسال الرسالة الإلزامية") {
            repository.sendMandatoryMessages(
                recipientPersonIds = recipients,
                title = title,
                body = body,
                priority = priority,
                requireReply = requireReply,
                replyOptions = replyOptions,
                allowText = allowText,
                showOverApps = showOverApps,
                remindEveryMinutes = remindEveryMinutes
            )
        }
    }

    fun remindMessageNow(msgId: String) {
        runAction("تم إرسال تنبيه فوري للموظف") { repository.remindMessageNow(msgId) }
    }

    fun deleteMessage(msg: DawamMessage, reason: String) {
        runAction("تم حذف الرسالة") { repository.deleteMessageWithAudit(msg, reason) }
    }

    fun saveTemplates(templates: List<MessageTemplate>) {
        runAction("تم حفظ القوالب") { repository.saveMessageTemplates(templates) }
    }

    private data class Core1(
        val people: List<Person>,
        val presences: List<Presence>,
        val sessions: List<WorkSession>,
        val health: List<DeviceHealth>,
        val adjustments: List<Adjustment>
    )

    private data class Core2(
        val audit: List<AuditEntry>,
        val messages: List<DawamMessage>,
        val templates: List<MessageTemplate>,
        val global: GlobalSettings,
        val place: PlaceSettings?
    )

    private data class Core3(
        val station: StationSettings?,
        val secret: String,
        val devices: List<LinkedDevice>,
        val pairingCodes: List<PairingCode>,
        val prefState: LocalRuntimeState,
        val action: LocalActionState,
        val streamErrors: Map<String, String>
    )
}
