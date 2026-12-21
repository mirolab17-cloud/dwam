package com.example.domain.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class StationReceipt(
    val v: Int,
    val sid: String,
    val pid: String,
    val did: String,
    val ts: Long,
    val nonce: String,
    val sig: String
)

object HmacSigner {
    private val random = SecureRandom()
    private const val NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"
    private const val CLAIM_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex string must have even length" }
        return ByteArray(clean.length / 2) { i ->
            val index = i * 2
            clean.substring(index, index + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun hmacSha256Hex(secretHex: String, message: String): String {
        val keyBytes = hexToBytes(secretHex)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val digest = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        return bytesToHex(digest)
    }

    fun signStationV1(
        secretHex: String,
        sid: String,
        pid: String,
        did: String,
        ts: Long,
        nonce: String
    ): String {
        val msg = "v1|$sid|$pid|$did|$ts|$nonce"
        return hmacSha256Hex(secretHex, msg)
    }

    fun verifyStationReceipt(secretHex: String, receipt: StationReceipt): Boolean {
        if (secretHex.isBlank() || receipt.v != 1) return false
        return try {
            val expected = signStationV1(
                secretHex = secretHex,
                sid = receipt.sid,
                pid = receipt.pid,
                did = receipt.did,
                ts = receipt.ts,
                nonce = receipt.nonce
            )
            MessageDigest.isEqual(
                expected.lowercase().toByteArray(Charsets.UTF_8),
                receipt.sig.lowercase().toByteArray(Charsets.UTF_8)
            )
        } catch (_: Exception) {
            false
        }
    }

    fun computeNearbyWindow(epochMillis: Long): Long {
        val epochMinutes = epochMillis / 60_000L
        return epochMinutes / 2L
    }

    fun signNearbyToken(secretHex: String, window: Long): String {
        return hmacSha256Hex(secretHex, window.toString())
    }

    fun verifyNearbyToken(secretHex: String, token: String, epochMillis: Long = System.currentTimeMillis()): Boolean {
        if (secretHex.isBlank() || token.isBlank()) return false
        return try {
            val currentWindow = computeNearbyWindow(epochMillis)
            val expectedCurrent = signNearbyToken(secretHex, currentWindow)
            val expectedPrev = signNearbyToken(secretHex, currentWindow - 1L)
            val tokenBytes = token.lowercase().toByteArray(Charsets.UTF_8)
            MessageDigest.isEqual(expectedCurrent.toByteArray(Charsets.UTF_8), tokenBytes) ||
                MessageDigest.isEqual(expectedPrev.toByteArray(Charsets.UTF_8), tokenBytes)
        } catch (_: Exception) {
            false
        }
    }

    fun generateRandomHex(byteCount: Int = 32): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return bytesToHex(bytes)
    }

    fun generateNonce16(): String {
        return buildString(16) {
            repeat(16) {
                append(NONCE_CHARS[random.nextInt(NONCE_CHARS.length)])
            }
        }
    }

    fun generateClaimCode8(): String {
        return buildString(8) {
            repeat(8) {
                append(CLAIM_CHARS[random.nextInt(CLAIM_CHARS.length)])
            }
        }
    }
}
