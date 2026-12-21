package com.example.ui.common

import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.TextUtils
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.model.SessionFlag
import com.example.domain.model.TrustLevel
import com.example.domain.payroll.PersonPayrollSummary
import com.example.ui.theme.ManualBadge
import com.example.ui.theme.ManualBadgeBg
import com.example.ui.theme.TempOutBlue
import com.example.ui.theme.TempOutBlueBg
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustGreenBg
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg
import com.example.ui.theme.TrustYellow
import com.example.ui.theme.TrustYellowBg
import com.google.firebase.Timestamp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatDateTimeArabic(ts: Timestamp?): String {
    return runCatching {
        val date = ts?.toDate() ?: return "—"
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("ar")).format(date)
    }.getOrDefault("—")
}

fun formatTimeOnlyArabic(ts: Timestamp?): String {
    return runCatching {
        val date = ts?.toDate() ?: return "—"
        SimpleDateFormat("HH:mm", Locale("ar")).format(date)
    }.getOrDefault("—")
}

fun formatMillisArabic(ms: Long?): String {
    if (ms == null || ms <= 0L) return "—"
    return runCatching {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("ar")).format(Date(ms))
    }.getOrDefault("—")
}

fun presenceLabelArabic(state: String): String = when (state) {
    "IN" -> "داخل المحل"
    "TEMP_OUT" -> "خروج مؤقت"
    else -> "خارج المحل"
}

fun trustLabelArabic(trust: String): String = when (trust) {
    TrustLevel.GREEN -> "موثوق"
    TrustLevel.YELLOW -> "بلا شاهد"
    TrustLevel.RED -> "للمراجعة"
    else -> trust.ifBlank { "غير معروف" }
}

fun flagLabelArabic(flag: String): String = when (flag) {
    SessionFlag.VISIT -> "زيارة قصيرة"
    SessionFlag.STATIC_CHARGING -> "ساكن على الشاحن"
    SessionFlag.MOCK_LOCATION -> "تزييف موقع"
    SessionFlag.TIME_SKEW -> "انحراف ساعة"
    SessionFlag.GAP -> "فجوة إشارة"
    SessionFlag.STATION_INVALID -> "إيصال محطة غير صالح"
    SessionFlag.UNCOUNTED -> "غير محتسبة"
    SessionFlag.STALE -> "جلسة عالقة"
    else -> flag.ifBlank { "وسم" }
}

