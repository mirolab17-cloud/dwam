package com.example.domain.station

import org.json.JSONObject
import java.util.Base64

data class ParsedStationPairing(
    val v: Int,
    val sid: String,
    val name: String,
    val secret: String,
    val port: Int,
    val udp: Int
)

object StationPairingParser {
    private const val PREFIX = "DAWAM1:"

    fun parse(raw: String): Result<ParsedStationPairing> = runCatching {
        val trimmed = raw.trim()
        require(trimmed.startsWith(PREFIX)) { "يجب أن يبدأ نص الربط بـ DAWAM1:" }
        val encoded = trimmed.removePrefix(PREFIX).trim()
        require(encoded.isNotEmpty()) { "بيانات الربط فارغة" }
        val padded = when (encoded.length % 4) {
            2 -> "$encoded=="
            3 -> "$encoded="
            else -> encoded
        }
        val jsonBytes = Base64.getUrlDecoder().decode(padded)
        val json = JSONObject(String(jsonBytes, Charsets.UTF_8))
        val v = json.optInt("v", 1)
        val sid = json.getString("sid").trim()
        val name = json.optString("name", "محطة المحل").trim()
        val secret = json.getString("secret").trim()
        val port = json.optInt("port", 47801)
        val udp = json.optInt("udp", 47800)

        require(sid.isNotEmpty()) { "معرف المحطة مفقود" }
        require(secret.length >= 32) { "سر المحطة غير صالح" }
        require(port in 1..65535 && udp in 1..65535) { "رقم المنفذ غير صالح" }

        ParsedStationPairing(v = v, sid = sid, name = name, secret = secret, port = port, udp = udp)
    }
}
