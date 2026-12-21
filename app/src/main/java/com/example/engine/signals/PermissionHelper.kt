package com.example.engine.signals

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionStatusSnapshot(
    val fineLocation: Boolean,
    val backgroundLocation: Boolean,
    val nearbyDevices: Boolean,
    val activityRecognition: Boolean,
    val notifications: Boolean,
    val overlay: Boolean,
    val fullScreenIntent: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val autostartConfirmed: Boolean
) {
    val allMandatoryGranted: Boolean
        get() = fineLocation && backgroundLocation && nearbyDevices && activityRecognition &&
            notifications && overlay && fullScreenIntent && batteryOptimizationIgnored && autostartConfirmed

    fun toPermissionsMap(): Map<String, Boolean> = mapOf(
        "fineLocation" to fineLocation,
        "backgroundLocation" to backgroundLocation,
        "nearbyDevices" to nearbyDevices,
        "activityRecognition" to activityRecognition,
        "notifications" to notifications,
        "overlay" to overlay,
        "fullScreenIntent" to fullScreenIntent,
        "batteryOptimizationIgnored" to batteryOptimizationIgnored,
        "autostartConfirmed" to autostartConfirmed
    )
}

object PermissionHelper {

    fun checkAll(context: Context, autostartConfirmed: Boolean): PermissionStatusSnapshot {
        val fine = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val bg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            fine
        }

        val nearby = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                isGranted(context, Manifest.permission.BLUETOOTH_SCAN) &&
                    isGranted(context, Manifest.permission.BLUETOOTH_ADVERTISE) &&
                    isGranted(context, Manifest.permission.BLUETOOTH_CONNECT) &&
                    isGranted(context, Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                isGranted(context, Manifest.permission.BLUETOOTH_SCAN) &&
                    isGranted(context, Manifest.permission.BLUETOOTH_ADVERTISE) &&
                    isGranted(context, Manifest.permission.BLUETOOTH_CONNECT)
            }
            else -> fine
        }

        val activity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isGranted(context, Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            true
        }

        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }

        val overlay = Settings.canDrawOverlays(context)

        val fullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.canUseFullScreenIntent() ?: false
        } else {
            true
        }

        val pm = context.getSystemService(PowerManager::class.java)
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        return PermissionStatusSnapshot(
            fineLocation = fine,
            backgroundLocation = bg,
            nearbyDevices = nearby,
            activityRecognition = activity,
            notifications = notifications,
            overlay = overlay,
            fullScreenIntent = fullScreen,
            batteryOptimizationIgnored = batteryIgnored,
            autostartConfirmed = autostartConfirmed
        )
    }

    private fun isGranted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            safeStart(context, intent)
        } else {
            openAppDetails(context)
        }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    fun openManufacturerAutostart(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")),
            Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
            Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")),
            Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")),
            Intent().setComponent(ComponentName("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity"))
        )
        for (candidate in candidates) {
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                if (context.packageManager.resolveActivity(candidate, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                    context.startActivity(candidate)
                    return true
                }
            } catch (_: Exception) {
                // Continue trying other OEM intents or fall back to app details
            }
        }
        openAppDetails(context)
        return false
    }

    fun openAppDetails(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        safeStart(context, intent)
    }

    private fun safeStart(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }
}