@Composable
fun PresenceBadge(state: String) {
    val (bg, fg) = when (state) {
        "IN" -> TrustGreenBg to TrustGreen
        "TEMP_OUT" -> TempOutBlueBg to TempOutBlue
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = MaterialTheme.shapes.small) {
        Text(
            text = presenceLabelArabic(state),
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun TrustBadge(trust: String) {
    val (bg, fg) = when (trust) {
        TrustLevel.GREEN -> TrustGreenBg to TrustGreen
        TrustLevel.YELLOW -> TrustYellowBg to TrustYellow
        TrustLevel.RED -> TrustRedBg to TrustRed
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = MaterialTheme.shapes.small) {
        Text(
            text = trustLabelArabic(trust),
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ManualBadgeChip() {
    Surface(color = ManualBadgeBg, shape = MaterialTheme.shapes.small) {
        Text(
            text = "يدوي",
            color = ManualBadge,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun SmallTagChip(text: String, bg: Color = MaterialTheme.colorScheme.surfaceVariant, fg: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(color = bg, shape = MaterialTheme.shapes.small) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun EmptyStateCard(title: String, subtitle: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StreamErrorBannerCard(
    streamErrors: Map<String, String>,
    keys: Set<String> = emptySet(),
    modifier: Modifier = Modifier
) {
    val relevant = remember(streamErrors, keys) {
        if (keys.isEmpty()) streamErrors else streamErrors.filterKeys { it in keys }
    }
    if (relevant.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    Surface(
        color = TrustRedBg,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            relevant.entries.forEach { (streamKey, message) ->
                val url = remember(message) {
                    Regex("https://\\S+").find(message)?.value
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "تعذر تحميل ($streamKey): $message",
                        color = TrustRed,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (!url.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                try {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("firestore_index_url", url))
                                    Toast.makeText(context, "تم نسخ رابط الفهرس", Toast.LENGTH_SHORT).show()
                                } catch (_: Exception) {
                                    Toast.makeText(context, "تعذر نسخ الرابط", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Text("نسخ رابط الفهرس", color = TrustRed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReasonPromptDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("السبب إجباري ويُحفظ في سجل التدقيق:", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        err = false
                    },
                    label = { Text("سبب الإجراء") },
                    isError = err,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audit_reason_input")
                )
                if (err) {
                    Text("يرجى كتابة السبب قبل المتابعة", color = TrustRed, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reason.isBlank()) err = true else onConfirm(reason.trim())
                },
                modifier = Modifier.testTag("confirm_reason_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

object PayrollExportHelper {
    fun shareCsv(context: Context, summaries: List<PersonPayrollSummary>, currency: String, periodLabel: String) {
        val sb = StringBuilder()
        // UTF-8 BOM for Excel Arabic compatibility
        sb.append('\uFEFF')
        sb.append("الاسم,الدور,الأيام,الساعات,المتوسط اليومي,المستحق ($currency),السلف,الخصومات,المكافآت,الصافي ($currency)\n")
        for (s in summaries) {
            val roleAr = if (s.person.role == "manager") "مدير" else "موظف"
            sb.append(
                "\"${s.person.name}\",$roleAr,${s.attendanceDays},${s.totalHours},${s.avgDailyHours}," +
                    "${if (s.hasPayConfig) s.grossPay else 0.0},${s.advances},${s.deductions},${s.bonuses},${if (s.hasPayConfig) s.netPay else 0.0}\n"
            )
        }
        try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "dawam_payroll_${System.currentTimeMillis()}.csv")
            file.writeText(sb.toString(), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "كشف رواتب دوام - $periodLabel")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "مشاركة كشف الرواتب CSV")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (_: Exception) {
            Toast.makeText(context, "تعذر مشاركة ملف CSV على هذا الجهاز", Toast.LENGTH_SHORT).show()
        }
    }

    fun printPdf(context: Context, summaries: List<PersonPayrollSummary>, currency: String, periodLabel: String) {
        val safePeriod = TextUtils.htmlEncode(periodLabel)
        val safeCurrency = TextUtils.htmlEncode(currency)
        val rows = summaries.joinToString("") { s ->
            val roleAr = if (s.person.role == "manager") "مدير" else "موظف"
            val safeName = TextUtils.htmlEncode(s.person.name)
            """
            <tr>
              <td>$safeName</td>
              <td>$roleAr</td>
              <td>${s.attendanceDays}</td>
              <td>${s.totalHours}</td>
              <td>${if (s.hasPayConfig) "${s.grossPay} $safeCurrency" else "—"}</td>
              <td>${s.advances}</td>
              <td>${s.deductions}</td>
              <td>${s.bonuses}</td>
              <td><b>${if (s.hasPayConfig) "${s.netPay} $safeCurrency" else "—"}</b></td>
            </tr>
            """.trimIndent()
        }
        val html = """
            <!DOCTYPE html>
            <html dir="rtl" lang="ar">
            <head>
              <meta charset="utf-8" />
              <style>
                body { font-family: sans-serif; padding: 20px; }
                h2 { color: #0B6E5C; }
                table { width: 100%; border-collapse: collapse; margin-top: 16px; }
                th, td { border: 1px solid #ccc; padding: 8px; text-align: center; font-size: 13px; }
                th { background: #E7EFEC; }
              </style>
            </head>
            <body>
              <h2>تقرير دوام والرواتب — $safePeriod</h2>
              <table>
                <tr>
                  <th>الاسم</th><th>الدور</th><th>الأيام</th><th>الساعات</th>
                  <th>المستحق</th><th>السلف</th><th>الخصومات</th><th>المكافآت</th><th>الصافي</th>
                </tr>
                $rows
              </table>
            </body>
            </html>
        """.trimIndent()

        try {
            val webView = WebView(context)
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    try {
                        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                        val adapter = webView.createPrintDocumentAdapter("Dawam_Payroll")
                        printManager?.print("Dawam_Payroll", adapter, PrintAttributes.Builder().build())
                    } catch (_: Exception) {
                        Toast.makeText(context, "تعذر فتح خدمة الطباعة", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        } catch (_: Exception) {
            Toast.makeText(context, "تعذر تجهيز تقرير PDF على هذا الجهاز", Toast.LENGTH_SHORT).show()
        }
    }
}
