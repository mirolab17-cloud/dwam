package com.example.ui.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.HistoryEdu
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhonelinkErase
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.attendance.CoexistenceLogic
import com.example.domain.model.GlobalSettings
import com.example.domain.model.LinkedDevice
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.PersonOverrides
import com.example.domain.payroll.PayrollCalculator
import com.example.ui.common.EmptyStateCard
import com.example.ui.common.PayrollExportHelper
import com.example.ui.common.ReasonPromptDialog
import com.example.ui.common.SmallTagChip
import com.example.ui.common.StreamErrorBannerCard
import com.example.ui.common.formatDateTimeArabic
import com.example.ui.common.formatMillisArabic
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustGreenBg
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg
import com.example.util.CrashLogger
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.util.Locale

@Composable
fun ManagerMoreHubScreen(
    state: ManagerUiState,
    onNavigate: (String) -> Unit,
    onActivateMyPhone: (String) -> Unit,
    onClearLastCrash: () -> Unit = {}
) {
    val context = LocalContext.current
    var showActivateDialog by remember { mutableStateOf(false) }

    val items = listOf(
        Triple("الأشخاص والأكواد والرواتب الأساسية", ManagerRoutes.PEOPLE, Icons.Default.People),
        Triple("الحسابات والرواتب وتصدير التقارير", ManagerRoutes.PAYROLL, Icons.Default.Assessment),
        Triple("صحة الجوالات والصلاحيات", ManagerRoutes.FLEET_HEALTH, Icons.Default.HealthAndSafety),
        Triple("إعدادات الدوام والتقريب", ManagerRoutes.SETTINGS, Icons.Default.Settings),
        Triple("معايرة المحل وربط المحطة", ManagerRoutes.PLACE_STATION, Icons.Default.Store),
        Triple("سجل التدقيق", ManagerRoutes.AUDIT, Icons.Default.HistoryEdu)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.managerPersonId.isBlank()) {
            item {
                Button(
                    onClick = { showActivateDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("تفعيل الحضور على هذا الجوال (جوال المدير)")
                }
            }
        }
        itemsIndexed(items, key = { index, item -> "${item.second}_$index" }) { _, (title, route, icon) ->
            HubNavCard(title = title, icon = icon, onClick = { onNavigate(route) })
        }

        // Last Crash Diagnostic Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("last_crash_card"),
                colors = CardDefaults.cardColors(
                    containerColor = if (!state.lastCrashText.isNullOrBlank()) {
                        TrustRedBg.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.BugReport,
                            contentDescription = null,
                            tint = if (!state.lastCrashText.isNullOrBlank()) TrustRed else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "آخر عطل",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    val crashText = state.lastCrashText
                    if (crashText.isNullOrBlank()) {
                        Text(
                            "لا توجد أعطال مسجلة.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = crashText,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .fillMaxWidth()
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { CrashLogger.copyToClipboard(context, crashText) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("نسخ")
                            }
                            OutlinedButton(
                                onClick = { CrashLogger.shareCrash(context, crashText) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("مشاركة")
                            }
                            OutlinedButton(
                                onClick = onClearLastCrash,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = TrustRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("مسح", color = TrustRed)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showActivateDialog) {
        var mgrName by remember { mutableStateOf("المدير") }
        AlertDialog(
            onDismissRequest = { showActivateDialog = false },
            title = { Text("تفعيل الحضور على هذا الجوال") },
            text = {
                OutlinedTextField(
                    value = mgrName,
                    onValueChange = { mgrName = it },
                    label = { Text("الاسم") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onActivateMyPhone(mgrName)
                    showActivateDialog = false
                }) { Text("تفعيل") }
            },
            dismissButton = { TextButton(onClick = { showActivateDialog = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun HubNavCard(title: String, icon: ImageVector, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun ManagerPeopleScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var editingPerson by remember { mutableStateOf<Person?>(null) }
    var unlinkTarget by remember { mutableStateOf<LinkedDevice?>(null) }
    var pairingTarget by remember { mutableStateOf<Person?>(null) }
    var latestCode by remember { mutableStateOf<Triple<String, String, Int>?>(null) }
    val nowMs = System.currentTimeMillis()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Button(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_person_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("إضافة موظف أو مدير")
            }
        }

        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("people", "devices", "pairingCodes")
                )
            }
        }

        itemsIndexed(state.people, key = { index, item -> "${item.id}_$index" }) { _, p ->
            val personDevices = state.devices.filter { it.personId == p.id }
            val activeCodes = state.pairingCodes.filter {
                val expMs = runCatching { it.expiresAt?.toDate()?.time }.getOrNull()
                it.personId == p.id && (expMs == null || expMs > nowMs)
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = (if (p.role == "manager") "مدير" else "موظف") +
                                    " • " + (if (p.active) "نشط" else "معطّل") +
                                    " • " + (if (personDevices.isNotEmpty()) "${personDevices.size} جهاز مرتبط" else "غير مرتبط"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { editingPerson = p }) {
                            Icon(Icons.Default.Edit, contentDescription = "تعديل")
                        }
                    }

                    OutlinedButton(
                        onClick = { pairingTarget = p },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("توليد كود ربط")
                    }

                    // Active pairing codes with revoke button
                    activeCodes.forEach { pc ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "كود ربط نشط: ${pc.code}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "ينتهي: ${formatDateTimeArabic(pc.expiresAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { viewModel.revokePairingCode(pc.code) }) {
                                Text("إلغاء الكود", color = TrustRed)
                            }
                        }
                    }

                    // Linked devices list (multi-device support)
                    if (personDevices.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            "الأجهزة المرتبطة:",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        personDevices.forEach { dev ->
                            val appLabel = when (dev.app.lowercase()) {
                                CoexistenceLogic.APP_DAWAM -> "دوام"
                                CoexistenceLogic.APP_PALHUB -> "PalHub"
                                else -> dev.app.ifBlank { "تطبيق" }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "$appLabel • ${dev.deviceId.take(10)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        "رُبط في: ${formatDateTimeArabic(dev.claimedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { unlinkTarget = dev }) {
                                    Icon(
                                        Icons.Default.PhonelinkErase,
                                        contentDescription = null,
                                        tint = TrustRed,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.size(4.dp))
                                    Text("فصل", color = TrustRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pairingTarget?.let { p ->
        var ttlHours by remember(p.id) { mutableStateOf(2) }
        AlertDialog(
            onDismissRequest = { pairingTarget = null },
            title = { Text("توليد كود ربط لـ ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("اختر مدة صلاحية الكود (يمكن استخدامه لربط أكثر من تطبيق على نفس الجوال):")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(1 to "ساعة", 2 to "ساعتان", 24 to "24 ساعة").forEachIndexed { idx, (h, label) ->
                            SegmentedButton(
                                selected = ttlHours == h,
                                onClick = { ttlHours = h },
                                shape = SegmentedButtonDefaults.itemShape(idx, 3)
                            ) { Text(label) }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val chosenTtl = ttlHours
                    pairingTarget = null
                    viewModel.generatePairingCode(p.id, chosenTtl) { code ->
                        latestCode = Triple(p.name, code, chosenTtl)
                    }
                }) { Text("توليد") }
            },
            dismissButton = { TextButton(onClick = { pairingTarget = null }) { Text("إلغاء") } }
        )
    }

    latestCode?.let { (name, code, ttlHours) ->
        val ttlText = when (ttlHours) {
            1 -> "ساعة واحدة"
            2 -> "ساعتين"
            else -> "$ttlHours ساعة"
        }
        AlertDialog(
            onDismissRequest = { latestCode = null },
            title = { Text("كود ربط $name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("صالح لمدة $ttlText:")
                    Text(code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("dawam_code", code))
                        Toast.makeText(context, "تم نسخ الكود", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "تعذر النسخ إلى الحافظة", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("نسخ")
                }
            },
            dismissButton = { TextButton(onClick = { latestCode = null }) { Text("إغلاق") } }
        )
    }

    if (showAddDialog) {
        PersonEditorDialog(
            existing = null,
            onDismiss = { showAddDialog = false },
            onSave = { name, role, _, payConfig ->
                viewModel.createPerson(name, role, payConfig)
                showAddDialog = false
            }
        )
    }

    editingPerson?.let { person ->
        PersonEditorDialog(
            existing = person,
            onDismiss = { editingPerson = null },
            onSave = { name, role, active, payConfig ->
                viewModel.updatePerson(person.copy(name = name, role = role, active = active, payConfig = payConfig))
                editingPerson = null
            }
        )
    }

    unlinkTarget?.let { dev ->
        ReasonPromptDialog(
            title = "فصل جهاز (${dev.app.ifBlank { "تطبيق" }})",
            confirmLabel = "فصل الجهاز",
            onDismiss = { unlinkTarget = null },
            onConfirm = { reason ->
                viewModel.unlinkDevice(dev, reason)
                unlinkTarget = null
            }
        )
    }
}

@Composable
private fun PersonEditorDialog(
    existing: Person?,
    onDismiss: () -> Unit,
    onSave: (name: String, role: String, active: Boolean, payConfig: PayConfig?) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var role by remember { mutableStateOf(existing?.role ?: "employee") }
    var active by remember { mutableStateOf(existing?.active ?: true) }
    var payMode by remember { mutableStateOf(existing?.payConfig?.mode ?: "hourly") }
    var hourlyRate by remember { mutableStateOf((existing?.payConfig?.hourlyRate ?: 0.0).toString()) }
    var fixedAmount by remember { mutableStateOf((existing?.payConfig?.fixedAmount ?: 0.0).toString()) }
    var fixedPeriod by remember { mutableStateOf(existing?.payConfig?.fixedPeriod ?: "month") }
    var expectedHours by remember { mutableStateOf((existing?.payConfig?.expectedHours ?: 0.0).toString()) }
    var graceOverride by remember { mutableStateOf(existing?.payConfig?.overrides?.exitGraceMinutes?.toString().orEmpty()) }
    var minOverride by remember { mutableStateOf(existing?.payConfig?.overrides?.minSessionMinutes?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة شخص" else "تعديل ${existing.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, modifier = Modifier.fillMaxWidth())
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = role == "employee", onClick = { role = "employee" }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("موظف") }
                    SegmentedButton(selected = role == "manager", onClick = { role = "manager" }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("مدير") }
                }
                if (existing != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("حساب نشط")
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = payMode == "", onClick = { payMode = "" }, shape = SegmentedButtonDefaults.itemShape(0, 3)) { Text("بلا راتب") }
                    SegmentedButton(selected = payMode == "hourly", onClick = { payMode = "hourly" }, shape = SegmentedButtonDefaults.itemShape(1, 3)) { Text("بالساعة") }
                    SegmentedButton(selected = payMode == "fixed", onClick = { payMode = "fixed" }, shape = SegmentedButtonDefaults.itemShape(2, 3)) { Text("راتب ثابت") }
                }
                if (payMode == "hourly") {
                    OutlinedTextField(value = hourlyRate, onValueChange = { hourlyRate = it }, label = { Text("سعر الساعة") }, modifier = Modifier.fillMaxWidth())
                } else if (payMode == "fixed") {
                    OutlinedTextField(value = fixedAmount, onValueChange = { fixedAmount = it }, label = { Text("المبلغ الثابت") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = expectedHours, onValueChange = { expectedHours = it }, label = { Text("الساعات المتوقعة للفترة") }, modifier = Modifier.fillMaxWidth())
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = fixedPeriod == "day", onClick = { fixedPeriod = "day" }, shape = SegmentedButtonDefaults.itemShape(0, 3)) { Text("يومي") }
                        SegmentedButton(selected = fixedPeriod == "week", onClick = { fixedPeriod = "week" }, shape = SegmentedButtonDefaults.itemShape(1, 3)) { Text("أسبوعي") }
                        SegmentedButton(selected = fixedPeriod == "month", onClick = { fixedPeriod = "month" }, shape = SegmentedButtonDefaults.itemShape(2, 3)) { Text("شهري") }
                    }
                }
                OutlinedTextField(value = graceOverride, onValueChange = { graceOverride = it }, label = { Text("تخصيص مهلة الخروج (اختياري)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = minOverride, onValueChange = { minOverride = it }, label = { Text("تخصيص أقل مدة دوام (اختياري)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val overrides = PersonOverrides(
                        exitGraceMinutes = graceOverride.toIntOrNull(),
                        minSessionMinutes = minOverride.toIntOrNull()
                    )
                    val cfg = if (payMode.isBlank()) {
                        if (overrides.exitGraceMinutes != null || overrides.minSessionMinutes != null) {
                            PayConfig(mode = "", overrides = overrides)
                        } else null
                    } else {
                        PayConfig(
                            mode = payMode,
                            hourlyRate = hourlyRate.toDoubleOrNull() ?: 0.0,
                            fixedAmount = fixedAmount.toDoubleOrNull() ?: 0.0,
                            fixedPeriod = fixedPeriod,
                            expectedHours = expectedHours.toDoubleOrNull() ?: 0.0,
                            overrides = overrides
                        )
                    }
                    onSave(name.trim(), role, active, cfg)
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerPayrollScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    val context = LocalContext.current
    var periodKey by remember { mutableStateOf("month") }
    var showAddAdj by remember { mutableStateOf<Person?>(null) }

    val summaries = remember(state.people, state.sessions, state.adjustments, state.globalSettings, periodKey) {
        viewModel.summarizePayroll(periodKey)
    }

    val periodLabel = when (periodKey) {
        "today" -> "اليوم"
        "week" -> "آخر 7 أيام"
        "month" -> "هذا الشهر"
        "prev_month" -> "الشهر السابق"
        else -> "الفترة"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("today" to "اليوم", "week" to "الأسبوع", "month" to "الشهر", "prev_month" to "شهر سابق").forEach { (k, label) ->
                    FilterChip(selected = periodKey == k, onClick = { periodKey = k }, label = { Text(label) })
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { PayrollExportHelper.shareCsv(context, summaries, state.globalSettings.currency, periodLabel) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("تصدير CSV")
                }
                OutlinedButton(
                    onClick = { PayrollExportHelper.printPdf(context, summaries, state.globalSettings.currency, periodLabel) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("طباعة PDF")
                }
            }
        }

        itemsIndexed(summaries, key = { index, item -> "${item.person.id}_$index" }) { _, s ->
            val cur = state.globalSettings.currency
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            s.person.name + if (s.person.role == "manager") " (مدير)" else "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (s.hasPayConfig) "${s.netPay} $cur" else "${s.totalHours} ساعة",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        "الساعات المحتسبة: ${s.totalHours} س • أيام الحضور: ${s.attendanceDays} • متوسط اليوم: ${s.avgDailyHours} س",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (s.hasPayConfig) {
                        Text(
                            "المستحق: ${s.grossPay} $cur | سلف: ${s.advances} | خصومات: ${s.deductions} | مكافآت: ${s.bonuses}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showAddAdj = s.person }) {
                        Text("+ إضافة سلفة / خصم / مكافأة")
                    }
                }
            }
        }
    }

    showAddAdj?.let { person ->
        var adjType by remember { mutableStateOf("advance") }
        var amount by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddAdj = null },
            title = { Text("حركة مالية لـ ${person.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = adjType == "advance", onClick = { adjType = "advance" }, shape = SegmentedButtonDefaults.itemShape(0, 3)) { Text("سلفة") }
                        SegmentedButton(selected = adjType == "deduction", onClick = { adjType = "deduction" }, shape = SegmentedButtonDefaults.itemShape(1, 3)) { Text("خصم") }
                        SegmentedButton(selected = adjType == "bonus", onClick = { adjType = "bonus" }, shape = SegmentedButtonDefaults.itemShape(2, 3)) { Text("مكافأة") }
                    }
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("المبلغ") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة") })
                }
            },
            confirmButton = {
                Button(
                    enabled = (amount.toDoubleOrNull() ?: 0.0) > 0.0,
                    onClick = {
                        viewModel.addAdjustment(person.id, adjType, amount.toDoubleOrNull() ?: 0.0, note)
                        showAddAdj = null
                    }
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddAdj = null }) { Text("إلغاء") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerFleetHealthScreen(state: ManagerUiState) {
    val peopleMap = remember(state.people) { state.people.associateBy { it.id } }
    val anyInStore = state.presences.any { it.state == "IN" || it.state == "TEMP_OUT" }
    val nowMs = System.currentTimeMillis()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("health", "people", "presences")
                )
            }
        }
        if (state.healthList.isEmpty()) {
            item { EmptyStateCard("لا توجد بيانات صحة بعد", "ستظهر حالة جوال كل موظف هنا فور ربطه.") }
        } else {
            itemsIndexed(state.healthList, key = { index, item -> "${item.personId}_$index" }) { _, h ->
                val name = peopleMap[h.personId]?.name?.ifBlank { h.personId } ?: h.personId.ifBlank { "غير معروف" }
                val lastHb = runCatching { h.lastHeartbeat?.toDate()?.time }.getOrNull() ?: 0L
                val stopped = anyInStore && (lastHb == 0L || (nowMs - lastHb) > 30 * 60_000L)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (stopped) TrustRedBg.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${h.batteryLevel}% ${if (h.charging) "⚡" else ""}", fontWeight = FontWeight.Bold)
                        }
                        Text("الجهاز: ${h.deviceModel} • إصدار ${h.appVersion}", style = MaterialTheme.typography.bodyMedium)
                        Text("آخر نبضة: ${formatDateTimeArabic(h.lastHeartbeat)}", style = MaterialTheme.typography.bodyMedium)
                        Text("نبضة دوام: ${formatDateTimeArabic(h.appBeats[CoexistenceLogic.APP_DAWAM])}", style = MaterialTheme.typography.bodyMedium)
                        Text("نبضة PalHub: ${formatDateTimeArabic(h.appBeats[CoexistenceLogic.APP_PALHUB])}", style = MaterialTheme.typography.bodyMedium)
                        Text("مستمع الرسائل: ${formatDateTimeArabic(h.messagesListenerAlive)}", style = MaterialTheme.typography.bodyMedium)

                        if (stopped) {
                            SmallTagChip("تنبيه أحمر: متوقف > 30 دقيقة والزملاء بالمحل", bg = TrustRedBg, fg = TrustRed)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HealthStatusChip("استثناء البطارية", h.batteryOptimizationIgnored)
                            HealthStatusChip("الإشعارات", h.notificationsGranted)
                            HealthStatusChip("فوق التطبيقات", h.overlayGranted)
                            HealthStatusChip("ملء الشاشة", h.fullScreenGranted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthStatusChip(label: String, ok: Boolean) {
    SmallTagChip(
        text = if (ok) "$label ✓" else "$label ✗",
        bg = if (ok) TrustGreenBg else TrustRedBg,
        fg = if (ok) TrustGreen else TrustRed
    )
}

@Composable
fun ManagerSettingsScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    val g = state.globalSettings
    var exitGrace by remember(g) { mutableStateOf(g.exitGraceMinutes.toString()) }
    var missesToExit by remember(g) { mutableStateOf(g.missesToExit.toString()) }
    var staleHours by remember(g) { mutableStateOf(g.staleHoursToReview.toString()) }
    var minSession by remember(g) { mutableStateOf(g.minSessionMinutes.toString()) }
    var staticCharging by remember(g) { mutableStateOf(g.staticChargingMinutes.toString()) }
    var wifiThreshold by remember(g) { mutableStateOf(g.wifiMatchThreshold.toString()) }
    var wifiMinMatches by remember(g) { mutableStateOf(g.wifiMinMatches.coerceIn(1, 3)) }
    var timeSkew by remember(g) { mutableStateOf(g.timeSkewMaxSeconds.toString()) }
    var rounding by remember(g) { mutableStateOf(g.roundingMinutes) }
    var overnight by remember(g) { mutableStateOf(g.overnightMode) }
    var currency by remember(g) { mutableStateOf(g.currency) }
    var empSeePay by remember(g) { mutableStateOf(g.employeeCanSeeOwnPay) }
    var msgOverdue by remember(g) { mutableStateOf(g.messageOverdueMinutes.toString()) }
    var preferredApp by remember(g) { mutableStateOf(g.preferredApp.ifBlank { CoexistenceLogic.APP_DAWAM }) }

    var previewPending by remember { mutableStateOf<Pair<GlobalSettings, Int>?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(value = exitGrace, onValueChange = { exitGrace = it }, label = { Text("مهلة الخروج (دقائق)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = missesToExit, onValueChange = { missesToExit = it }, label = { Text("عدد الفحوصات الفاشلة قبل بدء الخروج المؤقت (الافتراضي 2)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = staleHours, onValueChange = { staleHours = it }, label = { Text("ساعات اعتبار الجلسة عالقة للمراجعة (الافتراضي 3)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = minSession, onValueChange = { minSession = it }, label = { Text("أقل مدة دوام قبل اعتباره زيارة (دقائق)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = staticCharging, onValueChange = { staticCharging = it }, label = { Text("زمن كشف السكون على الشاحن (دقائق)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            Text("الحد الأدنى لتطابق شبكات الواي فاي (الوضع الحديث any):", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(1 to "شبكة 1", 2 to "شبكتان 2", 3 to "3 شبكات").forEachIndexed { idx, (v, label) ->
                    SegmentedButton(
                        selected = wifiMinMatches == v,
                        onClick = { wifiMinMatches = v },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3)
                    ) { Text(label) }
                }
            }
        }
        item {
            OutlinedTextField(value = wifiThreshold, onValueChange = { wifiThreshold = it }, label = { Text("نسبة تطابق الواي فاي للوضع القديم (0.1 - 1.0)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = timeSkew, onValueChange = { timeSkew = it }, label = { Text("حد انحراف الساعة (ثوانٍ)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = msgOverdue, onValueChange = { msgOverdue = it }, label = { Text("مهلة تأخر الرد على الرسائل (دقائق)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(value = currency, onValueChange = { currency = it }, label = { Text("العملة") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            Text("تقريب الدوام:", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(0 to "بدون", 5 to "5 د", 15 to "15 د").forEachIndexed { idx, (v, label) ->
                    SegmentedButton(
                        selected = rounding == v,
                        onClick = { rounding = v },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3)
                    ) { Text(label) }
                }
            }
        }
        item {
            Text("الدوام عبر منتصف الليل:", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = overnight == "start_day", onClick = { overnight = "start_day" }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("ليوم البداية") }
                SegmentedButton(selected = overnight == "split", onClick = { overnight = "split" }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("تقسيم") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("يستطيع الموظف رؤية راتبه المستحق")
                Switch(checked = empSeePay, onCheckedChange = { empSeePay = it })
            }
        }
        item {
            Text("التطبيق الأساسي (التعايش على نفس الجوال):", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = preferredApp == CoexistenceLogic.APP_DAWAM,
                    onClick = { preferredApp = CoexistenceLogic.APP_DAWAM },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("دوام") }
                SegmentedButton(
                    selected = preferredApp == CoexistenceLogic.APP_PALHUB,
                    onClick = { preferredApp = CoexistenceLogic.APP_PALHUB },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("PalHub") }
            }
        }
        item {
            Button(
                onClick = {
                    val proposed = g.copy(
                        exitGraceMinutes = (exitGrace.toIntOrNull() ?: 10).coerceAtLeast(1),
                        missesToExit = (missesToExit.toIntOrNull() ?: 2).coerceIn(1, 10),
                        staleHoursToReview = (staleHours.toIntOrNull() ?: 3).coerceIn(1, 48),
                        minSessionMinutes = minSession.toIntOrNull() ?: 60,
                        staticChargingMinutes = staticCharging.toIntOrNull() ?: 30,
                        wifiMatchThreshold = wifiThreshold.toDoubleOrNull() ?: 0.5,
                        wifiMinMatches = wifiMinMatches.coerceIn(1, 3),
                        timeSkewMaxSeconds = timeSkew.toIntOrNull() ?: 120,
                        roundingMinutes = rounding,
                        overnightMode = overnight,
                        currency = currency.ifBlank { "₪" },
                        employeeCanSeeOwnPay = empSeePay,
                        messageOverdueMinutes = msgOverdue.toIntOrNull() ?: 30,
                        preferredApp = preferredApp
                    )
                    val affected = viewModel.countAffectedSessions(proposed)
                    previewPending = proposed to affected
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("معاينة التأثير وحفظ الإعدادات")
            }
        }
    }

    previewPending?.let { (proposed, affectedCount) ->
        AlertDialog(
            onDismissRequest = { previewPending = null },
            title = { Text("تأكيد حفظ الإعدادات") },
            text = {
                Text("سيتأثر $affectedCount جلسة تلقائية عند تطبيق هذه الإعدادات (الجلسات اليدوية لن تُمس).")
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveGlobalSettings(proposed)
                    previewPending = null
                }) { Text("حفظ وتطبيق") }
            },
            dismissButton = { TextButton(onClick = { previewPending = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun ManagerPlaceAndStationScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    val context = LocalContext.current
    var radiusText by remember(state.placeSettings) {
        mutableStateOf((state.placeSettings?.radiusMeters ?: 60).toString())
    }
    var pairingRaw by remember { mutableStateOf("") }
    var staticHost by remember(state.stationSettings) {
        mutableStateOf(state.stationSettings?.host.orEmpty())
    }
    var searchQuery by remember { mutableStateOf("") }
    var showAddManualWifi by remember { mutableStateOf(false) }

    val filteredCandidates = remember(state.wifiCandidates, searchQuery) {
        if (searchQuery.isBlank()) state.wifiCandidates
        else state.wifiCandidates.filter {
            it.ssid.contains(searchQuery, ignoreCase = true) ||
                it.bssid.contains(searchQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Place Calibration Card
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.LocationSearching, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("معايرة بصمة المحل", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "قف داخل المحل واضغط تسجيل البصمة لمسح الواي فاي 5 مرات متباعدة (لتجنب خنق النظام)، ثم اختر الشبكات التي تريدها بنفسك.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = radiusText,
                        onValueChange = { radiusText = it },
                        label = { Text("نصف قطر المحل بالمتر (الافتراضي 60)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    state.wifiPermissionError?.let { permErr ->
                        Surface(
                            color = TrustRedBg,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = permErr,
                                color = TrustRed,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (state.calibrationProgress != null) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(state.calibrationProgress, style = MaterialTheme.typography.labelLarge)
                    }

                    Button(
                        onClick = { viewModel.startOrMergePlaceCalibration(radiusText.toIntOrNull() ?: 60, mergeWithExisting = false) },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_place_calibration_button")
                    ) {
                        Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("سجّل بصمة المحل")
                    }

                    state.placeSettings?.let { p ->
                        HorizontalDivider()
                        Text(
                            "البصمة المحفوظة: (${String.format(Locale.US, "%.5f", p.lat)}, ${String.format(Locale.US, "%.5f", p.lng)}) • ${p.wifiFingerprint.size} شبكة محددة • الوضع: ${p.wifiMatchMode} • ${p.ambientBle.size} BLE",
                            style = MaterialTheme.typography.labelMedium,
                            color = TrustGreen
                        )
                        OutlinedButton(
                            onClick = { viewModel.testCurrentWifiFingerprint() },
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_wifi_fingerprint_button")
                        ) {
                            Text("اختبر الآن")
                        }
                        state.wifiTestResult?.let { testRes ->
                            Surface(
                                color = if (testRes.isInside) TrustGreenBg else TrustRedBg,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = testRes.summaryArabic,
                                        color = if (testRes.isInside) TrustGreen else TrustRed,
                                        fontWeight = FontWeight.Bold
                                    )
                                    testRes.matchedLines.forEach { line ->
                                        Text("• $line", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Interactive Wi-Fi Candidate Selection
        if (state.wifiCandidates.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val selectedCount = state.wifiCandidates.count { it.selected }
                        Text(
                            "الشبكات المكتشفة (${state.wifiCandidates.size}) — المحدد: $selectedCount",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("بحث بالاسم أو BSSID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { viewModel.startOrMergePlaceCalibration(radiusText.toIntOrNull() ?: 60, mergeWithExisting = true) },
                                enabled = !state.isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("إعادة المسح")
                            }
                            OutlinedButton(
                                onClick = { showAddManualWifi = true },
                                enabled = !state.isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("إضافة شبكة يدوياً")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { viewModel.setAllCandidatesSelected(true) }, modifier = Modifier.weight(1f)) {
                                Text("تحديد الكل")
                            }
                            TextButton(onClick = { viewModel.setAllCandidatesSelected(false) }, modifier = Modifier.weight(1f)) {
                                Text("إلغاء الكل")
                            }
                        }
                    }
                }
            }

            itemsIndexed(filteredCandidates, key = { index, c -> "${c.key}_$index" }) { _, cand ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleCandidateSelected(cand.key) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = cand.selected,
                                onCheckedChange = { viewModel.toggleCandidateSelected(cand.key) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cand.ssid.ifBlank { "شبكة مخفية" } + if (cand.manual) " (يدوية)" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "BSSID: ${cand.bssid.ifBlank { "غير محدد" }} • القوة: ${String.format(Locale.US, "%.0f", cand.avgRssi)} dBm" +
                                        if (!cand.manual) " • ظهرت ${cand.seenCount}/${cand.totalScans}" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (cand.selected) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (cand.bssid.isBlank()) "المطابقة بالاسم فقط (تلقائي لعدم وجود BSSID)" else "المطابقة بالاسم فقط",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Switch(
                                    checked = cand.matchBySsid || cand.bssid.isBlank(),
                                    enabled = cand.bssid.isNotBlank(),
                                    onCheckedChange = { viewModel.toggleCandidateMatchBySsid(cand.key) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = { viewModel.saveSelectedPlaceCalibration(radiusText.toIntOrNull() ?: 60) },
                    enabled = !state.isBusy && state.wifiCandidates.any { it.selected },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_selected_calibration_button")
                ) {
                    Text("حفظ الشبكات المحددة (${state.wifiCandidates.count { it.selected }})")
                }
            }
        }

        // Station Pairing Card
        item {
            val diag = state.stationDiagnostics
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ربط المحطة (سكربت بايثون المحلي)", style = MaterialTheme.typography.titleLarge)
                    state.stationSettings?.let { st ->
                        Text(
                            "محطة مربوطة: ${st.name} (${st.sid}) • TCP ${st.port} / UDP ${st.udp}",
                            color = TrustGreen,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedTextField(
                        value = pairingRaw,
                        onValueChange = { pairingRaw = it },
                        label = { Text("نص الربط (يبدأ بـ DAWAM1:)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = staticHost,
                        onValueChange = { staticHost = it },
                        label = { Text("عنوان IP ثابت (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    val scanner = GmsBarcodeScanning.getClient(context)
                                    scanner.startScan()
                                        .addOnSuccessListener { barcode ->
                                            val raw = barcode.rawValue.orEmpty()
                                            if (raw.isNotBlank()) {
                                                pairingRaw = raw
                                                viewModel.pairStationFromString(raw, staticHost)
                                            }
                                        }
                                        .addOnFailureListener { e ->
                                            Toast.makeText(context, "تعذر مسح QR: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                } catch (e: Exception) {
                                    Toast.makeText(context, "تعذر تشغيل ماسح QR على هذا الجهاز", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("مسح QR")
                        }
                        Button(
                            onClick = { viewModel.pairStationFromString(pairingRaw, staticHost) },
                            enabled = pairingRaw.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("ربط المحطة")
                        }
                    }

                    // Clear Station Diagnostics Status
                    if (diag.lastSuccessAtMs > 0L || diag.lastFailureAtMs > 0L || diag.lastTriedAddress.isNotBlank()) {
                        HorizontalDivider()
                        Text("حالة الاتصال بالمحطة:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        if (diag.lastTriedAddress.isNotBlank()) {
                            Text("العنوان الذي جُرّب: ${diag.lastTriedAddress}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (diag.lastSuccessAtMs > 0L) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = TrustGreen, modifier = Modifier.size(16.dp))
                                Text("آخر نجاح: ${formatMillisArabic(diag.lastSuccessAtMs)}", color = TrustGreen, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (diag.lastFailureAtMs > 0L) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = TrustRed, modifier = Modifier.size(16.dp))
                                Text(
                                    "آخر فشل: ${formatMillisArabic(diag.lastFailureAtMs)} — ${diag.lastFailureReason.ifBlank { "غير معروف" }}",
                                    color = TrustRed,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    if (state.stationSettings != null) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = { viewModel.testStationConnection(staticHost) },
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("اختبار الاتصال بالمحطة (ping + checkin)")
                        }
                        state.stationPingResult?.let { res ->
                            Text(res, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    if (showAddManualWifi) {
        var manualSsid by remember { mutableStateOf("") }
        var manualBssid by remember { mutableStateOf("") }
        var manualRssi by remember { mutableStateOf("-70") }
        AlertDialog(
            onDismissRequest = { showAddManualWifi = false },
            title = { Text("إضافة شبكة واي فاي يدوياً") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualSsid,
                        onValueChange = { manualSsid = it },
                        label = { Text("اسم الشبكة (SSID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = manualBssid,
                        onValueChange = { manualBssid = it },
                        label = { Text("BSSID (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = manualRssi,
                        onValueChange = { manualRssi = it },
                        label = { Text("القوة التقريبية dBm (الافتراضي -70)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = manualSsid.isNotBlank() || manualBssid.isNotBlank(),
                    onClick = {
                        viewModel.addManualWifiCandidate(
                            ssid = manualSsid,
                            bssid = manualBssid,
                            rssi = manualRssi.toIntOrNull() ?: -70
                        )
                        showAddManualWifi = false
                    }
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showAddManualWifi = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
fun ManagerAuditScreen(state: ManagerUiState) {
    var actionFilter by remember { mutableStateOf("") }
    val filtered = remember(state.auditLogs, actionFilter) {
        if (actionFilter.isBlank()) state.auditLogs
        else state.auditLogs.filter {
            it.action.contains(actionFilter, ignoreCase = true) ||
                it.reason.contains(actionFilter, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("audit")
                )
            }
        }
        item {
            OutlinedTextField(
                value = actionFilter,
                onValueChange = { actionFilter = it },
                label = { Text("بحث في سجل التدقيق (الإجراء أو السبب)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (filtered.isEmpty()) {
            item { EmptyStateCard("سجل التدقيق فارغ", "كل التعديلات اليدوية وقرارات المراجعة تُسجّل هنا.") }
        } else {
            itemsIndexed(filtered, key = { index, item -> "${item.id}_$index" }) { _, a ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(a.action.ifBlank { "إجراء" }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(formatDateTimeArabic(a.atServer), style = MaterialTheme.typography.labelMedium)
                        }
                        Text("الهدف: ${a.targetType}/${a.targetId}", style = MaterialTheme.typography.bodyMedium)
                        Text("السبب: ${a.reason}", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
