package com.example.ui.employee

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.DawamMessage
import com.example.domain.model.SessionFlag
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.ui.common.EmptyStateCard
import com.example.ui.common.ManualBadgeChip
import com.example.ui.common.PresenceBadge
import com.example.ui.common.SmallTagChip
import com.example.ui.common.TrustBadge
import com.example.ui.common.flagLabelArabic
import com.example.ui.common.formatDateTimeArabic
import com.example.ui.common.formatMillisArabic
import com.example.ui.common.formatTimeOnlyArabic
import com.example.ui.reply.ReplyActivity
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmployeeMainScreen(
    viewModel: EmployeeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val permSnapshot by viewModel.permissionSnapshot.collectAsStateWithLifecycle()
    var showWizard by remember { mutableIntStateOf(0) } // 1 = forced open manually
    var selectedTab by remember { mutableIntStateOf(0) } // 0=home, 1=messages, 2=health
    val context = LocalContext.current

    if (!state.wizardCompleted || showWizard == 1) {
        BackHandler(enabled = showWizard == 1 && state.wizardCompleted) {
            showWizard = 0
        }
        PermissionsWizardScreen(
            viewModel = viewModel,
            isFirstSetup = !state.wizardCompleted,
            onDone = { showWizard = 0 }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.person?.name?.ifBlank { "دوام" } ?: "دوام",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "واجهة الموظف (للقراءة فقط)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("دوامي") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Message, contentDescription = null) },
                    label = { Text("الرسائل") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.HealthAndSafety, contentDescription = null) },
                    label = { Text("صحة الجوال") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
            ) {
                // Red persistent banner when mandatory messages await reply
                if (state.pendingMandatoryMessages.isNotEmpty()) {
                    Surface(
                        color = TrustRed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                context.startActivity(
                                    Intent(context, ReplyActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            .testTag("pending_message_red_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.MarkEmailUnread, contentDescription = null, tint = MaterialTheme.colorScheme.onError)
                            Text(
                                text = "لديك رسالة تحتاج رداً (${state.pendingMandatoryMessages.size}) — اضغط للرد الآن",
                                color = MaterialTheme.colorScheme.onError,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                when (selectedTab) {
                    0 -> EmployeeHomeTab(
                        state = state,
                        onCheckNow = { viewModel.runPresenceCheckNow() }
                    )
                    1 -> EmployeeMessagesTab(
                        messages = state.messages,
                        onOpenReply = {
                            context.startActivity(
                                Intent(context, ReplyActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    )
                    2 -> EmployeeHealthTab(
                        state = state,
                        permSnapshot = permSnapshot,
                        onOpenWizard = { showWizard = 1 }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmployeeHomeTab(
    state: EmployeeUiState,
    onCheckNow: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الحالة الآن", style = MaterialTheme.typography.titleMedium)
                        PresenceBadge(state.presence?.state ?: "OUT")
                    }
                    Text(
                        text = "التسجيل تلقائي بالكامل عند دخولك وخروجك من المحل.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.lastCheckResultArabic.ifBlank { "لم يتم تنفيذ فحص إشارات بعد" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (state.lastCheckAtMs > 0L) {
                                    Text(
                                        text = "آخر فحص: ${formatMillisArabic(state.lastCheckAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onCheckNow,
                                modifier = Modifier.testTag("employee_check_now_button")
                            ) {
                                Text("افحص الآن")
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricBox(
                            title = "ساعات اليوم",
                            value = PayrollCalculator.formatMinutesArabic(state.todayMinutes),
                            modifier = Modifier.weight(1f)
                        )
                        MetricBox(
                            title = "ساعات الشهر",
                            value = PayrollCalculator.formatMinutesArabic(state.monthMinutes),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (state.globalSettings.employeeCanSeeOwnPay && state.monthPaySummary?.hasPayConfig == true) {
            val pay = state.monthPaySummary
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("المستحق التقديري هذا الشهر", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "الصافي بعد السلف والخصومات والمكافآت",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "${pay.netPay} ${state.globalSettings.currency}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            Text("جلساتي الأخيرة", style = MaterialTheme.typography.titleLarge)
        }

        if (state.sessions.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "لا توجد جلسات مسجلة بعد",
                    subtitle = "ستظهر ساعات حضورك تلقائياً بمجرد وصولك إلى المحل."
                )
            }
        } else {
            itemsIndexed(state.sessions, key = { index, item -> "${item.id}_$index" }) { _, session ->
                EmployeeSessionCard(session)
            }
        }
    }
}

@Composable
private fun MetricBox(title: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmployeeSessionCard(session: WorkSession) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = formatDateTimeArabic(session.startAt),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                TrustBadge(session.trust)
            }
            Text(
                text = if (session.endAt == null) {
                    "مفتوحة الآن — بدأ ${formatTimeOnlyArabic(session.startAt)}"
                } else {
                    "حتى ${formatTimeOnlyArabic(session.endAt)} • المدة: ${PayrollCalculator.formatMinutesArabic(session.durationMinutes)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (session.source == "manual" || session.flags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (session.source == "manual") ManualBadgeChip()
                    session.flags.forEach { flag ->
                        SmallTagChip(
                            text = flagLabelArabic(flag),
                            bg = if (flag == SessionFlag.VISIT) MaterialTheme.colorScheme.secondaryContainer else TrustRedBg,
                            fg = if (flag == SessionFlag.VISIT) MaterialTheme.colorScheme.onSecondaryContainer else TrustRed
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmployeeMessagesTab(
    messages: List<DawamMessage>,
    onOpenReply: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (messages.isEmpty()) {
            item {
                EmptyStateCard("لا توجد رسائل", "ستظهر هنا رسائل الإدارة وردودك عليها.")
            }
        } else {
            itemsIndexed(messages, key = { index, item -> "${item.id}_$index" }) { _, msg ->
                val isPending = msg.status != "replied" && !(msg.status == "read" && !msg.requireReply)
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
                            Text(msg.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            SmallTagChip(
                                text = when (msg.status) {
                                    "replied" -> "تم الرد"
                                    "read" -> "مقروءة"
                                    "delivered" -> "وصلت"
                                    else -> "مرسلة"
                                },
                                bg = if (isPending) TrustRedBg else MaterialTheme.colorScheme.primaryContainer,
                                fg = if (isPending) TrustRed else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(msg.body, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "أُرسلت: ${formatDateTimeArabic(msg.createdAtServer)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (msg.replyOption != null || msg.replyText != null) {
                            Text(
                                text = "ردك: ${listOfNotNull(msg.replyOption, msg.replyText).joinToString(" — ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TrustGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (isPending) {
                            Button(
                                onClick = onOpenReply,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("رد الآن")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmployeeHealthTab(
    state: EmployeeUiState,
    permSnapshot: com.example.engine.signals.PermissionStatusSnapshot,
    onOpenWizard: () -> Unit
) {
    val rows = listOf(
        "الموقع الدقيق" to permSnapshot.fineLocation,
        "الموقع طوال الوقت" to permSnapshot.backgroundLocation,
        "الأجهزة القريبة (Nearby)" to permSnapshot.nearbyDevices,
        "النشاط البدني" to permSnapshot.activityRecognition,
        "الإشعارات" to permSnapshot.notifications,
        "العرض فوق التطبيقات" to permSnapshot.overlay,
        "ملء الشاشة" to permSnapshot.fullScreenIntent,
        "استثناء توفير البطارية" to permSnapshot.batteryOptimizationIgnored,
        "التشغيل التلقائي" to permSnapshot.autostartConfirmed
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            val isPrimary = state.currentAppRole != "BACKUP"
            val otherBeatTs = state.otherAppBeatAtMs.takeIf { it > 0L }
                ?.let { com.google.firebase.Timestamp(java.util.Date(it)) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("حالة النبض والمسح", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "الدور الحالي: ${if (isPrimary) "أساسي" else "احتياطي"}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isPrimary) TrustGreen else MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "آخر نبضة للتطبيق الآخر (PalHub): ${if (otherBeatTs != null) formatDateTimeArabic(otherBeatTs) else "لا توجد"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text("آخر نبضة: ${formatDateTimeArabic(state.health?.lastHeartbeat)}", style = MaterialTheme.typography.bodyMedium)
                    Text("آخر مسح واي فاي: ${formatDateTimeArabic(state.health?.lastScanAt)}", style = MaterialTheme.typography.bodyMedium)
                    Text("مستمع الرسائل: ${formatDateTimeArabic(state.health?.messagesListenerAlive)}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onOpenWizard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reopen_wizard_button")
                    ) {
                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("فتح معالج الصلاحيات")
                    }
                }
            }
        }

        itemsIndexed(rows, key = { index, item -> "${item.first}_$index" }) { _, (label, ok) ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Error,
                            contentDescription = null,
                            tint = if (ok) TrustGreen else TrustRed
                        )
                        Text(
                            text = if (ok) "جاهز" else "ناقص",
                            color = if (ok) TrustGreen else TrustRed,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
