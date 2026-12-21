package com.example.ui.reply

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.data.local.LocalMessageEntity
import com.example.ui.theme.TrustRed
import com.example.ui.theme.TrustRedBg
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MandatoryReplyScreenContent(
    message: LocalMessageEntity,
    pendingCount: Int,
    onSubmitReply: (option: String?, text: String?) -> Unit
) {
    val options = remember(message.msgId, message.replyOptionsJson) {
        val arr = try { JSONArray(message.replyOptionsJson) } catch (_: Exception) { JSONArray() }
        List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
    }
    var selectedOption by remember(message.msgId) {
        mutableStateOf(options.firstOrNull())
    }
    var freeText by remember(message.msgId) { mutableStateOf("") }
    var validationError by remember(message.msgId) { mutableStateOf<String?>(null) }

    val isUrgent = message.priority == "urgent"
    val timeText = remember(message.createdAtMillis) {
        SimpleDateFormat("HH:mm - yyyy/MM/dd", Locale("ar")).format(Date(message.createdAtMillis))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
            border = if (isUrgent) BorderStroke(2.dp, TrustRed) else null
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isUrgent) TrustRedBg else MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isUrgent) Icons.Default.PriorityHigh else Icons.Default.MarkEmailUnread,
                                contentDescription = null,
                                tint = if (isUrgent) TrustRed else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isUrgent) "رسالة عاجلة من الإدارة" else "رسالة إلزامية من الإدارة",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isUrgent) TrustRed else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    if (pendingCount > 1) {
                        Text(
                            text = "متبقٍ $pendingCount",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = message.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "وقت الإرسال: $timeText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (message.requireReply) {
                    if (options.isNotEmpty()) {
                        Text(
                            text = "اختر الرد السريع:",
                            style = MaterialTheme.typography.titleMedium
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            options.forEach { option ->
                                val selected = selectedOption == option
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedOption = option
                                        validationError = null
                                    },
                                    label = { Text(option) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                )
                            }
                        }
                    }

                    if (message.allowText) {
                        OutlinedTextField(
                            value = freeText,
                            onValueChange = {
                                freeText = it
                                validationError = null
                            },
                            label = { Text("اكتب رداً إضافياً" + if (options.isEmpty()) " (إلزامي)" else " (اختياري)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mandatory_reply_text_input"),
                            minLines = 2,
                            maxLines = 4
                        )
                    }

                    if (validationError != null) {
                        Text(
                            text = validationError!!,
                            color = TrustRed,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = {
                            if (selectedOption.isNullOrBlank() && freeText.isBlank()) {
                                validationError = "يرجى اختيار رد أو كتابة نص الرد"
                            } else {
                                onSubmitReply(selectedOption, freeText.trim().takeIf { it.isNotEmpty() })
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("submit_mandatory_reply_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isUrgent) TrustRed else MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("إرسال الرد", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    Button(
                        onClick = { onSubmitReply(null, null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("acknowledge_message_button")
                    ) {
                        Text("قرأت", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
