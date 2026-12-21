package com.example

import com.example.domain.model.WifiFingerprintEntry
import com.example.domain.signals.ScannedWifi
import com.example.domain.signals.WifiMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiMatcherTest {

    private val fp1 = WifiFingerprintEntry(bssid = "aa:bb:cc:dd:ee:01", ssid = "ShopMain", avgRssi = -55.0)
    private val fp2 = WifiFingerprintEntry(bssid = "aa:bb:cc:dd:ee:02", ssid = "NeighborWifi", avgRssi = -68.0)

    @Test
    fun anyModeMatchesWithOneVisibleNetworkAboveThreshold() {
        val scanned = listOf(ScannedWifi(bssid = "AA:BB:CC:DD:EE:01", ssid = "ShopMain", rssi = -72))
        val res = WifiMatcher.evaluateMatch(
            scanned = scanned,
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 1
        )
        assertTrue(res.matched)
        assertEquals(1, res.matchCount)
        assertEquals(WifiMatcher.MODE_ANY, res.mode)
    }

    @Test
    fun anyModeRejectsWhenNoNetworkVisibleOrTooWeak() {
        val noMatch = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("ff:ff:ff:ff:ff:ff", "Other", -45)),
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 1
        )
        assertFalse(noMatch.matched)
        assertEquals(0, noMatch.matchCount)

        val boundaryWeak = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("aa:bb:cc:dd:ee:01", "ShopMain", -88)),
            fingerprint = listOf(fp1),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 1
        )
        assertFalse(boundaryWeak.matched)

        val justAboveBoundary = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("aa:bb:cc:dd:ee:01", "ShopMain", -87)),
            fingerprint = listOf(fp1),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 1
        )
        assertTrue(justAboveBoundary.matched)
    }

    @Test
    fun matchBySsidAndBlankBssidMatchCaseInsensitively() {
        val bySsidEntry = WifiFingerprintEntry(
            bssid = "11:22:33:44:55:66",
            ssid = "ShopMesh",
            avgRssi = -65.0,
            matchBySsid = true
        )
        val blankBssidEntry = WifiFingerprintEntry(
            bssid = "",
            ssid = "ManualNet",
            avgRssi = -70.0,
            matchBySsid = false,
            manual = true
        )
        val scanned = listOf(
            ScannedWifi("99:99:99:99:99:99", "shopmesh", -70),
            ScannedWifi("88:88:88:88:88:88", "MANUALNET", -75)
        )
        val res = WifiMatcher.evaluateMatch(scanned, listOf(bySsidEntry, blankBssidEntry), WifiMatcher.MODE_ANY, minMatches = 2)
        assertTrue(res.matched)
        assertEquals(2, res.matchCount)
    }

    @Test
    fun anyModeRespectsMinMatchesTwo() {
        val oneVisible = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("aa:bb:cc:dd:ee:01", "ShopMain", -60)),
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 2
        )
        assertFalse(oneVisible.matched)
        assertEquals(1, oneVisible.matchCount)

        val twoVisible = WifiMatcher.evaluateMatch(
            scanned = listOf(
                ScannedWifi("aa:bb:cc:dd:ee:01", "ShopMain", -60),
                ScannedWifi("aa:bb:cc:dd:ee:02", "NeighborWifi", -75)
            ),
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_ANY,
            minMatches = 2
        )
        assertTrue(twoVisible.matched)
        assertEquals(2, twoVisible.matchCount)
    }

    @Test
    fun legacyWeightedModeCompatibility() {
        // Strong fp1 matches, weaker fp2 missing -> weighted score > 0.5
        val res = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("aa:bb:cc:dd:ee:01", "ShopMain", -55)),
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_WEIGHTED,
            weightedThreshold = 0.5
        )
        assertEquals(WifiMatcher.MODE_WEIGHTED, res.mode)
        assertTrue(res.score > 0.5)
        assertTrue(res.matched)

        // Only weak fp2 matches -> weighted score < 0.5
        val resWeak = WifiMatcher.evaluateMatch(
            scanned = listOf(ScannedWifi("aa:bb:cc:dd:ee:02", "NeighborWifi", -68)),
            fingerprint = listOf(fp1, fp2),
            wifiMatchMode = WifiMatcher.MODE_WEIGHTED,
            weightedThreshold = 0.5
        )
        assertFalse(resWeak.matched)
    }
}
