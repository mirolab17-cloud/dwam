package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.model.Adjustment
import com.example.domain.model.AuditEntry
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
import com.example.domain.model.WorkSession
import com.example.ui.manager.ManagerAuditScreen
import com.example.ui.manager.ManagerFleetHealthScreen
import com.example.ui.manager.ManagerMoreHubScreen
import com.example.ui.manager.ManagerNowScreen
import com.example.ui.manager.ManagerUiState
import com.example.ui.manager.NowPersonCardData
import com.example.ui.theme.DawamTheme
import com.google.firebase.Timestamp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManagerScreensSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState(): ManagerUiState {
        val now = Timestamp(Date())
        val p1 = Person(
            id = "p_1",
            name = "أحمد محمد",
            role = "employee",
            active = true,
            payConfig = PayConfig(mode = "hourly", hourlyRate = 25.0)
        )
        val s1 = WorkSession(
            id = "s_1",
            personId = "p_1",
            startAt = now,
            endAt = null,
            durationMinutes = 30,
            trust = TrustLevel.RED,
            source = "auto",
            flags = listOf(SessionFlag.STATIC_CHARGING)
        )
        val pres = Presence(personId = "p_1", state = "IN", openSessionId = "s_1", lastSignalAt = now)
        val health = DeviceHealth(
            personId = "p_1",
            lastHeartbeat = now,
            batteryLevel = 80,
            charging = true,
            appVersion = "1.0",
            deviceModel = "Test Phone"
        )
        return ManagerUiState(
            managerPersonId = "",
            people = listOf(p1),
            devices = listOf(LinkedDevice(uid = "u_1", personId = "p_1", app = "dawam", deviceId = "dev-1234567890", claimedAt = now)),
            pairingCodes = listOf(PairingCode(code = "ABCD1234", personId = "p_1", expiresAt = Timestamp(Date(System.currentTimeMillis() + 3600_000L)))),
            presences = listOf(pres),
            sessions = listOf(s1),
            healthList = listOf(health),
            adjustments = listOf(Adjustment(id = "a_1", personId = "p_1", type = "advance", amount = 100.0, date = now, note = "سلفة")),
            auditLogs = listOf(AuditEntry(id = "au_1", actorUid = "admin", action = "edit_session", targetType = "att_sessions", targetId = "s_1", reason = "test", atServer = now)),
            messages = listOf(DawamMessage(id = "m_1", personId = "p_1", groupId = "g_1", title = "تذكير", body = "رسالة", createdAtServer = now, status = "sent")),
            messageTemplates = listOf(MessageTemplate("قالب", "نص", listOf("تم"))),
            globalSettings = GlobalSettings(),
            placeSettings = PlaceSettings(lat = 31.5, lng = 34.5, radiusMeters = 60),
            stationSettings = StationSettings(sid = "st1", name = "المحطة", port = 47801, udp = 47800),
            nowCards = listOf(NowPersonCardData(p1, pres, s1, health, 1, false)),
            reviewSessions = listOf(s1),
            overdueMessages = emptyList()
        )
    }

    @Test
    fun renderNowAndMoreAndHealthAndAudit() {
        val st = sampleState()
        composeRule.setContent {
            DawamTheme {
                ManagerNowScreen(st, onOpenReview = {}, onOpenHealth = {}, onActivateMyPhone = {})
            }
        }
        composeRule.onNodeWithText("أحمد محمد").assertExists()
    }

    @Test
    fun renderMoreHub() {
        val st = sampleState()
        composeRule.setContent {
            DawamTheme {
                ManagerMoreHubScreen(st, onNavigate = {}, onActivateMyPhone = {})
            }
        }
        composeRule.onNodeWithText("الأشخاص والأكواد والرواتب الأساسية").performClick()
    }

    @Test
    fun renderFleetHealthAndAudit() {
        val st = sampleState()
        composeRule.setContent {
            DawamTheme {
                ManagerFleetHealthScreen(st)
            }
        }
        composeRule.onNodeWithText("أحمد محمد").assertExists()
    }

    @Test
    fun renderAudit() {
        val st = sampleState()
        composeRule.setContent {
            DawamTheme {
                ManagerAuditScreen(st)
            }
        }
        composeRule.onNodeWithText("edit_session").assertExists()
    }
}
