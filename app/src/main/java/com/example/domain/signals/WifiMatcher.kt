package com.example.domain.signals

import com.example.domain.model.WifiFingerprintEntry
import kotlin.math.abs

data class ScannedWifi(
    val bssid: String,
    val ssid: String,
    val rssi: Int
)

data class WifiMatchedItem(
    val entry: WifiFingerprintEntry,
    val seenRssi: Int
)

data class WifiMatchResult(
    val matched: Boolean,
    val mode: String, // "any" | "weighted"
    val matchCount: Int,
    val minMatches: Int,
    val score: Double,
    val matchedItems: List<WifiMatchedItem>
)

object WifiMatcher {

    const val MIN_RSSI_DBM = -88
    const val MODE_ANY = "any"
    const val MODE_WEIGHTED = "weighted"

    /**
     * Computes a weighted similarity score in [0.0, 1.0] between scanned BSSIDs and saved fingerprint.
     * Kept for backward compatibility with legacy fingerprints (wifiMatchMode == "weighted").
     */
    fun computeMatchScore(
        scanned: List<ScannedWifi>,
        fingerprint: List<WifiFingerprintEntry>
    ): Double {
        if (fingerprint.isEmpty() || scanned.isEmpty()) return 0.0
        val scannedByBssid = scanned
            .filter { it.bssid.isNotBlank() }
            .associateBy { it.bssid.lowercase() }
        var totalWeight = 0.0
        var matchedWeight = 0.0

        for (ref in fingerprint) {
            val weight = (100.0 + ref.avgRssi).coerceIn(10.0, 70.0)
            totalWeight += weight
            val hit = findBestMatch(ref, scanned, scannedByBssid)
            if (hit != null) {
                val rssiDiff = abs(hit.rssi - ref.avgRssi)
                val quality = when {
                    rssiDiff <= 15.0 -> 1.0
                    rssiDiff <= 25.0 -> 0.8
                    rssiDiff <= 35.0 -> 0.5
                    else -> 0.25
                }
                matchedWeight += weight * quality
            }
        }
        return if (totalWeight <= 0.0) 0.0 else (matchedWeight / totalWeight).coerceIn(0.0, 1.0)
    }

    /**
     * Evaluates whether [scanned] confirms "in store" against [fingerprint].
     * - In "any" mode (default for newly calibrated fingerprints): matched if at least
     *   [minMatches] (clamped 1..3) entries are visible with RSSI > -88 dBm.
     *   Entries with `matchBySsid == true` OR blank BSSID are matched by SSID (case-insensitive).
     * - In "weighted" mode (legacy compatibility): uses [computeMatchScore] >= [weightedThreshold].
     */
    fun evaluateMatch(
        scanned: List<ScannedWifi>,
        fingerprint: List<WifiFingerprintEntry>,
        wifiMatchMode: String = MODE_ANY,
        minMatches: Int = 1,
        weightedThreshold: Double = 0.5
    ): WifiMatchResult {
        val safeMin = minMatches.coerceIn(1, 3)
        val normalizedMode = if (wifiMatchMode.equals(MODE_WEIGHTED, ignoreCase = true)) {
            MODE_WEIGHTED
        } else {
            MODE_ANY
        }

        if (fingerprint.isEmpty() || scanned.isEmpty()) {
            return WifiMatchResult(
                matched = false,
                mode = normalizedMode,
                matchCount = 0,
                minMatches = safeMin,
                score = 0.0,
                matchedItems = emptyList()
            )
        }

        val scannedByBssid = scanned
            .filter { it.bssid.isNotBlank() }
            .associateBy { it.bssid.lowercase() }

        val score = computeMatchScore(scanned, fingerprint)

        val matchedItems = fingerprint.mapNotNull { entry ->
            val hit = findBestMatch(entry, scanned, scannedByBssid) ?: return@mapNotNull null
            if (normalizedMode == MODE_ANY) {
                if (hit.rssi > MIN_RSSI_DBM) WifiMatchedItem(entry, hit.rssi) else null
            } else {
                WifiMatchedItem(entry, hit.rssi)
            }
        }

        val isMatched = if (normalizedMode == MODE_WEIGHTED) {
            score >= weightedThreshold
        } else {
            matchedItems.size >= safeMin
        }

        return WifiMatchResult(
            matched = isMatched,
            mode = normalizedMode,
            matchCount = matchedItems.size,
            minMatches = safeMin,
            score = score,
            matchedItems = matchedItems
        )
    }

    private fun findBestMatch(
        entry: WifiFingerprintEntry,
        scanned: List<ScannedWifi>,
        scannedByBssid: Map<String, ScannedWifi>
    ): ScannedWifi? {
        val useSsidOnly = entry.matchBySsid || entry.bssid.isBlank()
        return if (useSsidOnly) {
            val targetSsid = entry.ssid.trim()
            if (targetSsid.isBlank()) return null
            scanned
                .filter { it.ssid.trim().equals(targetSsid, ignoreCase = true) }
                .maxByOrNull { it.rssi }
        } else {
            scannedByBssid[entry.bssid.lowercase()]
        }
    }
}
