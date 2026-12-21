package com.example

import com.example.domain.crypto.HmacSigner
import com.example.domain.crypto.StationReceipt
import com.example.domain.model.GlobalSettings
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.SessionFlag
import com.example.domain.model.WifiFingerprintEntry
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.domain.signals.ScannedWifi
import com.example.domain.signals.WifiMatcher
import androidx.test.core.app.ApplicationProvider
import com.example.di.AppModule
import com.example.domain.station.StationPairingParser
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DawamCryptoAndLogicTest {

    @Test
    fun `station v1 mandatory HMAC-SHA256 test vector matches`() {
        val secret = "0".repeat(64)
        val sig = HmacSigner.signStationV1(
            secretHex = secret,
            sid = "st-test",
            pid = "emp1",
            did = "dev1",
            ts = 1700000000L,
            nonce = "abcdefgh12"
        )
        assertEquals(
            "8986492821ab1d254e8ecbc7367bfb00e639b6850dd5896989ac1f37610e5ef0",
            sig
        )

        val receipt = StationReceipt(
            v = 1,
            sid = "st-test",
            pid = "emp1",
            did = "dev1",
            ts = 1700000000L,
            nonce = "abcdefgh12",
            sig = sig
        )
        assertTrue(HmacSigner.verifyStationReceipt(secret, receipt))
        assertFalse(HmacSigner.verifyStationReceipt(secret, receipt.copy(nonce = "tampered12")))
    }

    @Test
    fun `nearby token accepts current and previous 2-minute window and rejects invalid`() {
        val secret = "a1".repeat(32)
        val nowMs = 1_700_000_000_000L
        val currentWin = HmacSigner.computeNearbyWindow(nowMs)
        val currentToken = HmacSigner.signNearbyToken(secret, currentWin)
        val prevToken = HmacSigner.signNearbyToken(secret, currentWin - 1L)
        val oldToken = HmacSigner.signNearbyToken(secret, currentWin - 2L)

        assertTrue(HmacSigner.verifyNearbyToken(secret, currentToken, nowMs))
        assertTrue(HmacSigner.verifyNearbyToken(secret, prevToken, nowMs))
        assertFalse(HmacSigner.verifyNearbyToken(secret, oldToken, nowMs))
        assertFalse(HmacSigner.verifyNearbyToken(secret, "deadbeef", nowMs))
    }

    @Test
    fun `station pairing DAWAM1 base64url parses cleanly`() {
        val json = """{"v":1,"sid":"st-main","name":"محطة المحل","secret":"${"ab".repeat(32)}","port":47801,"udp":47800}"""
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))
        val parsed = StationPairingParser.parse("DAWAM1:$b64").getOrThrow()
        assertEquals("st-main", parsed.sid)
        assertEquals("محطة المحل", parsed.name)
        assertEquals(47801, parsed.port)
        assertEquals(47800, parsed.udp)
    }

    @Test
    fun `payroll fixed rate calculates proportional pay and excludes visit and uncounted`() {
        val person = Person(
            id = "emp1",
            name = "أحمد",
            role = "employee",
            payConfig = PayConfig(
                mode = "fixed",
                fixedAmount = 1200.0,
                fixedPeriod = "day",
                expectedHours = 12.0
            )
        )
        val now = System.currentTimeMillis()
        val nineHoursMs = 9L * 3600_000L
        val sessions = listOf(
            WorkSession(
                id = "s1",
                personId = "emp1",
                startAt = Timestamp(Date(now - nineHoursMs)),
                endAt = Timestamp(Date(now)),
                durationMinutes = 540,
                flags = emptyList()
            ),
            WorkSession(
                id = "s2",
                personId = "emp1",
                startAt = Timestamp(Date(now - 30 * 60_000L)),
                endAt = Timestamp(Date(now)),
                durationMinutes = 30,
                flags = listOf(SessionFlag.VISIT)
            ),
            WorkSession(
                id = "s3",
                personId = "emp1",
                startAt = Timestamp(Date(now - 120 * 60_000L)),
                endAt = Timestamp(Date(now)),
                durationMinutes = 120,
                flags = listOf(SessionFlag.UNCOUNTED)
            )
        )
        val summary = PayrollCalculator.summarizePerson(
            person = person,
            sessions = sessions,
            adjustments = emptyList(),
            global = GlobalSettings(),
            rangeStartMillis = now - 24L * 3600_000L,
            rangeEndMillis = now + 60_000L
        )
        assertEquals(540, summary.totalMinutes)
        assertEquals(9.0, summary.totalHours, 0.01)
        assertEquals(100.0, summary.effectiveHourlyRate, 0.01)
        assertEquals(900.0, summary.grossPay, 0.01)
        assertEquals(900.0, summary.netPay, 0.01)
    }

    @Test
    fun `wifi matcher scores high when reference BSSIDs match closely`() {
        val fp = listOf(
            WifiFingerprintEntry("aa:bb:cc:dd:ee:01", "Shop", -55.0),
            WifiFingerprintEntry("aa:bb:cc:dd:ee:02", "Neighbor", -70.0)
        )
        val scan = listOf(
            ScannedWifi("AA:BB:CC:DD:EE:01", "Shop", -58),
            ScannedWifi("aa:bb:cc:dd:ee:02", "Neighbor", -72)
        )
        val score = WifiMatcher.computeMatchScore(scan, fp)
        assertTrue("Expected score >= 0.9, got $score", score >= 0.9)
    }

    @Test
    fun `firebase clients initialize cleanly from google-services json`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = AppModule.provideFirebaseClients(context)
        assertTrue(clients.isConfigured)
        assertFalse(clients.firestore?.app?.options?.projectId.isNullOrBlank())
    }
}
