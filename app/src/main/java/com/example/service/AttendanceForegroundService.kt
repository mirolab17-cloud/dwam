package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.example.BuildConfig
import com.example.DawamApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppPreferences
import com.example.data.local.DawamDao
import com.example.data.local.LocalMessageEntity
import com.example.data.repository.DawamRepository
import com.example.data.repository.FirestoreCollections
import com.example.data.repository.toGlobalSettingsSafe
import com.example.data.repository.toPersonSafe
import com.example.data.repository.toPlaceSettingsSafe
import com.example.data.repository.toStationSettingsSafe
import com.example.data.sync.AttendanceCheckWorker
import com.example.data.sync.SyncWorker
import com.example.di.FirebaseClients
import com.example.domain.attendance.AttendanceDecisionEngine
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.attendance.CoexistenceLogic.AppRole
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GlobalSettings
import com.example.domain.model.PlaceSettings
import com.example.domain.model.SessionFlag
import com.example.domain.model.StationSettings
import com.example.domain.model.TrustLevel
import com.example.domain.signals.WifiMatcher
import com.example.engine.nearby.NearbyWitnessManager
import com.example.engine.signals.PermissionHelper
import com.example.engine.signals.SignalScanner
import com.example.engine.station.StationClient
import com.example.ui.reply.ReplyActivity
import com.google.firebase.Timestamp
import com.google.firebase.firestore.ListenerRegistration
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

@AndroidEntryPoint
class AttendanceForegroundService : Service() {

    @Inject lateinit var prefs: AppPreferences
    @Inject lateinit var dao: DawamDao
    @Inject lateinit var repository: DawamRepository
    @Inject lateinit var firebase: FirebaseClients
    @Inject lateinit var workManager: WorkManager
    @Inject lateinit var signalScanner: SignalScanner
    @Inject lateinit var stationClient: StationClient
    @Inject lateinit var nearbyManager: NearbyWitnessManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var overlayController: MessageOverlayController

    private var messagesListener: ListenerRegistration? = null
    private var presenceListener: ListenerRegistration? = null
    private var settingsListener: ListenerRegistration? = null
    private var healthListener: ListenerRegistration? = null

    private var attendanceLoopJob: Job? = null
    private var reminderLoopJob: Job? = null
    private var healthLoopJob: Job? = null
    private var beatLoopJob: Job? = null
    private var backupPresenceJob: Job? = null

    private var lastListenerAliveMillis: Long = 0L
    @Volatile private var currentRole: AppRole = AppRole.PRIMARY
    @Volatile private var cachedPreferredApp: String = CoexistenceLogic.APP_DAWAM
    @Volatile private var cachedPalhubBeatMs: Long = 0L

    private val checkMutex = Mutex()
    private val seenRemindNowMap = mutableMapOf<String, Long>()
    private val sessionWitnesses = mutableListOf<Pair<String, Long>>()
    private val sessionGaps = mutableListOf<Pair<Long, Long>>()
    private val sessionFlags = mutableSetOf<String>()
    private var hasValidStationReceiptInSession = false
    private var hasValidWitnessInSession = false

    override fun onCreate() {
        super.onCreate()
        overlayController = MessageOverlayController(this)
        if (!startForegroundWithGrantedTypes(buildPersistentNotification(notificationTextForRole(currentRole)))) {
            stopSelf()
            return
        }
        startLoops()
    }

