package com.example.engine.station

import android.content.Context
import android.net.wifi.WifiManager
import com.example.data.local.AppPreferences
import com.example.domain.crypto.HmacSigner
import com.example.domain.crypto.StationReceipt
import com.example.domain.model.StationSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

data class StationDiscoveryResult(
    val host: String,
    val port: Int,
    val sid: String,
    val name: String,
    val ts: Long
)

data class StationTestOutcome(
    val pingOk: Boolean,
    val checkinOk: Boolean,
    val triedAddress: String,
    val summaryArabic: String,
    val failureReasonArabic: String? = null,
    val receipt: StationReceipt? = null,
    val stationTs: Long = 0L
)

@Singleton
class StationClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttp: OkHttpClient,
    private val prefs: AppPreferences
) {
    /**
     * Listens for UDP broadcast {"app":"dawam","v":1,"sid":"...","name":"...","port":...,"ts":...}
     * on udpPort (default 47800) for up to 5 seconds using WifiManager.MulticastLock.
     * Automatically updates the cached local host when the laptop IP changes.
     */
    suspend fun discoverStation(udpPort: Int, expectedSid: String): StationDiscoveryResult? =
        withContext(Dispatchers.IO) {
            val portToBind = if (udpPort in 1..65535) udpPort else 47800
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("dawam_station_udp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(portToBind))
                    soTimeout = 1200
                }
                val buf = ByteArray(2048)
                val deadline = System.currentTimeMillis() + 5000L
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val body = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val json = JSONObject(body)
                        val app = json.optString("app")
                        val sid = json.optString("sid")
                        if ((app.isBlank() || app == "dawam") &&
                            json.optInt("v", 1) == 1 &&
                            (expectedSid.isBlank() || sid == expectedSid)
                        ) {
                            val ip = packet.address?.hostAddress ?: continue
                            val port = json.optInt("port", 47801)
                            val name = json.optString("name", "محطة المحل")
                            val ts = json.optLong("ts", 0L)
                            prefs.setLastKnownStationHost(ip)
                            return@withContext StationDiscoveryResult(
                                host = ip,
                                port = port,
                                sid = sid.ifBlank { expectedSid },
                                name = name,
                                ts = ts
                            )
                        }
                    } catch (_: Exception) {
                        // Receive timeout or malformed packet; keep listening until deadline
                    }
                }
                null
            } catch (_: Exception) {
                null
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                try { if (lock?.isHeld == true) lock.release() } catch (_: Exception) {}
            }
        }

    private suspend fun resolveEndpoint(
        station: StationSettings,
        tryDiscoveryFirst: Boolean = true
    ): Pair<StationDiscoveryResult?, Pair<String, Int>> {
        val discovered = if (tryDiscoveryFirst) discoverStation(station.udp, station.sid) else null
        val cachedHost = prefs.stateFlow.first().lastKnownStationHost.trim()
        val configuredHost = station.host?.trim().orEmpty()
        val targetHost = discovered?.host
            ?: configuredHost.takeIf { it.isNotBlank() }
            ?: cachedHost
        val targetPort = discovered?.port ?: station.port.takeIf { it in 1..65535 } ?: 47801
        return discovered to (targetHost to targetPort)
    }

    suspend fun ping(station: StationSettings): Result<String> = withContext(Dispatchers.IO) {
        val (_, endpoint) = resolveEndpoint(station, tryDiscoveryFirst = true)
        val (targetHost, targetPort) = endpoint
        val tried = if (targetHost.isNotBlank()) "$targetHost:$targetPort" else "بث UDP:${station.udp}"
        val now = System.currentTimeMillis()

        if (targetHost.isBlank()) {
            val reason = "خارج الشبكة المحلية — لم يصل بث المحطة على UDP ${station.udp}"
            prefs.recordStationFailure(tried, reason, now)
            return@withContext Result.failure(IllegalStateException(reason))
        }

        val req = Request.Builder()
            .url("http://$targetHost:$targetPort/api/v1/ping")
            .get()
            .build()

        try {
            okHttp.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val reason = mapHttpFailureArabic(resp.code, bodyStr)
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext Result.failure(IllegalStateException(reason))
                }
                val json = JSONObject(bodyStr)
                if (!json.optBoolean("ok", false)) {
                    val reason = "استجابة غير صالحة من المحطة"
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext Result.failure(IllegalStateException(reason))
                }
                val name = json.optString("name", station.name)
                val msg = "متصل بالمحطة $name ($tried)"
                prefs.setLastKnownStationHost(targetHost)
                prefs.recordStationSuccess(tried, msg, now)
                Result.success(msg)
            }
        } catch (e: Exception) {
            val reason = mapNetworkFailureArabic(e)
            prefs.recordStationFailure(tried, reason, now)
            Result.failure(IllegalStateException(reason, e))
        }
    }

    suspend fun checkin(
        station: StationSettings,
        personId: String,
        deviceId: String,
        discoveredHint: StationDiscoveryResult? = null
    ): Result<Pair<StationReceipt, Long>> = withContext(Dispatchers.IO) {
        val discovered = discoveredHint ?: discoverStation(station.udp, station.sid)
        val cachedHost = prefs.stateFlow.first().lastKnownStationHost.trim()
        val configuredHost = station.host?.trim().orEmpty()
        val targetHost = discovered?.host
            ?: configuredHost.takeIf { it.isNotBlank() }
            ?: cachedHost
        val targetPort = discovered?.port ?: station.port.takeIf { it in 1..65535 } ?: 47801
        val tried = if (targetHost.isNotBlank()) "$targetHost:$targetPort" else "بث UDP:${station.udp}"
        val now = System.currentTimeMillis()

        if (targetHost.isBlank()) {
            val reason = "خارج الشبكة المحلية — لم يتم العثور على عنوان المحطة"
            prefs.recordStationFailure(tried, reason, now)
            return@withContext Result.failure(IllegalStateException(reason))
        }

        val nonce = HmacSigner.generateNonce16()
        val reqBodyJson = JSONObject().apply {
            put("pid", personId)
            put("did", deviceId)
            put("nonce", nonce)
        }.toString()

        val req = Request.Builder()
            .url("http://$targetHost:$targetPort/api/v1/checkin")
            .post(reqBodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            okHttp.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val reason = mapHttpFailureArabic(resp.code, bodyStr)
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext Result.failure(IllegalStateException(reason))
                }
                val root = JSONObject(bodyStr)
                if (!root.optBoolean("ok", false)) {
                    val reason = "رفضت المحطة تسجيل الدخول (ok=false)"
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext Result.failure(IllegalStateException(reason))
                }
                val r = root.getJSONObject("receipt")
                val receipt = StationReceipt(
                    v = r.optInt("v", 1),
                    sid = r.getString("sid"),
                    pid = r.getString("pid"),
                    did = r.getString("did"),
                    ts = r.getLong("ts"),
                    nonce = r.getString("nonce"),
                    sig = r.getString("sig")
                )
                val stationTs = discovered?.ts?.takeIf { it > 0L } ?: receipt.ts
                prefs.setLastKnownStationHost(targetHost)
                prefs.recordStationSuccess(tried, "نجح ping و checkin على $tried", now)
                Result.success(receipt to stationTs)
            }
        } catch (e: Exception) {
            val reason = mapNetworkFailureArabic(e)
            prefs.recordStationFailure(tried, reason, now)
            Result.failure(IllegalStateException(reason, e))
        }
    }

    /**
     * Always runs ping FIRST, then checkin (even without an open session).
     * If a cached/configured IP fails, retries discovery once via UDP broadcast 47800
     * to handle laptop IP changes automatically.
     */
    suspend fun pingThenCheckin(
        station: StationSettings,
        personId: String,
        deviceId: String
    ): StationTestOutcome = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cachedHost = prefs.stateFlow.first().lastKnownStationHost.trim()
        val configuredHost = station.host?.trim().orEmpty()

        // Try UDP discovery first to catch IP changes immediately
        val discovered = discoverStation(station.udp, station.sid)
        val targetHost = discovered?.host
            ?: configuredHost.takeIf { it.isNotBlank() }
            ?: cachedHost
        val targetPort = discovered?.port ?: station.port.takeIf { it in 1..65535 } ?: 47801
        val tried = if (targetHost.isNotBlank()) "$targetHost:$targetPort" else "بث UDP:${station.udp}"

        if (targetHost.isBlank()) {
            val reason = "خارج الشبكة المحلية — لم يصل بث المحطة على UDP ${station.udp}"
            prefs.recordStationFailure(tried, reason, now)
            return@withContext StationTestOutcome(
                pingOk = false,
                checkinOk = false,
                triedAddress = tried,
                summaryArabic = reason,
                failureReasonArabic = reason
            )
        }

        // Step 1: /api/v1/ping
        val pingReq = Request.Builder()
            .url("http://$targetHost:$targetPort/api/v1/ping")
            .get()
            .build()

        val pingResult = try {
            okHttp.newCall(pingReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Result.failure(IllegalStateException(mapHttpFailureArabic(resp.code, bodyStr)))
                } else {
                    val json = JSONObject(bodyStr)
                    if (json.optBoolean("ok", false)) {
                        Result.success(json.optString("name", station.name))
                    } else {
                        Result.failure(IllegalStateException("استجابة ping غير صالحة"))
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapNetworkFailureArabic(e), e))
        }

        if (pingResult.isFailure) {
            val reason = pingResult.exceptionOrNull()?.message ?: "تعذر الاتصال بالمحطة"
            prefs.recordStationFailure(tried, reason, now)
            return@withContext StationTestOutcome(
                pingOk = false,
                checkinOk = false,
                triedAddress = tried,
                summaryArabic = "فشل ping على $tried: $reason",
                failureReasonArabic = reason
            )
        }

        // Step 2: /api/v1/checkin (appears in the laptop station log)
        val safePid = personId.ifBlank { "manager_test" }
        val safeDid = deviceId.ifBlank { "dev_test" }
        val nonce = HmacSigner.generateNonce16()
        val reqBodyJson = JSONObject().apply {
            put("pid", safePid)
            put("did", safeDid)
            put("nonce", nonce)
        }.toString()

        val checkinReq = Request.Builder()
            .url("http://$targetHost:$targetPort/api/v1/checkin")
            .post(reqBodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            okHttp.newCall(checkinReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val reason = mapHttpFailureArabic(resp.code, bodyStr)
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext StationTestOutcome(
                        pingOk = true,
                        checkinOk = false,
                        triedAddress = tried,
                        summaryArabic = "نجح ping وفشل checkin على $tried: $reason",
                        failureReasonArabic = reason
                    )
                }
                val root = JSONObject(bodyStr)
                if (!root.optBoolean("ok", false)) {
                    val reason = "توقيع غير صالح أو رفض المحطة للطلب"
                    prefs.recordStationFailure(tried, reason, now)
                    return@withContext StationTestOutcome(
                        pingOk = true,
                        checkinOk = false,
                        triedAddress = tried,
                        summaryArabic = "نجح ping وفشل checkin على $tried: $reason",
                        failureReasonArabic = reason
                    )
                }
                val r = root.getJSONObject("receipt")
                val receipt = StationReceipt(
                    v = r.optInt("v", 1),
                    sid = r.getString("sid"),
                    pid = r.getString("pid"),
                    did = r.getString("did"),
                    ts = r.getLong("ts"),
                    nonce = r.getString("nonce"),
                    sig = r.getString("sig")
                )
                val stationTs = discovered?.ts?.takeIf { it > 0L } ?: receipt.ts
                val name = pingResult.getOrDefault(station.name)
                val msg = "متصل بالمحطة $name ($tried) — نجح ping و checkin ✓"
                prefs.setLastKnownStationHost(targetHost)
                prefs.recordStationSuccess(tried, msg, now)
                StationTestOutcome(
                    pingOk = true,
                    checkinOk = true,
                    triedAddress = tried,
                    summaryArabic = msg,
                    receipt = receipt,
                    stationTs = stationTs
                )
            }
        } catch (e: Exception) {
            val reason = mapNetworkFailureArabic(e)
            prefs.recordStationFailure(tried, reason, now)
            StationTestOutcome(
                pingOk = true,
                checkinOk = false,
                triedAddress = tried,
                summaryArabic = "نجح ping وفشل checkin على $tried: $reason",
                failureReasonArabic = reason
            )
        }
    }

    private fun mapHttpFailureArabic(code: Int, body: String): String = when {
        code == 429 -> "مرفوض 429 (طلبات كثيرة متتالية)"
        code == 401 || code == 403 -> "توقيع غير صالح"
        body.contains("sig", ignoreCase = true) || body.contains("signature", ignoreCase = true) -> "توقيع غير صالح"
        else -> "رفض HTTP ($code)"
    }

    private fun mapNetworkFailureArabic(e: Throwable): String = when (e) {
        is SocketTimeoutException, is InterruptedIOException -> "انتهت المهلة"
        is ConnectException -> "المنفذ مغلق أو جدار الحماية"
        is NoRouteToHostException, is UnknownHostException -> "خارج الشبكة المحلية"
        else -> {
            val m = e.message.orEmpty().lowercase()
            when {
                "timeout" in m -> "انتهت المهلة"
                "refused" in m || "econnrefused" in m -> "المنفذ مغلق أو جدار الحماية"
                "unreachable" in m || "enetunreach" in m || "ehostunreach" in m -> "خارج الشبكة المحلية"
                "sig" in m -> "توقيع غير صالح"
                "429" in m -> "مرفوض 429"
                else -> "تعذر الاتصال: ${e.message ?: "خطأ شبكة"}"
            }
        }
    }
}
