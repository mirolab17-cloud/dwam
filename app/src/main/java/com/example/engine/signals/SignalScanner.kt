package com.example.engine.signals

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.domain.model.BleEntry
import com.example.domain.signals.ScannedWifi
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

data class BatterySnapshot(
    val level: Int,
    val charging: Boolean
)

@Singleton
class SignalScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val wifiManager: WifiManager? by lazy {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }

    private val fusedLocation by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    /**
     * Returns null if all required Wi-Fi scan permissions are granted, or a clear Arabic reason.
     */
    fun checkWifiScanPermissionArabic(): String? {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            return "صلاحية الموقع الدقيق (ACCESS_FINE_LOCATION) غير ممنوحة — مطلوبة لمسح شبكات Wi-Fi."
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNearbyWifi = ContextCompat.checkSelfPermission(
                context, Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNearbyWifi) {
                return "صلاحية الأجهزة القريبة عبر الواي فاي (NEARBY_WIFI_DEVICES) غير ممنوحة على Android 13+."
            }
        }
        val wm = wifiManager
        if (wm == null) {
            return "تعذر الوصول إلى خدمة الواي فاي على هذا الجهاز."
        }
        return null
    }

    @SuppressLint("MissingPermission")
    suspend fun scanWifiOnce(triggerActiveScan: Boolean = true): List<ScannedWifi> {
        val wm = wifiManager ?: return emptyList()
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return emptyList()

        if (triggerActiveScan) {
            @Suppress("DEPRECATION")
            try { wm.startScan() } catch (_: Exception) {}
            delay(1800)
        }

        return try {
            wm.scanResults
                .filter { !it.BSSID.isNullOrBlank() }
                .map {
                    val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        it.wifiSsid?.toString().orEmpty().trim('"')
                    } else {
                        @Suppress("DEPRECATION")
                        it.SSID.orEmpty()
                    }
                    ScannedWifi(bssid = it.BSSID.lowercase(), ssid = ssid, rssi = it.level)
                }
                .distinctBy { it.bssid }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanBleStationary(durationMs: Long = 3500L): List<BleEntry> {
        val canScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        if (!canScan) return emptyList()

        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner ?: return emptyList()
        val seen = mutableMapOf<String, MutableList<Int>>()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val addr = result.device?.address ?: return
                seen.getOrPut(addr) { mutableListOf() }.add(result.rssi)
            }
        }

        return try {
            scanner.startScan(callback)
            delay(durationMs)
            scanner.stopScan(callback)
            seen.entries
                .map { (id, rssis) -> BleEntry(id = id, avgRssi = rssis.average()) }
                .sortedByDescending { it.avgRssi }
                .take(10)
        } catch (_: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return null
        return try {
            fusedLocation.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await()
                ?: fusedLocation.lastLocation.await()
        } catch (_: Exception) {
            null
        }
    }

    fun isLocationMocked(location: Location?): Boolean {
        val locMock = if (location != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                location.isMock
            } else {
                @Suppress("DEPRECATION")
                location.isFromMockProvider
            }
        } else {
            false
        }
        return locMock || hasMockSpoofingAppInstalled()
    }

    private fun hasMockSpoofingAppInstalled(): Boolean {
        val knownMockPackages = listOf(
            "com.lexa.fakegps",
            "com.incorporateapps.fakegps.fre",
            "com.blogspot.newapphorizons.fakegps",
            "com.fakegps.mock",
            "org.hola.gpslocation",
            "ru.gavrikov.mocklocations"
        )
        val pm = context.packageManager
        return knownMockPackages.any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun getBatterySnapshot(): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return BatterySnapshot(level = pct, charging = charging)
    }
}
