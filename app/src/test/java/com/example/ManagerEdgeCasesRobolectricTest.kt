package com.example

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.AuditEntry
import com.example.domain.model.DawamMessage
import com.example.domain.model.DeviceHealth
import com.example.domain.model.GlobalSettings
import com.example.domain.model.Person
import com.example.domain.model.Presence
import com.example.domain.model.SessionFlag
import com.example.domain.model.WorkSession
import com.example.ui.manager.ManagerAuditScreen
import com.example.ui.manager.ManagerMessagesContent
import com.example.ui.manager.ManagerMoreHubScreen
import com.example.ui.manager.ManagerNowScreen
import com.example.ui.manager.ManagerReviewContent
import com.example.ui.manager.ManagerSessionsContent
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
class ManagerEdgeCasesRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun extremeState(): ManagerUiState {
        val now = Timestamp(Date())
        val pEmptyId = Person(id = "", name = "", role = "unknown", active = true)
        val pDupId = Person(id = "", name = "مكرر", role = "employee", active = true)
        val pValid = Person(id = "p_1", name = "خالد", role = "employee", active = true)

        val largeSessions = (0 until 500).map { i ->
            WorkSession(
                id = if (i % 50 == 0) "" else "s_$i", // includes empty/duplicate IDs
                personId = if (i % 3 == 0) "" else "p_1",
                startAt = if (i % 10 == 0) null else now,
                endAt = if (i % 2 == 0) null else now,
                durationMinutes = if (i % 7 == 0) 0 else i,
                trust = if (i % 4 == 0) "mystery_trust" else "red",
                source = if (i % 5 == 0) "alien_source" else "auto",
                flags = listOf("unknown_flag", SessionFlag.STALE)
            )
        }

        val edgeMessages = listOf(
            DawamMessage(id = "", personId = "", groupId = "", title = "", body = "بدون معرفات", createdAtServer = null, status = "weird_status"),
            DawamMessage(id = "", personId = "", groupId = "", title = "ثانية", body = "مكررة", createdAtServer = null, status = "sent"),
            DawamMessage(id = "m_1", personId = "missing_person", groupId = "g_dup", title = "عاجلة", body = "اختبار", priority = "urgent", createdAtServer = now, status = "unknown")
        )

        val cards = listOf(
            NowPersonCardData(pEmptyId, Presence("", "UNKNOWN", "", null), largeSessions[0], DeviceHealth("", null), 1, true),
            NowPersonCardData(pDupId, null, null, null, 0, false),
            NowPersonCardData(pValid, Presence("p_1", "IN", "s_1", now), largeSessions[1], DeviceHealth("p_1", now), 1, false)
        )

        return ManagerUiState(
            managerPersonId = "p_1",
            people = listOf(pEmptyId, pDupId, pValid),
            sessions = largeSessions,
            messages = edgeMessages,
            nowCards = cards,
            reviewSessions = largeSessions.take(40),
            overdueMessages = edgeMessages,
            staleSessionIds = setOf("", "s_1"),
            streamErrors = mapOf("sessions" to "هذا الاستعلام يحتاج فهرسًا مركبًا في Firestore https://console.firebase.google.com/index"),
            globalSettings = GlobalSettings(),
            placeSettings = null,
            lastCrashText = "=== Dawam Crash Report ===\njava.lang.RuntimeException: test",
            auditLogs = listOf(
                AuditEntry(id = "", action = "", targetType = "", targetId = "", reason = "بدون بيانات", atServer = null),
                AuditEntry(id = "", action = "stale_close", targetType = "att_sessions", targetId = "s_1", reason = "test", atServer = now)
            )
        )
    }

    @Test
    fun renderEmptyStateOnAllFourScreensAndAlerts() {
        val empty = ManagerUiState()
        composeRule.setContent {
            DawamTheme {
                ManagerNowScreen(empty, onOpenReview = {}, onOpenHealth = {}, onActivateMyPhone = {})
            }
        }
        composeRule.onNodeWithText("لا يوجد أشخاص بعد").assertExists()
        composeRule.onNodeWithText("المحل غير معايَر — لن يعمل اكتشاف الدخول والخروج بدقة").assertExists()
    }

    @Test
    fun renderNowScreenWithExtremeDataAndAlertsCard() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerNowScreen(state, onOpenReview = {}, onOpenHealth = {}, onActivateMyPhone = {})
            }
        }
        composeRule.onNodeWithText("تنبيهات تتطلب الانتباه").assertExists()
    }

    @Test
    fun renderSessionsScreenWith500SessionsAndEdgeValues() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerSessionsContent(state)
            }
        }
        composeRule.onNodeWithText("يدوي فقط").assertExists()
    }

    @Test
    fun renderReviewScreenWithEdgeValuesAndStaleAction() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerReviewContent(state)
            }
        }
        composeRule.onNodeWithText("رسائل متأخرة بلا رد (3)").assertExists()
    }

    @Test
    fun renderMessagesScreenWithEmptyGroupIdsAndMissingPersonIds() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerMessagesContent(state)
            }
        }
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("متابعة الرسائل والردود"))
        composeRule.onNodeWithText("متابعة الرسائل والردود").assertExists()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("عاجلة"))
        composeRule.onNodeWithText("عاجلة").assertExists()
    }

    @Test
    fun renderMoreHubWithLastCrashCardAndAuditWithDuplicateEmptyIds() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerMoreHubScreen(state, onNavigate = {}, onActivateMyPhone = {})
            }
        }
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("آخر عطل"))
        composeRule.onNodeWithText("آخر عطل").assertExists()
    }

    @Test
    fun renderAuditScreenWithExtremeData() {
        val state = extremeState()
        composeRule.setContent {
            DawamTheme {
                ManagerAuditScreen(state)
            }
        }
        composeRule.onNodeWithText("stale_close").assertExists()
    }
}
