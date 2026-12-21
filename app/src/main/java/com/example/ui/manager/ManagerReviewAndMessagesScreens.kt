package com.example.ui.manager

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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.DawamMessage
import com.example.domain.model.MessageTemplate
import com.example.domain.model.SessionFlag
import com.example.domain.model.WorkSession
import com.example.domain.payroll.PayrollCalculator
import com.example.ui.common.EmptyStateCard
import com.example.ui.common.ReasonPromptDialog
import com.example.ui.common.SmallTagChip
import com.example.ui.common.StreamErrorBannerCard
import com.example.ui.common.TrustBadge
import com.example.ui.common.flagLabelArabic
import com.example.ui.common.formatDateTimeArabic
import com.example.ui.common.formatTimeOnlyArabic
import com.example.ui.theme.TempOutBlue
import com.example.ui.theme.TempOutBlueBg
import com.example.ui.theme.TrustGreen
import com.example.ui.theme.TrustGreenBg
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerReviewScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel,
    onOpenMessages: () -> Unit
) {
    ManagerReviewContent(
        state = state,
        onOpenMessages = onOpenMessages,
        onApproveSession = { s, r -> viewModel.approveSessionAsIs(s, r) },
        onEditSession = { s, start, end, note, r -> viewModel.editSessionTimes(s, start, end, note, r) },
        onToggleVisit = { s, makeVisit, r -> viewModel.toggleVisitWork(s, makeVisit, r) },
        onDeleteSession = { s, r -> viewModel.deleteSession(s, r) },
        onCloseStaleSession = { s, r -> viewModel.closeStaleSessionAtLastSignal(s, r) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerReviewContent(
    state: ManagerUiState,
    onOpenMessages: () -> Unit = {},
    onApproveSession: (WorkSession, String) -> Unit = { _, _ -> },
    onEditSession: (WorkSession, Long, Long?, String?, String) -> Unit = { _, _, _, _, _ -> },
    onToggleVisit: (WorkSession, Boolean, String) -> Unit = { _, _, _ -> },
    onDeleteSession: (WorkSession, String) -> Unit = { _, _ -> },
    onCloseStaleSession: (WorkSession, String) -> Unit = { _, _ -> }
) {
    val peopleMap = remember(state.people) { state.people.associateBy { it.id } }
    var pendingReasonAction by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var sessionToEdit by remember { mutableStateOf<WorkSession?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("sessions", "messages", "people")
                )
            }
        }

        if (state.overdueMessages.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TrustRedBg),
                    onClick = onOpenMessages,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.MarkEmailUnread, contentDescription = null, tint = TrustRed)
                        Column {
                            Text(
                                "رسائل متأخرة بلا رد (${state.overdueMessages.size})",
                                color = TrustRed,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "تجاوزت ${state.globalSettings.messageOverdueMinutes} دقيقة — اضغط للمتابعة والتذكير",
                                color = TrustRed,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }

        if (state.reviewSessions.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "لا توجد جلسات معلّقة للمراجعة",
                    subtitle = "كل الجلسات سليمة حالياً."
                )
            }
        } else {
            itemsIndexed(state.reviewSessions, key = { index, item -> "${item.id}_$index" }) { _, session ->
                val personName = peopleMap[session.personId]?.name?.ifBlank { session.personId }
                    ?: session.personId.ifBlank { "غير معروف" }
                val isVisit = SessionFlag.VISIT in session.flags
                val isStale = session.id in state.staleSessionIds || SessionFlag.STALE in session.flags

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
                            Text(personName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            TrustBadge(session.trust)
                        }
                        Text(
                            "${formatDateTimeArabic(session.startAt)} ← ${if (session.endAt == null) "مفتوحة" else formatTimeOnlyArabic(session.endAt)} (${PayrollCalculator.formatMinutesArabic(session.durationMinutes)})",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isStale && SessionFlag.STALE !in session.flags) {
                                SmallTagChip(flagLabelArabic(SessionFlag.STALE), bg = TrustRedBg, fg = TrustRed)
                            }
                            if (session.witnesses.isEmpty()) {
                                SmallTagChip("بلا شاهد رغم وجود زملاء", bg = TrustRedBg, fg = TrustRed)
                            }
                            session.flags.forEach { flag ->
                                SmallTagChip(flagLabelArabic(flag), bg = TrustRedBg, fg = TrustRed)
                            }
                        }

                        if (isStale && session.endAt == null) {
                            Button(
                                onClick = {
                                    pendingReasonAction = "إغلاق الجلسة العالقة عند آخر إشارة" to { reason ->
                                        onCloseStaleSession(session, reason)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("close_stale_session_button")
                            ) {
                                Text("أغلق عند آخر إشارة")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    pendingReasonAction = "اعتماد الجلسة كما هي" to { reason ->
                                        onApproveSession(session, reason)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("اعتمد")
                            }
                            OutlinedButton(
                                onClick = { sessionToEdit = session },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("عدّل")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    pendingReasonAction = (if (isVisit) "تحويل الزيارة لدوام" else "تحويل الدوام لزيارة") to { reason ->
                                        onToggleVisit(session, !isVisit, reason)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(if (isVisit) "حوّل لدوام" else "حوّل لزيارة")
                            }
                            OutlinedButton(
                                onClick = {
                                    pendingReasonAction = "حذف الجلسة" to { reason ->
                                        onDeleteSession(session, reason)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = TrustRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("احذف", color = TrustRed)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingReasonAction?.let { (title, action) ->
        ReasonPromptDialog(
            title = title,
            confirmLabel = "تأكيد",
            onDismiss = { pendingReasonAction = null },
            onConfirm = { reason ->
                pendingReasonAction = null
                action(reason)
            }
        )
    }

    val editTarget = sessionToEdit
    if (editTarget != null) {
        val startMs = runCatching { editTarget.startAt?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
        val endMs = runCatching { editTarget.endAt?.toDate()?.time }.getOrNull() ?: System.currentTimeMillis()
        var adjStart by remember(editTarget.id) { mutableIntStateOf(0) }
        var adjEnd by remember(editTarget.id) { mutableIntStateOf(0) }
        var reason by remember(editTarget.id) { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { sessionToEdit = null },
            title = { Text("تعديل الجلسة") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = adjStart.toString(),
                        onValueChange = { adjStart = it.toIntOrNull() ?: 0 },
                        label = { Text("تعديل البداية (دقائق)") }
                    )
                    OutlinedTextField(
                        value = adjEnd.toString(),
                        onValueChange = { adjEnd = it.toIntOrNull() ?: 0 },
                        label = { Text("تعديل النهاية (دقائق)") }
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
                        onEditSession(
                            editTarget,
                            startMs + adjStart * 60_000L,
                            if (editTarget.endAt != null) endMs + adjEnd * 60_000L else null,
                            editTarget.note,
                            reason.trim()
                        )
                        sessionToEdit = null
                    }
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { sessionToEdit = null }) { Text("إلغاء") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerMessagesScreen(
    state: ManagerUiState,
    viewModel: ManagerViewModel
) {
    ManagerMessagesContent(
        state = state,
        onSaveTemplates = { viewModel.saveTemplates(it) },
        onSendMessages = { recipients, title, body, priority, requireReply, opts, allowText, showOverApps, remindEvery ->
            viewModel.sendMandatoryMessages(recipients, title, body, priority, requireReply, opts, allowText, showOverApps, remindEvery)
        },
        onRemindMessage = { viewModel.remindMessageNow(it) },
        onDeleteMessage = { msg, reason -> viewModel.deleteMessage(msg, reason) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManagerMessagesContent(
    state: ManagerUiState,
    onSaveTemplates: (List<MessageTemplate>) -> Unit = {},
    onSendMessages: (
        recipients: List<String>,
        title: String,
        body: String,
        priority: String,
        requireReply: Boolean,
        replyOptions: List<String>,
        allowText: Boolean,
        showOverApps: Boolean,
        remindEveryMinutes: Int
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onRemindMessage: (String) -> Unit = {},
    onDeleteMessage: (DawamMessage, String) -> Unit = { _, _ -> }
) {
    val activePeople = remember(state.people) { state.people.filter { it.active } }
    val peopleMap = remember(state.people) { state.people.associateBy { it.id } }

    val selectedRecipients = remember { mutableStateListOf<String>() }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf("normal") }
    var requireReply by remember { mutableStateOf(true) }
    var optionsCsv by remember { mutableStateOf("تم، مفهوم، لا أستطيع") }
    var allowText by remember { mutableStateOf(false) }
    var showOverApps by remember { mutableStateOf(true) }
    var remindEvery by remember { mutableStateOf("5") }
    var onlyUnrepliedFilter by remember { mutableStateOf(false) }

    var showAddTemplateDialog by remember { mutableStateOf(false) }
    var msgToDelete by remember { mutableStateOf<DawamMessage?>(null) }

    val groupedMessages = remember(state.messages, onlyUnrepliedFilter) {
        val list = if (onlyUnrepliedFilter) {
            state.messages.filter { it.status != "replied" }
        } else {
            state.messages
        }
        list.groupBy { it.groupId.ifBlank { it.id.ifBlank { "ungrouped" } } }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state.streamErrors.isNotEmpty()) {
            item {
                StreamErrorBannerCard(
                    streamErrors = state.streamErrors,
                    keys = setOf("messages", "people")
                )
            }
        }

        // Composer Card
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("إرسال رسالة إلزامية جديدة", style = MaterialTheme.typography.titleLarge)

                    // Templates
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("قوالب جاهزة:", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { showAddTemplateDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("حفظ كقالب")
                        }
                    }

                    if (state.messageTemplates.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.messageTemplates.forEachIndexed { index, tpl ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        title = tpl.title
                                        body = tpl.body
                                        optionsCsv = tpl.replyOptions.joinToString("، ")
                                    },
                                    label = { Text(tpl.title) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                val updated = state.messageTemplates.toMutableList()
                                                if (index in updated.indices) {
                                                    updated.removeAt(index)
                                                    onSaveTemplates(updated)
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "حذف القالب", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Text("المستلمون:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val allSelected = activePeople.isNotEmpty() && activePeople.all { it.id in selectedRecipients }
                        FilterChip(
                            selected = allSelected,
                            onClick = {
                                selectedRecipients.clear()
                                if (!allSelected) selectedRecipients.addAll(activePeople.map { it.id })
                            },
                            label = { Text("الكل") }
                        )
                        activePeople.forEach { p ->
                            val sel = p.id in selectedRecipients
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    if (sel) selectedRecipients.remove(p.id) else selectedRecipients.add(p.id)
                                },
                                label = { Text(p.name) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان الرسالة") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("msg_title_input")
                    )

                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("نص الرسالة") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("msg_body_input")
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = priority == "normal",
                            onClick = { priority = "normal" },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("أولوية عادية") }
                        SegmentedButton(
                            selected = priority == "urgent",
                            onClick = { priority = "urgent" },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("عاجلة") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("يتطلب رداً لإغلاقها")
                        Switch(checked = requireReply, onCheckedChange = { requireReply = it })
                    }

                    if (requireReply) {
                        OutlinedTextField(
                            value = optionsCsv,
                            onValueChange = { optionsCsv = it },
                            label = { Text("خيارات الرد السريع (مفصولة بفاصلة)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("السماح بنص حر")
                            Switch(checked = allowText, onCheckedChange = { allowText = it })
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("إظهار فوق التطبيقات الأخرى")
                        Switch(checked = showOverApps, onCheckedChange = { showOverApps = it })
                    }

                    OutlinedTextField(
                        value = remindEvery,
                        onValueChange = { remindEvery = it },
                        label = { Text("فاصل التذكير بالدقائق (0 = بلا تذكير)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val opts = optionsCsv.split("،", ",").map { it.trim() }.filter { it.isNotEmpty() }
                            onSendMessages(
                                selectedRecipients.toList(),
                                title,
                                body,
                                priority,
                                requireReply,
                                opts,
                                allowText,
                                showOverApps,
                                remindEvery.toIntOrNull() ?: 5
                            )
                            title = ""
                            body = ""
                        },
                        enabled = selectedRecipients.isNotEmpty() && title.isNotBlank() && body.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("send_mandatory_message_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("إرسال الرسالة")
                    }
                }
            }
        }

        // Sent Messages Tracker
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("متابعة الرسائل والردود", style = MaterialTheme.typography.titleLarge)
                FilterChip(
                    selected = onlyUnrepliedFilter,
                    onClick = { onlyUnrepliedFilter = !onlyUnrepliedFilter },
                    label = { Text("بدون رد") }
                )
            }
        }

        if (groupedMessages.isEmpty()) {
            item { EmptyStateCard("لا توجد رسائل", "الرسائل المرسلة وحالات الرد ستظهر هنا لحظياً.") }
        } else {
            itemsIndexed(
                items = groupedMessages.entries.toList(),
                key = { index, entry -> "${entry.key}_$index" }
            ) { _, entry ->
                val groupMsgs = entry.value
                val sample = groupMsgs.firstOrNull() ?: return@itemsIndexed
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(sample.title.ifBlank { "بدون عنوان" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (sample.priority == "urgent") {
                                SmallTagChip("عاجلة", bg = TrustRedBg, fg = TrustRed)
                            }
                        }
                        Text(sample.body, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "أُرسلت: ${formatDateTimeArabic(sample.createdAtServer)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider()
                        groupMsgs.forEach { m ->
                            val recipientName = peopleMap[m.personId]?.name?.ifBlank { m.personId }
                                ?: m.personId.ifBlank { "غير محدد" }
                            val (statusText, bg, fg) = when (m.status) {
                                "replied" -> Triple("تم الرد", TrustGreenBg, TrustGreen)
                                "read" -> Triple("قُرئت", TempOutBlueBg, TempOutBlue)
                                "delivered" -> Triple("وصلت", TempOutBlueBg, TempOutBlue)
                                else -> Triple("مرسلة", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(recipientName, fontWeight = FontWeight.SemiBold)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        SmallTagChip(statusText, bg = bg, fg = fg)
                                        if (m.status != "replied") {
                                            IconButton(onClick = { onRemindMessage(m.id) }) {
                                                Icon(Icons.Default.NotificationsActive, contentDescription = "ذكّره الآن", tint = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        IconButton(onClick = { msgToDelete = m }) {
                                            Icon(Icons.Default.Delete, contentDescription = "حذف", tint = TrustRed)
                                        }
                                    }
                                }
                                if (m.deliveredAt != null) {
                                    Text("وقت الوصول: ${formatTimeOnlyArabic(m.deliveredAt)}", style = MaterialTheme.typography.labelMedium)
                                }
                                if (m.status == "replied") {
                                    Text(
                                        "الرد (${formatTimeOnlyArabic(m.repliedAt)}): ${listOfNotNull(m.replyOption, m.replyText).joinToString(" — ")}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TrustGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTemplateDialog) {
        var tplTitle by remember { mutableStateOf(title) }
        var tplBody by remember { mutableStateOf(body) }
        AlertDialog(
            onDismissRequest = { showAddTemplateDialog = false },
            title = { Text("حفظ قالب رسالة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tplTitle, onValueChange = { tplTitle = it }, label = { Text("عنوان القالب") })
                    OutlinedTextField(value = tplBody, onValueChange = { tplBody = it }, label = { Text("نص القالب") })
                }
            },
            confirmButton = {
                Button(
                    enabled = tplTitle.isNotBlank() && tplBody.isNotBlank(),
                    onClick = {
                        val opts = optionsCsv.split("،", ",").map { it.trim() }.filter { it.isNotEmpty() }
                        val updated = state.messageTemplates + MessageTemplate(tplTitle.trim(), tplBody.trim(), opts)
                        onSaveTemplates(updated)
                        showAddTemplateDialog = false
                    }
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddTemplateDialog = false }) { Text("إلغاء") } }
        )
    }

    msgToDelete?.let { m ->
        ReasonPromptDialog(
            title = "حذف الرسالة",
            confirmLabel = "حذف",
            onDismiss = { msgToDelete = null },
            onConfirm = { reason ->
                onDeleteMessage(m, reason)
                msgToDelete = null
            }
        )
    }
}
