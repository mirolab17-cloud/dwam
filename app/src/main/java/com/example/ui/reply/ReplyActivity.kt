package com.example.ui.reply

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import com.example.data.local.DawamDao
import com.example.data.repository.DawamRepository
import com.example.data.sync.SyncWorker
import com.example.ui.theme.DawamTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ReplyActivity : ComponentActivity() {

    @Inject lateinit var dao: DawamDao
    @Inject lateinit var repository: DawamRepository
    @Inject lateinit var workManager: WorkManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        setContent {
            DawamTheme {
                // Consume Back button so activity cannot be dismissed without replying
                BackHandler(enabled = true) { }

                val pendingMessages by dao.observePendingMandatoryMessages()
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                val scope = rememberCoroutineScope()

                val current = pendingMessages.firstOrNull()
                if (current == null) {
                    LaunchedEffect(Unit) {
                        finish()
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    MandatoryReplyScreenContent(
                        message = current,
                        pendingCount = pendingMessages.size,
                        onSubmitReply = { option, text ->
                            scope.launch {
                                repository.enqueueMessageReply(
                                    msgId = current.msgId,
                                    requireReply = current.requireReply,
                                    replyOption = option,
                                    replyText = text
                                )
                                SyncWorker.enqueue(workManager)
                                if (!isFinishing && !isDestroyed) {
                                    Toast.makeText(
                                        this@ReplyActivity,
                                        "تم إرسال ردك",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                if (pendingMessages.size <= 1) {
                                    finish()
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
