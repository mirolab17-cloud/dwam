package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogger {
    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val TAG = "DawamCrashLogger"

    @Volatile
    var currentScreen: String = "startup"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                saveCrashReport(appContext, thread, throwable)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist crash report", e)
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun saveCrashReport(context: Context, thread: Thread, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val timestamp = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        } catch (_: Exception) {
            System.currentTimeMillis().toString()
        }
        val report = buildString {
            appendLine("=== Dawam Crash Report ===")
            appendLine("Time: $timestamp")
            appendLine("Screen: $currentScreen")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
            appendLine()
            append(sw.toString())
        }
        val file = crashFile(context)
        file.parentFile?.mkdirs()
        file.writeText(report, Charsets.UTF_8)
        Log.e(TAG, "Saved crash report to ${file.absolutePath}:\n$report")
    }

    fun readLastCrash(context: Context): String? {
        return try {
            val file = crashFile(context)
            if (file.exists() && file.length() > 0L) {
                file.readText(Charsets.UTF_8)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read crash report", e)
            null
        }
    }

    fun clearLastCrash(context: Context): Boolean {
        return try {
            val file = crashFile(context)
            if (file.exists()) file.delete() else true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear crash report", e)
            false
        }
    }

    fun copyToClipboard(context: Context, report: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("dawam_crash", report))
                Toast.makeText(context, "تم نسخ تقرير العطل", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "تعذر النسخ إلى الحافظة", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(context, "تعذر النسخ إلى الحافظة", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareCrash(context: Context, report: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "تقرير آخر عطل - دوام")
                putExtra(Intent.EXTRA_TEXT, report)
            }
            val chooser = Intent.createChooser(intent, "مشاركة تقرير العطل")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (_: Exception) {
            Toast.makeText(context, "تعذر فتح قائمة المشاركة", Toast.LENGTH_SHORT).show()
        }
    }

    private fun crashFile(context: Context): File =
        File(context.filesDir, CRASH_FILE_NAME)
}
