package com.example.ui.manager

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.Person
import com.example.domain.model.SessionFlag
import com.example.domain.model.TrustLevel
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.ui.common.EmptyStateCard
import com.example.ui.common.ManualBadgeChip
import com.example.ui.common.PresenceBadge
import com.example.ui.common.ReasonPromptDialog
import com.example.ui.common.SmallTagChip
import com.example.ui.common.StreamErrorBannerCard
import com.example.ui.common.TrustBadge
import com.example.ui.common.flagLabelArabic
import com.example.ui.common.formatDateTimeArabic
import com.example.ui.common.formatMillisArabic
import com.example.ui.common.formatTimeOnlyArabic
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg
import com.example.ui.theme.TrustYellow
import com.example.ui.theme.TrustYellowBg

@Composable
fun ManagerNowScreen(
    state: ManagerUiState,
    onOpenReview: () -> Unit,
    onOpenHealth: () -> Unit,
    onActivateMyPhone: (String) -> Unit,
    onCheckNow: () -> Unit = {},
    onOpenPlaceCalibration: () -> Unit = {}
) {
    val stoppedCount = state.nowCards.count { it.phoneStoppedAlert }
    var showActivateDialog by remember { mutableStateOf(false) }
    val isPlaceUncalibrated = state.placeSettings == null || state.placeSettings.wifiFingerprint.isEmpty()

    if (showActivateDialog) {
        var mgrName by remember { mutableStateOf("المدير") }
        AlertDialog(
            onDismissRequest = { showActivateDialog = false },
            title = { Text("تفعيل الحضور على هذا الجوال") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("سيُنشأ لك سجل مدير في الحضور ويُربط بحسابك الحالي فوراً دون تسجيل خروج.")
                    OutlinedTextField(
                        value = mgrName,
                        onValueChange = { mgrName = it },
                        label = { Text("الاسم الظاهر في الحضور والرواتب") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onActivateMyPhone(mgrName)
                    showActivateDialog = false
                }) { Text("تفعيل الآن") }
            },
            dismissButton = { TextButton(onClick = { showActivateDialog = false }) { Text("إلغاء") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("people", "presences", "sessions", "health", "messages")
                )
            }
        }

        if (isPlaceUncalibrated) {
            item {
                Surface(
                    color = TrustYellowBg,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenPlaceCalibration() }
                        .testTag("uncalibrated_place_warning")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = TrustYellow)
                        Text(
                            text = "المحل غير معايَر — لن يعمل اكتشاف الدخول والخروج بدقة",
                            color = TrustYellow,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (state.managerPersonId.isBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل حضورك على هذا الجوال", style = MaterialTheme.typography.titleMedium)
                            Text("ليُسجّل دوامك وتستلم البث كأي موظف", style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(
                            onClick = { showActivateDialog = true },
                            modifier = Modifier.testTag("activate_manager_attendance_button")
                        ) {
                            Icon(Icons.Default.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("تفعيل")
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.lastCheckResultArabic.ifBlank { "لم يتم تنفيذ فحص إشارات بعد" },
                                    style = MaterialTheme.typography.bodyMedium,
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
                                modifier = Modifier.testTag("manager_check_now_button")
                            ) {
                                Text("افحص الآن")
                            }
                        }
                    }
                }
            }
        }

        if (state.reviewSessions.isNotEmpty() || stoppedCount > 0 || state.overdueMessages.isNotEmpty()) {
            item {
                Surface(
                    color = TrustRedBg,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = TrustRed)
                            Text("تنبيهات تتطلب الانتباه", color = TrustRed, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        if (state.reviewSessions.isNotEmpty()) {
                            Text(
                                "• يوجد ${state.reviewSessions.size} جلسة تحتاج مراجعة",
                                color = TrustRed,
                                modifier = Modifier.clickable { onOpenReview() }
                            )
                        }
                        if (stoppedCount > 0) {
                            Text(
                                "• $stoppedCount جوال متوقف عن النبض (> 30 دقيقة) والزملاء بالمحل",
                                color = TrustRed,
                                modifier = Modifier.clickable { onOpenHealth() }
                            )
                        }
                        if (state.overdueMessages.isNotEmpty()) {
                            Text(
                                "• ${state.overdueMessages.size} رسالة تجاوزت المهلة دون رد",
                                color = TrustRed,
                                modifier = Modifier.clickable { onOpenReview() }
                            )
                        }
                    }
                }
            }
        }

        if (state.nowCards.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "لا يوجد أشخاص بعد",
                    subtitle = "أضف الموظفين من تبويب الإدارة ← الأشخاص، أو فعّل حضورك على جوالك."
                )
            }
        } else {
            itemsIndexed(state.nowCards, key = { index, item -> "${item.person.id}_$index" }) { _, card ->
                val p = card.person
                val pres = card.presence
                val open = card.openSession
                val elapsedMin = runCatching {
                    val startMs = open?.startAt?.toDate()?.time ?: return@runCatching 0
                    ((System.currentTimeMillis() - startMs) / 60_000L).toInt().coerceAtLeast(0)
                }.getOrDefault(0)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = p.name + if (p.role == "manager") " (مدير)" else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (card.linkedDevicesCount == 0) {
                                        "بانتظار ربط الجوال"
                                    } else {
                                        "مرتبط (${card.linkedDevicesCount} جهاز)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PresenceBadge(pres?.state ?: "OUT")
                        }

                        if (open != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "دخل ${formatTimeOnlyArabic(open.startAt)} • المدة حتى الآن: ${PayrollCalculator.formatMinutesArabic(elapsedMin)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                TrustBadge(open.trust)
                            }
                            if (open.witnesses.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = TrustGreen, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "شهود (${open.witnesses.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TrustGreen
                                    )
                                }
                            }
                        }

                        if (card.phoneStoppedAlert) {
                            SmallTagChip(
                                text = "تحذير: النبض متوقف أكثر من 30 دقيقة",
                                bg = TrustRedBg,
                                fg = TrustRed
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManagerSessionsScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    var selectedSession by remember { mutableStateOf<WorkSession?>(null) }
    val peopleMap = remember(state.people) { state.people.associateBy { it.id } }

    ManagerSessionsContent(
        state = state,
        onSelectSession = { selectedSession = it },
        onCreateManualSession = { pid, startMs, endMs, note, reason ->
            viewModel.createManualSession(pid, startMs, endMs, note, reason)
        }
    )

    val detail = selectedSession
    if (detail != null) {
        val adjacent = remember(detail, state.sessions) {
            state.sessions.firstOrNull {
                it.id != detail.id && it.personId == detail.personId && it.endAt != null
            }
        }
        SessionDetailBottomSheet(
            session = detail,
            personName = peopleMap[detail.personId]?.name ?: detail.personId.ifBlank { "غير معروف" },
            adjacentSession = adjacent,
            viewModel = viewModel,
            onDismiss = { selectedSession = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManagerSessionsContent(
    state: ManagerUiState,
    onSelectSession: (WorkSession) -> Unit = {},
    onCreateManualSession: (personId: String, startMs: Long, endMs: Long, note: String, reason: String) -> Unit = { _, _, _, _, _ -> }
) {
    var filterPersonId by remember { mutableStateOf<String?>(null) }
    var filterTrust by remember { mutableStateOf<String?>(null) }
    var filterSource by remember { mutableStateOf<String?>(null) }
    var filterFlag by remember { mutableStateOf<String?>(null) }
    var showCreateManualDialog by remember { mutableStateOf(false) }

    val peopleMap = remember(state.people) { state.people.associateBy { it.id } }

    val filtered = remember(state.sessions, filterPersonId, filterTrust, filterSource, filterFlag) {
        state.sessions.filter { s ->
            (filterPersonId == null || s.personId == filterPersonId) &&
                (filterTrust == null || s.trust == filterTrust) &&
                (filterSource == null || s.source == filterSource) &&
                (filterFlag == null || filterFlag in s.flags)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.streamErrors.isNotEmpty()) {
                item {
                    StreamErrorBannerCard(
                        streamErrors = state.streamErrors,
                        keys = setOf("sessions", "people")
                    )
                }
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filterSource == "manual",
                        onClick = { filterSource = if (filterSource == "manual") null else "manual" },
                        label = { Text("يدوي فقط") }
                    )
                    FilterChip(
                        selected = filterTrust == TrustLevel.RED,
                        onClick = { filterTrust = if (filterTrust == TrustLevel.RED) null else TrustLevel.RED },
                        label = { Text("مشبوه/أحمر") }
                    )
                    FilterChip(
                        selected = filterFlag == SessionFlag.VISIT,
                        onClick = { filterFlag = if (filterFlag == SessionFlag.VISIT) null else SessionFlag.VISIT },
                        label = { Text("زيارات") }
                    )
                    FilterChip(
                        selected = filterFlag == SessionFlag.STALE,
                        onClick = { filterFlag = if (filterFlag == SessionFlag.STALE) null else SessionFlag.STALE },
                        label = { Text("جلسات عالقة") }
                    )
                    state.people.forEach { p ->
                        FilterChip(
                            selected = filterPersonId == p.id,
                            onClick = { filterPersonId = if (filterPersonId == p.id) null else p.id },
                            label = { Text(p.name.ifBlank { p.id }) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item { EmptyStateCard("لا توجد جلسات مطابقة", "جرّب إزالة الفلاتر أو إضافة دوام يدوي.") }
            } else {
                itemsIndexed(filtered, key = { index, item -> "${item.id}_$index" }) { _, session ->
                    val personName = peopleMap[session.personId]?.name?.ifBlank { session.personId }
                        ?: session.personId.ifBlank { "غير معروف" }
                    val isStale = session.id in state.staleSessionIds || SessionFlag.STALE in session.flags
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSession(session) }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(personName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (session.source == "manual") ManualBadgeChip()
                                    TrustBadge(session.trust)
                                }
                            }
                            Text(
                                text = "${formatDateTimeArabic(session.startAt)} ← ${if (session.endAt == null) "مفتوحة" else formatTimeOnlyArabic(session.endAt)} (${PayrollCalculator.formatMinutesArabic(session.durationMinutes)})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (isStale || session.flags.isNotEmpty() || session.witnesses.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (isStale && SessionFlag.STALE !in session.flags) {
                                        SmallTagChip(flagLabelArabic(SessionFlag.STALE), bg = TrustRedBg, fg = TrustRed)
                                    }
                                    if (session.witnesses.isNotEmpty()) {
                                        SmallTagChip("شهود: ${session.witnesses.size}")
                                    }
                                    session.flags.forEach { flag ->
                                        SmallTagChip(
                                            text = flagLabelArabic(flag),
                                            bg = if (flag == SessionFlag.STALE) TrustRedBg else MaterialTheme.colorScheme.surfaceVariant,
                                            fg = if (flag == SessionFlag.STALE) TrustRed else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateManualDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_manual_session_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "إضافة دوام يدوي")
        }
    }

    if (showCreateManualDialog) {
        AddManualSessionDialog(
            people = state.people,
            onDismiss = { showCreateManualDialog = false },
            onSave = { pid, startMs, endMs, note, reason ->
                onCreateManualSession(pid, startMs, endMs, note, reason)
                showCreateManualDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddManualSessionDialog(
    people: List<Person>,
    onDismiss: () -> Unit,
    onSave: (personId: String, startMs: Long, endMs: Long, note: String, reason: String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedPerson by remember { mutableStateOf(people.firstOrNull()) }
    var hoursAgoStart by remember { mutableStateOf("8") }
    var durationHours by remember { mutableStateOf("8") }
    var note by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة دوام يدوي") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedPerson?.name ?: "اختر شخصاً",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("الشخص") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        people.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.name) },
                                onClick = {
                                    selectedPerson = p
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = hoursAgoStart,
                    onValueChange = { hoursAgoStart = it },
                    label = { Text("بدأ قبل (ساعات من الآن)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = durationHours,
                    onValueChange = { durationHours = it },
                    label = { Text("مدة الدوام (ساعات)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظة (اختياري)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it; err = null },
                    label = { Text("السبب (إجباري للتدقيق)") },
                    modifier = Modifier.fillMaxWidth()
                )
                err?.let { msg -> Text(msg, color = TrustRed, style = MaterialTheme.typography.labelMedium) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val p = selectedPerson
                val ago = hoursAgoStart.toDoubleOrNull()
                val dur = durationHours.toDoubleOrNull()
                if (p == null || ago == null || dur == null || dur <= 0.0 || reason.isBlank()) {
                    err = "أكمل كل الحقول واكتب السبب"
                    return@Button
                }
                val now = System.currentTimeMillis()
                val startMs = now - (ago * 3600_000L).toLong()
                val endMs = startMs + (dur * 3600_000L).toLong()
                onSave(p.id, startMs, endMs, note, reason.trim())
            }) { Text("حفظ الدوام") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailBottomSheet(
    session: WorkSession,
    personName: String,
    adjacentSession: WorkSession?,
    viewModel: ManagerViewModel,
    onDismiss: () -> Unit
) {
    val eventsFlow = remember(session.personId) { viewModel.observePersonEvents(session.personId) }
    val events by eventsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val startMs = runCatching { session.startAt?.toDate()?.time }.getOrNull() ?: 0L
    val endMs = runCatching { session.endAt?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
    val relatedEvents = remember(events, startMs, endMs) {
        events.filter { e ->
            val t = runCatching { e.at?.toDate()?.time }.getOrNull() ?: 0L
            t in (startMs - 15 * 60_000L)..(endMs + 15 * 60_000L)
        }
    }

    var reasonAction by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var showEditTimes by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Text("تفاصيل جلسة: $personName", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "الدخول: ${formatDateTimeArabic(session.startAt)} | الخروج: ${formatDateTimeArabic(session.endAt)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "المدة: ${PayrollCalculator.formatMinutesArabic(session.durationMinutes)} | المصدر: ${if (session.source == "manual") "يدوي" else "تلقائي"}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            item {
                Text("إجراءات التعديل اليدوي (تُوثّق في التدقيق):", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showEditTimes = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("تعديل الوقت")
                        }
                        val isVisit = SessionFlag.VISIT in session.flags
                        OutlinedButton(
                            onClick = {
                                reasonAction = (if (isVisit) "تحويل الزيارة إلى دوام" else "تحويل الدوام إلى زيارة") to { r ->
                                    viewModel.toggleVisitWork(session, !isVisit, r)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(if (isVisit) "تحويل لدوام" else "تحويل لزيارة")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val isUncounted = SessionFlag.UNCOUNTED in session.flags
                        OutlinedButton(
                            onClick = {
                                reasonAction = (if (isUncounted) "إعادة احتساب الجلسة" else "تعليم غير محتسبة") to { r ->
                                    viewModel.toggleUncounted(session, !isUncounted, r)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.MoneyOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(if (isUncounted) "احتساب" else "غير محتسبة")
                        }

                        if (session.endAt != null && session.durationMinutes >= 2) {
                            OutlinedButton(
                                onClick = {
                                    val mid = (startMs + endMs) / 2L
                                    reasonAction = "تقسيم الجلسة إلى جزأين" to { r ->
                                        viewModel.splitSession(session, mid, r)
                                        onDismiss()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("تقسيم لنصفين")
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (adjacentSession != null && session.endAt != null) {
                            OutlinedButton(
                                onClick = {
                                    reasonAction = "دمج مع جلسة مجاورة" to { r ->
                                        viewModel.mergeSessions(session, adjacentSession, r)
                                        onDismiss()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("دمج مع مجاورة")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                reasonAction = "حذف الجلسة" to { r ->
                                    viewModel.deleteSession(session, r)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = TrustRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("حذف", color = TrustRed)
                        }
                    }
                }
            }

            item {
                HorizontalDivider()
                Text("الشهود (${session.witnesses.size}) والفجوات (${session.gaps.size})", style = MaterialTheme.typography.titleMedium)
                session.witnesses.forEach { w ->
                    Text("• شاهد: ${w.personId} الساعة ${formatTimeOnlyArabic(w.at)}", style = MaterialTheme.typography.bodyMedium)
                }
                session.gaps.forEach { g ->
                    Text("• فجوة: من ${formatTimeOnlyArabic(g.from)} إلى ${formatTimeOnlyArabic(g.to)}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            item {
                Text("الإشارات وإيصالات المحطة (${relatedEvents.size})", style = MaterialTheme.typography.titleMedium)
            }

            itemsIndexed(relatedEvents, key = { index, evt -> "${evt.id}_$index" }) { _, evt ->
                val receiptCheck = viewModel.verifyReceiptEvent(evt)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "${evt.type} • ${formatTimeOnlyArabic(evt.at)}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (receiptCheck != null) {
                            Text(
                                text = if (receiptCheck.isValidSig) {
                                    "توقيع المحطة HMAC صالح ✓" + if (receiptCheck.hasTimeSkew) " (تنبيه: انحراف ساعة)" else ""
                                } else {
                                    "تحذير: توقيع المحطة غير صالح (station_invalid)"
                                },
                                color = if (receiptCheck.isValidSig && !receiptCheck.hasTimeSkew) TrustGreen else TrustRed,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditTimes) {
        var adjustStartMin by remember { mutableIntStateOf(0) }
        var adjustEndMin by remember { mutableIntStateOf(0) }
        var note by remember { mutableStateOf(session.note.orEmpty()) }
        var reason by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showEditTimes = false },
            title = { Text("تعديل أوقات الجلسة") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("إزاحة البداية بالدقائق (موجب للتأخير، سالب للتبكير):")
                    OutlinedTextField(
                        value = adjustStartMin.toString(),
                        onValueChange = { adjustStartMin = it.toIntOrNull() ?: 0 },
                        label = { Text("تعديل البداية (دقائق)") },
                        singleLine = true
                    )
                    Text("إزاحة النهاية بالدقائق (مثلاً لاقتصاص نهاية دوام على الشاحن):")
                    OutlinedTextField(
                        value = adjustEndMin.toString(),
                        onValueChange = { adjustEndMin = it.toIntOrNull() ?: 0 },
                        label = { Text("تعديل النهاية (دقائق)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("ملاحظة") }
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("السبب (إجباري)") }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = reason.isNotBlank(),
                    onClick = {
                        val newStart = startMs + adjustStartMin * 60_000L
                        val newEnd = if (session.endAt != null) endMs + adjustEndMin * 60_000L else null
                        viewModel.editSessionTimes(session, newStart, newEnd, note.ifBlank { null }, reason.trim())
                        showEditTimes = false
                        onDismiss()
                    }
                ) { Text("حفظ التعديل") }
            },
            dismissButton = { TextButton(onClick = { showEditTimes = false }) { Text("إلغاء") } }
        )
    }

    reasonAction?.let { (title, action) ->
        ReasonPromptDialog(
            title = title,
            confirmLabel = "تأكيد",
            onDismiss = { reasonAction = null },
            onConfirm = { reason ->
                reasonAction = null
                action(reason)
            }
        )
    }
}
