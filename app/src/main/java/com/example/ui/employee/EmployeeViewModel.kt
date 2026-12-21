package com.example.ui.employee

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferences
import com.example.data.local.DawamDao
import com.example.data.local.LocalMessageEntity
import com.example.data.repository.DawamRepository
import com.example.domain.model.DawamMessage
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GlobalSettings
import com.example.domain.model.Person
import com.example.domain.model.Presence
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.domain.payroll.PersonPayrollSummary
import com.example.engine.geofence.GeofenceManager
import com.example.engine.signals.PermissionHelper
import com.example.engine.signals.PermissionStatusSnapshot
import com.example.service.AttendanceForegroundService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EmployeeUiState(
    val person: Person? = null,
    val presence: Presence? = null,
    val globalSettings: GlobalSettings = GlobalSettings(),
    val sessions: List<WorkSession> = emptyList(),
    val todayMinutes: Int = 0,
    val monthMinutes: Int = 0,
    val monthPaySummary: PersonPayrollSummary? = null,
    val messages: List<DawamMessage> = emptyList(),
    val pendingMandatoryMessages: List<LocalMessageEntity> = emptyList(),
    val health: DeviceHealth? = null,
    val wizardCompleted: Boolean = false,
    val autostartConfirmed: Boolean = false,
    val currentAppRole: String = "PRIMARY",
    val otherAppBeatAtMs: Long = 0L,
    val lastCheckResultArabic: String = "",
    val lastCheckAtMs: Long = 0L
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EmployeeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: AppPreferences,
    private val dao: DawamDao,
    private val repository: DawamRepository,
    private val geofenceManager: GeofenceManager
) : ViewModel() {

    private val permissionTick = MutableStateFlow(0)

    val uiState: StateFlow<EmployeeUiState> = prefs.stateFlow
        .flatMapLatest { local ->
            val pid = local.personId
            if (pid.isBlank()) {
                flowOf(EmployeeUiState(wizardCompleted = local.wizardCompleted, autostartConfirmed = local.autostartConfirmed))
            } else {
                val baseFlow = combine(
                    repository.observePerson(pid),
                    repository.observePresence(pid),
                    repository.observeGlobalSettings(),
                    repository.observeSessionsForPerson(pid),
                    repository.observeMessagesForPerson(pid)
                ) { person, presence, global, sessions, messages ->
                    Tuple5(person, presence, global, sessions, messages)
                }

                val extraFlow = combine(
                    repository.observeHealth(pid),
                    repository.observeAdjustments(),
                    dao.observePendingMandatoryMessages(),
                    prefs.stateFlow
                ) { health, adjustments, pendingLocal, prefState ->
                    Tuple4(health, adjustments, pendingLocal, prefState)
                }

                combine(baseFlow, extraFlow) { b, e ->
                    val person = b.a
                    val global = b.c
                    val sessions = b.d
                    val (todayStart, todayEnd) = PayrollCalculator.periodBoundsMillis("today")
                    val (monthStart, monthEnd) = PayrollCalculator.periodBoundsMillis("month")

                    val todaySummary = if (person != null) {
                        PayrollCalculator.summarizePerson(person, sessions, emptyList(), global, todayStart, todayEnd)
                    } else null
                    val monthSummary = if (person != null) {
                        PayrollCalculator.summarizePerson(person, sessions, e.b, global, monthStart, monthEnd)
                    } else null

                    EmployeeUiState(
                        person = person,
                        presence = b.b,
                        globalSettings = global,
                        sessions = sessions,
                        todayMinutes = todaySummary?.totalMinutes ?: 0,
                        monthMinutes = monthSummary?.totalMinutes ?: 0,
                        monthPaySummary = monthSummary,
                        messages = b.e,
                        pendingMandatoryMessages = e.c,
                        health = e.a,
                        wizardCompleted = e.d.wizardCompleted,
                        autostartConfirmed = e.d.autostartConfirmed,
                        currentAppRole = e.d.currentAppRole,
                        otherAppBeatAtMs = runCatching { e.a?.appBeats?.get("palhub")?.toDate()?.time }.getOrNull() ?: e.d.otherAppBeatAtMs,
                        lastCheckResultArabic = e.d.lastCheckResultArabic,
                        lastCheckAtMs = e.d.lastCheckAtMs
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EmployeeUiState())

    val permissionSnapshot: StateFlow<PermissionStatusSnapshot> = combine(
        prefs.stateFlow,
        permissionTick
    ) { local, _ ->
        PermissionHelper.checkAll(context, local.autostartConfirmed)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        PermissionHelper.checkAll(context, false)
    )

    fun refreshPermissions() {
        permissionTick.value++
    }

    fun markAutostartVisited() {
        viewModelScope.launch {
            prefs.setAutostartConfirmed(true)
            permissionTick.value++
        }
    }

    fun runPresenceCheckNow() {
        AttendanceForegroundService.start(context, AttendanceForegroundService.ACTION_CHECK_NOW)
    }

    fun completeWizardAndStartServices() {
        viewModelScope.launch {
            prefs.setWizardCompleted(true)
            val place = repository.observePlaceSettings()
            place.collect { p ->
                if (p != null) {
                    geofenceManager.registerPlaceGeofence(p)
                }
                AttendanceForegroundService.start(context, AttendanceForegroundService.ACTION_CHECK_NOW)
                return@collect
            }
        }
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