    private fun computeAllowedForegroundServiceTypes(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        val hasLocation = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasLocation) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        val hasConnectedDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                this, Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                this, Manifest.permission.BLUETOOTH_ADVERTISE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (hasConnectedDevice) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        return types
    }

    private fun startForegroundWithGrantedTypes(notification: Notification): Boolean {
        val types = computeAllowedForegroundServiceTypes()
        return try {
            ServiceCompat.startForeground(this, ATTENDANCE_NOTIF_ID, notification, types)
            true
        } catch (e: Exception) {
            Log.w("DawamFGS", "startForeground with types=$types failed, falling back to dataSync", e)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        ATTENDANCE_NOTIF_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(ATTENDANCE_NOTIF_ID, notification)
                }
                true
            } catch (fallbackError: Exception) {
                Log.e("DawamFGS", "Failed to start foreground service even with fallback", fallbackError)
                false
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val isMock = intent?.getBooleanExtra(EXTRA_IS_MOCK, false) ?: false

        when (action) {
            ACTION_GEOFENCE_ENTER -> {
                serviceScope.launch {
                    handleGeofenceTrigger("geofence_enter", isMock)
                }
            }
            ACTION_GEOFENCE_EXIT -> {
                serviceScope.launch {
                    handleGeofenceTrigger("geofence_exit", false)
                }
            }
            ACTION_CHECK_NOW -> {
                serviceScope.launch {
                    ensureListeners()
                    performPeriodicPresenceCheck(trigger = "manual_check", isMockFromEvent = false)
                }
            }
            ACTION_REFRESH_MESSAGES -> {
                serviceScope.launch {
                    ensureListeners()
                    if (currentRole == AppRole.PRIMARY) {
                        presentOldestPendingMessage(forceShow = true)
                    }
                }
            }
            else -> {
                serviceScope.launch {
                    ensureListeners()
                    evaluateCoexistenceRole()
                    if (currentRole == AppRole.PRIMARY) {
                        presentOldestPendingMessage(forceShow = false)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startLoops() {
        try {
            AttendanceCheckWorker.schedule(workManager)
        } catch (e: Exception) {
            Log.w("DawamFGS", "Failed to schedule backup check worker", e)
        }

        serviceScope.launch {
            ensureListeners()
            evaluateCoexistenceRole()
            if (currentRole == AppRole.PRIMARY) {
                presentOldestPendingMessage(forceShow = false)
            }
        }

        // Reminder loop (only presents overlay/notification while PRIMARY)
        reminderLoopJob = serviceScope.launch {
            while (isActive) {
                delay(30_000L)
                if (currentRole == AppRole.PRIMARY) {
                    checkReminders()
                }
            }
        }

        // Periodic presence check every 5 minutes WHETHER OR NOT a session is open
        attendanceLoopJob = serviceScope.launch {
            delay(15_000L) // Quick initial check after service starts
            while (isActive) {
                val state = prefs.stateFlow.first()
                if (state.personId.isNotBlank()) {
                    performPeriodicPresenceCheck(trigger = "periodic_5m", isMockFromEvent = false)
                }
                delay(PERIODIC_CHECK_INTERVAL_MS)
            }
        }

        // Coexistence heartbeat every 5 minutes: writes appBeats.dawam with merge and re-evaluates role
        beatLoopJob = serviceScope.launch {
            while (isActive) {
                val state = prefs.stateFlow.first()
                if (state.personId.isNotBlank()) {
                    repository.writeAppBeat(state.personId)
                    evaluateCoexistenceRole()
                }
                delay(CoexistenceLogic.HEARTBEAT_INTERVAL_MS)
            }
        }

        // Backup lightweight presence check every 15 minutes
        backupPresenceJob = serviceScope.launch {
            while (isActive) {
                delay(CoexistenceLogic.BACKUP_PRESENCE_CHECK_INTERVAL_MS)
                val state = prefs.stateFlow.first()
                if (state.personId.isNotBlank()) {
                    syncPresenceFromServerOnce(state.personId)
                }
            }
        }

        // Full health snapshot loop (existing cadence preserved)
        healthLoopJob = serviceScope.launch {
            while (isActive) {
                val state = prefs.stateFlow.first()
                if (state.personId.isNotBlank()) {
                    publishHealthSnapshot(state.personId)
                }
                val intervalMs = if (state.activeOpenSessionId.isNotBlank()) 15 * 60_000L else 60 * 60_000L
                delay(intervalMs)
            }
        }
    }

    private suspend fun ensureListeners() {
        val state = prefs.stateFlow.first()
        val personId = state.personId
        if (personId.isBlank()) return
        restartMessagesListenerIfNeeded(personId)
        startPresenceListenerIfNeeded(personId)
        startSettingsListenerIfNeeded()
        startHealthListenerIfNeeded(personId)
    }

    private fun startSettingsListenerIfNeeded() {
        val db = firebase.firestore ?: return
        if (settingsListener != null) return
        settingsListener = db.collection(FirestoreCollections.SETTINGS).document("global")
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                val pref = snap.getString("preferredApp")?.takeIf { it.isNotBlank() }
                    ?: CoexistenceLogic.APP_DAWAM
                cachedPreferredApp = pref
                serviceScope.launch { evaluateCoexistenceRole(forceSkipFetch = true) }
            }
    }

    private fun startHealthListenerIfNeeded(personId: String) {
        val db = firebase.firestore ?: return
        if (healthListener != null) return
        healthListener = db.collection(FirestoreCollections.HEALTH).document(personId)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                val beatsMap = snap.get("appBeats") as? Map<*, *>
                val palhubTs = beatsMap?.get(CoexistenceLogic.APP_PALHUB) as? Timestamp
                cachedPalhubBeatMs = palhubTs?.toDate()?.time ?: 0L
                serviceScope.launch { evaluateCoexistenceRole(forceSkipFetch = true) }
            }
    }

    private suspend fun evaluateCoexistenceRole(forceSkipFetch: Boolean = false) {
        val state = prefs.stateFlow.first()
        val personId = state.personId
        if (!forceSkipFetch) {
            val db = firebase.firestore
            if (db != null) {
                try {
                    val gSnap = db.collection(FirestoreCollections.SETTINGS).document("global").get().await()
                    cachedPreferredApp = gSnap.getString("preferredApp")?.takeIf { it.isNotBlank() }
                        ?: CoexistenceLogic.APP_DAWAM
                } catch (_: Exception) {
                }
                if (personId.isNotBlank()) {
                    try {
                        val hSnap = db.collection(FirestoreCollections.HEALTH).document(personId).get().await()
                        val beatsMap = hSnap.get("appBeats") as? Map<*, *>
                        val palhubTs = beatsMap?.get(CoexistenceLogic.APP_PALHUB) as? Timestamp
                        cachedPalhubBeatMs = palhubTs?.toDate()?.time ?: 0L
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val newRole = CoexistenceLogic.resolveAppRole(
            preferredApp = cachedPreferredApp,
            otherAppBeatMillis = cachedPalhubBeatMs.takeIf { it > 0L },
            nowMillis = System.currentTimeMillis(),
            myApp = CoexistenceLogic.APP_DAWAM
        )
        val changed = (newRole != currentRole)
        currentRole = newRole
        prefs.setCoexistenceStatus(newRole.name, cachedPalhubBeatMs)

        if (changed) {
            Log.i("DawamCoex", "Role switched to ${newRole.name} (preferred=$cachedPreferredApp, palhubBeat=$cachedPalhubBeatMs)")
            if (newRole == AppRole.BACKUP) {
                mainHandler.post { overlayController.dismiss() }
                cancelMessageNotification()
            } else {
                presentOldestPendingMessage(forceShow = false)
            }
        }
        updateForegroundNotification(notificationTextForRole(newRole))
    }

    private fun notificationTextForRole(role: AppRole): String = when (role) {
        AppRole.PRIMARY -> "دوام — الحضور التلقائي يعمل"
        AppRole.BACKUP -> "دوام — وضع الاحتياط"
    }

    private fun startPresenceListenerIfNeeded(personId: String) {
        val db = firebase.firestore ?: return
        if (presenceListener != null) return
        presenceListener = db.collection(FirestoreCollections.PRESENCE).document(personId)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null || !snap.exists()) return@addSnapshotListener
                val remoteOpen = snap.getString("openSessionId").orEmpty()
                val remoteState = snap.getString("state") ?: if (remoteOpen.isNotBlank()) "IN" else "OUT"
                serviceScope.launch {
                    applyRemotePresence(remoteOpen, remoteState)
                }
            }
    }

    private suspend fun syncPresenceFromServerOnce(personId: String) {
        val db = firebase.firestore ?: return
        try {
            val snap = db.collection(FirestoreCollections.PRESENCE).document(personId).get().await()
            if (!snap.exists()) return
            val remoteOpen = snap.getString("openSessionId").orEmpty()
            val remoteState = snap.getString("state") ?: if (remoteOpen.isNotBlank()) "IN" else "OUT"
            applyRemotePresence(remoteOpen, remoteState)
        } catch (_: Exception) {
        }
    }

    private suspend fun applyRemotePresence(remoteOpenSessionId: String, remoteState: String) {
        val local = prefs.stateFlow.first()
        if (remoteOpenSessionId == local.activeOpenSessionId && remoteState == local.presenceState) {
            return
        }
        if (remoteOpenSessionId.isBlank() || remoteState == "OUT") {
            resetInMemorySessionState()
            prefs.updateAttendanceState("", "OUT", local.lastConfirmedInStoreAt, 0L)
        } else {
            if (local.activeOpenSessionId != remoteOpenSessionId) {
                resetInMemorySessionState()
            }
            prefs.updateAttendanceState(
                openSessionId = remoteOpenSessionId,
                presenceState = remoteState,
                lastConfirmedAt = maxOf(local.lastConfirmedInStoreAt, System.currentTimeMillis()),
                pendingExitSinceAt = if (remoteState == "TEMP_OUT") local.pendingExitSinceAt else 0L
            )
        }
    }

    private fun resetInMemorySessionState() {
        sessionWitnesses.clear()
        sessionGaps.clear()
        sessionFlags.clear()
        hasValidStationReceiptInSession = false
        hasValidWitnessInSession = false
    }

    private suspend fun restartMessagesListenerIfNeeded(personId: String) {
        val db = firebase.firestore ?: return
        if (messagesListener != null) return

        // Snapshot listener on att_messages where personId == myPersonId and status in [sent, delivered, read] (NO orderBy)
        messagesListener = db.collection(FirestoreCollections.MESSAGES)
            .whereEqualTo("personId", personId)
            .whereIn("status", listOf("sent", "delivered", "read"))
            .addSnapshotListener { snapshots, error ->
                if (error != null) {
                    Log.w("DawamMsgListener", "Snapshot error", error)
                    return@addSnapshotListener
                }
                lastListenerAliveMillis = System.currentTimeMillis()
                if (snapshots == null) return@addSnapshotListener

                serviceScope.launch {
                    val entities = mutableListOf<LocalMessageEntity>()
                    var triggerImmediatePresentation = false

                    for (doc in snapshots.documents) {
                        val id = doc.id
                        val status = doc.getString("status") ?: "sent"
                        val requireReply = doc.getBoolean("requireReply") ?: true
                        val title = doc.getString("title").orEmpty()
                        val body = doc.getString("body").orEmpty()
                        val priority = doc.getString("priority") ?: "normal"
                        val allowText = doc.getBoolean("allowText") ?: false
                        val showOverApps = doc.getBoolean("showOverApps") ?: true
                        val remindEvery = (doc.getLong("remindEveryMinutes") ?: 5L).toInt()
                        val groupId = doc.getString("groupId").orEmpty()
                        val createdMs = doc.getTimestamp("createdAtServer")?.toDate()?.time
                            ?: System.currentTimeMillis()
                        val remindNowMs = doc.getTimestamp("remindNowAt")?.toDate()?.time ?: 0L
                        val options = (doc.get("replyOptions") as? List<*>)?.mapNotNull { it?.toString() }
                            ?: listOf("تم", "مفهوم", "لا أستطيع")

                        if (status == "sent" && currentRole == AppRole.PRIMARY) {
                            repository.markMessageDelivered(id)
                            triggerImmediatePresentation = true
                        }
                        if (remindNowMs > 0L && seenRemindNowMap[id] != remindNowMs) {
                            seenRemindNowMap[id] = remindNowMs
                            if (currentRole == AppRole.PRIMARY) {
                                triggerImmediatePresentation = true
                            }
                        }

                        entities.add(
                            LocalMessageEntity(
                                msgId = id,
                                personId = personId,
                                groupId = groupId,
                                title = title,
                                body = body,
                                priority = priority,
                                requireReply = requireReply,
                                replyOptionsJson = JSONArray(options).toString(),
                                allowText = allowText,
                                showOverApps = showOverApps,
                                remindEveryMinutes = remindEvery,
                                status = if (status == "sent" && currentRole == AppRole.PRIMARY) "delivered" else status,
                                createdAtMillis = createdMs,
                                remindNowSeqMillis = remindNowMs
                            )
                        )
                    }

                    if (entities.isEmpty()) {
                        // Also closes ReplyActivity & overlay immediately when the other app replies!
                        dao.clearAllLocalMessages()
                        mainHandler.post { overlayController.dismiss() }
                        cancelMessageNotification()
                    } else {
                        dao.upsertMessages(entities)
                        dao.deleteMessagesNotIn(entities.map { it.msgId })
                        if (currentRole == AppRole.PRIMARY) {
                            presentOldestPendingMessage(forceShow = triggerImmediatePresentation)
                        } else {
                            mainHandler.post { overlayController.dismiss() }
                            cancelMessageNotification()
                        }
                    }
                }
            }
    }

    private suspend fun checkReminders() {
        val pending = dao.getPendingMandatoryMessages()
        val oldest = pending.firstOrNull { it.requireReply } ?: return
        if (oldest.remindEveryMinutes <= 0) return

        val now = System.currentTimeMillis()
        val intervalMs = oldest.remindEveryMinutes * 60_000L
        if (oldest.lastRemindedAtMillis == 0L || (now - oldest.lastRemindedAtMillis) >= intervalMs) {
            presentOldestPendingMessage(forceShow = true)
        }
    }

    private suspend fun presentOldestPendingMessage(forceShow: Boolean) {
        if (currentRole != AppRole.PRIMARY) {
            mainHandler.post { overlayController.dismiss() }
            cancelMessageNotification()
            return
        }

        val pending = dao.getPendingMandatoryMessages()
        val oldest = pending.firstOrNull()
        if (oldest == null) {
            mainHandler.post { overlayController.dismiss() }
            cancelMessageNotification()
            return
        }

        if (forceShow || oldest.lastRemindedAtMillis == 0L) {
            dao.updateLastRemindedAt(oldest.msgId, System.currentTimeMillis())
            postMandatoryMessageNotification(oldest)

            val pm = getSystemService(PowerManager::class.java)
            val isInteractive = pm?.isInteractive ?: true
            if (oldest.showOverApps && Settings.canDrawOverlays(this) && isInteractive) {
                mainHandler.post {
                    overlayController.show(oldest, pending.size) { msgId, reqReply, option, text ->
                        serviceScope.launch {
                            repository.enqueueMessageReply(msgId, reqReply, option, text)
                            SyncWorker.enqueue(workManager)
                            mainHandler.post {
                                overlayController.dismiss()
                                Toast.makeText(
                                    applicationContext,
                                    "تم إرسال ردك",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            presentOldestPendingMessage(forceShow = true)
                        }
                    }
                }
            }
        }
    }

    private fun postMandatoryMessageNotification(msg: LocalMessageEntity) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val replyIntent = Intent(this, ReplyActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val fullScreenPending = PendingIntent.getActivity(this, MESSAGE_NOTIF_ID, replyIntent, piFlags)

        val channelId = if (msg.priority == "urgent") {
            DawamApp.CHANNEL_MESSAGES_URGENT
        } else {
            DawamApp.CHANNEL_MESSAGES
        }

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(msg.title)
            .setContentText(msg.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg.body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(msg.requireReply)
            .setAutoCancel(!msg.requireReply)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(0, "رد الآن", fullScreenPending)

        try {
            nm.notify(MESSAGE_NOTIF_ID, builder.build())
        } catch (e: SecurityException) {
            Log.w("DawamFGS", "POST_NOTIFICATIONS not granted when showing mandatory message", e)
        } catch (e: Exception) {
            Log.w("DawamFGS", "Failed to post mandatory message notification", e)
        }
    }

    private fun cancelMessageNotification() {
        getSystemService(NotificationManager::class.java)?.cancel(MESSAGE_NOTIF_ID)
    }

    // --- Attendance Engine ---

    private suspend fun handleGeofenceTrigger(triggerType: String, isMockFromEvent: Boolean) {
        val state = prefs.stateFlow.first()
        val personId = state.personId
        if (personId.isBlank()) return
        evaluateCoexistenceRole()
        if (currentRole == AppRole.BACKUP) {
            repository.writeAppBeat(personId)
            return
        }
        repository.recordEventLocally(
            personId,
            triggerType,
            System.currentTimeMillis(),
            mapOf("mock" to isMockFromEvent)
        )
        performPeriodicPresenceCheck(trigger = triggerType, isMockFromEvent = isMockFromEvent)
    }

    /**
     * Unified signal-based check run every 5 minutes (and on geofence ENTER/EXIT or manual button),
     * whether or not there is an open session.
     */
    private suspend fun performPeriodicPresenceCheck(
        trigger: String,
        isMockFromEvent: Boolean
    ) = checkMutex.withLock {
        val initialState = prefs.stateFlow.first()
        val personId = initialState.personId
        val deviceId = initialState.deviceId
        if (personId.isBlank() || deviceId.isBlank()) return@withLock

        evaluateCoexistenceRole()
        syncPresenceFromServerOnce(personId)
        if (currentRole == AppRole.BACKUP) {
            repository.writeAppBeat(personId)
            return@withLock
        }

        val now = System.currentTimeMillis()
        val global = loadGlobalSettings()
        val place = loadPlaceSettings()
        val station = loadStationSettings()

        val placeCalibrated = place != null && place.wifiFingerprint.isNotEmpty()
        var wifiMatched = false
        var stationOk = false
        var witnessFound = false

        // 0. Location mock check
        val loc = signalScanner.getCurrentLocation()
        val isMock = isMockFromEvent || signalScanner.isLocationMocked(loc)
        if (isMock) sessionFlags.add(SessionFlag.MOCK_LOCATION)

        // 1. Wi-Fi fingerprint check (supports new "any" mode & legacy "weighted" mode)
        val scannedWifi = signalScanner.scanWifiOnce(triggerActiveScan = true)
        prefs.setLastScanAt(now)
        if (place != null && place.wifiFingerprint.isNotEmpty()) {
            val wifiResult = WifiMatcher.evaluateMatch(
                scanned = scannedWifi,
                fingerprint = place.wifiFingerprint,
                wifiMatchMode = place.wifiMatchMode,
                minMatches = global.wifiMinMatches,
                weightedThreshold = global.wifiMatchThreshold
            )
            wifiMatched = wifiResult.matched
            if (wifiMatched) {
                repository.recordEventLocally(
                    personId,
                    "wifi_match",
                    now,
                    mapOf(
                        "mode" to wifiResult.mode,
                        "matchCount" to wifiResult.matchCount,
                        "score" to wifiResult.score,
                        "count" to scannedWifi.size
                    )
                )
            }
        }

        // 2. Station ping THEN checkin on EVERY check (even without an open session!)
        if (station != null) {
            val outcome = stationClient.pingThenCheckin(station, personId, deviceId)
            if (outcome.checkinOk && outcome.receipt != null) {
                stationOk = true
                hasValidStationReceiptInSession = true
                val receipt = outcome.receipt
                repository.recordStationReceiptLocally(
                    sid = receipt.sid,
                    pid = receipt.pid,
                    did = receipt.did,
                    ts = receipt.ts,
                    nonce = receipt.nonce,
                    sig = receipt.sig,
                    stationTs = outcome.stationTs
                )
                val skewSeconds = abs((now / 1000L) - outcome.stationTs)
                if (skewSeconds > global.timeSkewMaxSeconds) {
                    sessionFlags.add(SessionFlag.TIME_SKEW)
                }
            }
        }

        // 3. Nearby witnesses (PRIMARY only)
        val witnesses = nearbyManager.runWitnessPulse(
            serviceId = global.nearbyServiceId,
            nearbySecret = global.nearbySecret,
            myPersonId = personId,
            myDeviceId = deviceId
        )
        if (witnesses.isNotEmpty()) {
            witnessFound = true
            hasValidWitnessInSession = true
            witnesses.forEach { w ->
                if (sessionWitnesses.none { it.first == w.personId }) {
                    sessionWitnesses.add(w.personId to w.atMillis)
                }
                repository.recordEventLocally(
                    personId,
                    "witness",
                    w.atMillis,
                    mapOf("peerPersonId" to w.personId, "peerDeviceId" to w.deviceId)
                )
            }
        }

        // Refresh state and adopt any open session from att_presence (coexistence rule)
        val currentState = prefs.stateFlow.first()
        val remoteOpen = readRemoteOpenSessionId(personId)
        val effectiveOpenId = remoteOpen.ifBlank { currentState.activeOpenSessionId }
        if (remoteOpen.isNotBlank() && currentState.activeOpenSessionId.isBlank()) {
            prefs.updateAttendanceState(
                openSessionId = remoteOpen,
                presenceState = currentState.presenceState.takeIf { it != "OUT" } ?: "IN",
                lastConfirmedAt = currentState.lastConfirmedInStoreAt.takeIf { it > 0L } ?: now,
                pendingExitSinceAt = currentState.pendingExitSinceAt
            )
        }

        // Static on charger detection (when session is open)
        if (effectiveOpenId.isNotBlank()) {
            val battery = signalScanner.getBatterySnapshot()
            if (battery.charging) {
                val staticSince = currentState.staticSinceAt.takeIf { it > 0L } ?: now
                if (currentState.staticSinceAt == 0L) prefs.setStaticSinceAt(now)
                if ((now - staticSince) >= global.staticChargingMinutes * 60_000L) {
                    sessionFlags.add(SessionFlag.STATIC_CHARGING)
                    repository.recordEventLocally(
                        personId, "static", now,
                        mapOf("charging" to true, "minutes" to ((now - staticSince) / 60_000L))
                    )
                }
            } else {
                prefs.setStaticSinceAt(0L)
            }
            if (abs(currentState.lastServerOffsetMs) > global.timeSkewMaxSeconds * 1000L) {
                sessionFlags.add(SessionFlag.TIME_SKEW)
            }
        }

        val graceMinutes = loadPersonGraceMinutes(personId, global.exitGraceMinutes)
        val signals = AttendanceDecisionEngine.SignalInputs(
            wifiMatched = wifiMatched,
            stationOk = stationOk,
            witnessFound = witnessFound,
            placeCalibrated = placeCalibrated
        )
        val snapshot = AttendanceDecisionEngine.Snapshot(
            openSessionId = effectiveOpenId,
            presenceState = currentState.presenceState,
            lastConfirmedInStoreAt = currentState.lastConfirmedInStoreAt,
            pendingExitSinceAt = currentState.pendingExitSinceAt,
            consecutiveMisses = currentState.consecutiveMisses
        )

        val decision = AttendanceDecisionEngine.evaluate(
            snapshot = snapshot,
            signals = signals,
            nowMillis = now,
            missesToExit = global.missesToExit,
            exitGraceMinutes = graceMinutes
        )

        when (decision) {
            is AttendanceDecisionEngine.Decision.StayOut -> {
                prefs.setConsecutiveMisses(0)
                prefs.setLastCheckResult(decision.summaryArabic, now)
            }
            is AttendanceDecisionEngine.Decision.OpenSession -> {
                val sessionId = "sess_" + UUID.randomUUID().toString().replace("-", "").take(12)
                val trust = computeTrust(
                    hasWifi = wifiMatched,
                    hasWitnessOrStation = hasValidWitnessInSession || hasValidStationReceiptInSession || stationOk || witnessFound,
                    flags = sessionFlags
                )
                repository.enqueueSessionOpen(
                    personId = personId,
                    sessionId = sessionId,
                    startAtMillis = decision.startAtMillis,
                    trust = trust,
                    flags = sessionFlags.toList()
                )
                prefs.updateAttendanceState(
                    openSessionId = sessionId,
                    presenceState = "IN",
                    lastConfirmedAt = decision.startAtMillis,
                    pendingExitSinceAt = 0L
                )
                prefs.setConsecutiveMisses(0)
                prefs.setLastCheckResult(decision.summaryArabic, now)
            }
            is AttendanceDecisionEngine.Decision.KeepInAndConfirm -> {
                decision.recordedGap?.let { gap ->
                    sessionGaps.add(gap)
                    sessionFlags.add(SessionFlag.GAP)
                }
                prefs.updateAttendanceState(
                    openSessionId = effectiveOpenId,
                    presenceState = "IN",
                    lastConfirmedAt = decision.newLastConfirmedAt,
                    pendingExitSinceAt = 0L
                )
                prefs.setConsecutiveMisses(0)
                prefs.setLastCheckResult(decision.summaryArabic, now)
                val trust = computeTrust(
                    hasWifi = wifiMatched || true,
                    hasWitnessOrStation = hasValidWitnessInSession || hasValidStationReceiptInSession,
                    flags = sessionFlags
                )
                repository.enqueueSessionUpdate(
                    personId = personId,
                    sessionId = effectiveOpenId,
                    trust = trust,
                    flags = sessionFlags.toList(),
                    witnesses = sessionWitnesses.toList(),
                    gaps = sessionGaps.toList()
                )
                repository.updatePresenceState(personId, "IN", effectiveOpenId)
            }
            is AttendanceDecisionEngine.Decision.KeepWaiting -> {
                prefs.setConsecutiveMisses(decision.newConsecutiveMisses)
                prefs.setLastCheckResult(decision.summaryArabic, now)
            }
            is AttendanceDecisionEngine.Decision.EnterTempOut -> {
                prefs.setConsecutiveMisses(decision.newConsecutiveMisses)
                prefs.updateAttendanceState(
                    openSessionId = effectiveOpenId,
                    presenceState = "TEMP_OUT",
                    lastConfirmedAt = currentState.lastConfirmedInStoreAt,
                    pendingExitSinceAt = decision.pendingExitSinceAt
                )
                prefs.setLastCheckResult(decision.summaryArabic, now)
                repository.updatePresenceState(personId, "TEMP_OUT", effectiveOpenId)
                repository.recordEventLocally(
                    personId,
                    "temp_out",
                    now,
                    mapOf("trigger" to trigger, "misses" to decision.newConsecutiveMisses)
                )
            }
            is AttendanceDecisionEngine.Decision.CloseSession -> {
                prefs.setConsecutiveMisses(0)
                prefs.setLastCheckResult(decision.summaryArabic, now)
                closeOpenSession(decision.endAtMillis)
            }
        }

        Log.i("DawamCheck", "[$trigger] ${signals.arabicSummary()} -> ${decision.javaClass.simpleName}")
        updateForegroundNotification(notificationTextForRole(currentRole))
        SyncWorker.enqueue(workManager)
    }

    private suspend fun readRemoteOpenSessionId(personId: String): String = try {
        val db = firebase.firestore ?: return ""
        val snap = db.collection(FirestoreCollections.PRESENCE).document(personId).get().await()
        snap.getString("openSessionId").orEmpty()
    } catch (_: Exception) {
        ""
    }

    private suspend fun closeOpenSession(endAtMillis: Long) {
        val state = prefs.stateFlow.first()
        val personId = state.personId
        val sessionId = state.activeOpenSessionId
        if (personId.isBlank() || sessionId.isBlank()) return

        val global = loadGlobalSettings()
        val minMinutes = loadPersonMinSessionMinutes(personId, global.minSessionMinutes)

        // Read startAt from Firestore cache/server or estimate from state
        val startAtMillis = try {
            firebase.firestore?.collection(FirestoreCollections.SESSIONS)?.document(sessionId)?.get()?.await()
                ?.getTimestamp("startAt")?.toDate()?.time
        } catch (_: Exception) {
            null
        } ?: (endAtMillis - 60_000L)

        val safeEnd = maxOf(endAtMillis, startAtMillis + 60_000L)
        val durationMin = ((safeEnd - startAtMillis) / 60_000L).toInt().coerceAtLeast(1)

        if (durationMin < minMinutes) {
            sessionFlags.add(SessionFlag.VISIT)
        } else {
            sessionFlags.remove(SessionFlag.VISIT)
        }

        val trust = computeTrust(
            hasWifi = true,
            hasWitnessOrStation = hasValidWitnessInSession || hasValidStationReceiptInSession,
            flags = sessionFlags
        )

        repository.enqueueSessionClose(
            personId = personId,
            sessionId = sessionId,
            endAtMillis = safeEnd,
            durationMinutes = durationMin,
            trust = trust,
            flags = sessionFlags.toList()
        )
        prefs.updateAttendanceState("", "OUT", safeEnd, 0L)
        resetInMemorySessionState()

        updateForegroundNotification(notificationTextForRole(currentRole))
        SyncWorker.enqueue(workManager)
    }

    private fun computeTrust(
        hasWifi: Boolean,
        hasWitnessOrStation: Boolean,
        flags: Set<String>
    ): String {
        val hasRedFlag = SessionFlag.MOCK_LOCATION in flags ||
            SessionFlag.TIME_SKEW in flags ||
            SessionFlag.STATIC_CHARGING in flags ||
            SessionFlag.STATION_INVALID in flags
        return when {
            hasRedFlag -> TrustLevel.RED
            hasWifi && hasWitnessOrStation -> TrustLevel.GREEN
            hasWifi -> TrustLevel.YELLOW
            else -> TrustLevel.RED
        }
    }

    private suspend fun publishHealthSnapshot(personId: String) {
        val state = prefs.stateFlow.first()
        val perms = PermissionHelper.checkAll(this, state.autostartConfirmed)
        val battery = signalScanner.getBatterySnapshot()
        val health = DeviceHealth(
            personId = personId,
            lastHeartbeat = Timestamp.now(),
            permissions = perms.toPermissionsMap(),
            batteryOptimizationIgnored = perms.batteryOptimizationIgnored,
            batteryLevel = battery.level,
            charging = battery.charging,
            appVersion = BuildConfig.VERSION_NAME,
            lastScanAt = state.lastScanAt.takeIf { it > 0L }?.let { Timestamp(Date(it)) },
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            notificationsGranted = perms.notifications,
            overlayGranted = perms.overlay,
            fullScreenGranted = perms.fullScreenIntent,
            messagesListenerAlive = lastListenerAliveMillis.takeIf { it > 0L }
                ?.let { Timestamp(Date(it)) }
        )
        repository.writeHealthSnapshot(health)
    }

    private suspend fun loadGlobalSettings(): GlobalSettings = try {
        val db = firebase.firestore ?: return GlobalSettings()
        db.collection(FirestoreCollections.SETTINGS).document("global").get().await()
            .toGlobalSettingsSafe()
    } catch (_: Exception) {
        GlobalSettings()
    }

    private suspend fun loadPlaceSettings(): PlaceSettings? = try {
        val db = firebase.firestore ?: return null
        db.collection(FirestoreCollections.SETTINGS).document("place").get().await()
            .toPlaceSettingsSafe()
    } catch (_: Exception) {
        null
    }

    private suspend fun loadStationSettings(): StationSettings? = try {
        val db = firebase.firestore ?: return null
        val snap = db.collection(FirestoreCollections.SETTINGS).document("station").get().await()
        snap.toStationSettingsSafe()
    } catch (_: Exception) {
        null
    }

    private suspend fun loadPersonGraceMinutes(personId: String, defaultVal: Int): Int = try {
        val db = firebase.firestore ?: return defaultVal
        val p = db.collection(FirestoreCollections.PEOPLE).document(personId).get().await()
            .toPersonSafe()
        p?.payConfig?.overrides?.exitGraceMinutes ?: defaultVal
    } catch (_: Exception) {
        defaultVal
    }

    private suspend fun loadPersonMinSessionMinutes(personId: String, defaultVal: Int): Int = try {
        val db = firebase.firestore ?: return defaultVal
        val p = db.collection(FirestoreCollections.PEOPLE).document(personId).get().await()
            .toPersonSafe()
        p?.payConfig?.overrides?.minSessionMinutes ?: defaultVal
    } catch (_: Exception) {
        defaultVal
    }

    private fun buildPersistentNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this, 4100, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, DawamApp.CHANNEL_ATTENDANCE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("دوام")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateForegroundNotification(text: String) {
        try {
            getSystemService(NotificationManager::class.java)
                ?.notify(ATTENDANCE_NOTIF_ID, buildPersistentNotification(text))
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        messagesListener?.remove()
        messagesListener = null
        presenceListener?.remove()
        presenceListener = null
        settingsListener?.remove()
        settingsListener = null
        healthListener?.remove()
        healthListener = null
        mainHandler.post { overlayController.dismiss() }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ATTENDANCE_NOTIF_ID = 4101
        const val MESSAGE_NOTIF_ID = 4102

        const val PERIODIC_CHECK_INTERVAL_MS = 5 * 60_000L

        const val ACTION_START_MONITORING = "com.example.action.START_MONITORING"
        const val ACTION_GEOFENCE_ENTER = "com.example.action.GEOFENCE_ENTER"
        const val ACTION_GEOFENCE_EXIT = "com.example.action.GEOFENCE_EXIT"
        const val ACTION_CHECK_NOW = "com.example.action.CHECK_NOW"
        const val ACTION_REFRESH_MESSAGES = "com.example.action.REFRESH_MESSAGES"
        const val EXTRA_IS_MOCK = "extra_is_mock"

        fun start(context: Context, action: String = ACTION_START_MONITORING) {
            val intent = Intent(context, AttendanceForegroundService::class.java).apply {
                this.action = action
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w("DawamFGS", "Unable to start foreground service safely", e)
            }
        }
    }
}
