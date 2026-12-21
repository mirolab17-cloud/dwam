package com.example.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.data.local.LocalMessageEntity
import com.example.ui.reply.MandatoryReplyScreenContent
import com.example.ui.theme.DawamTheme

/**
 * Manages a real TYPE_APPLICATION_OVERLAY ComposeView window attached directly inside
 * AttendanceForegroundService, blocking Back key & outside-touch dismissal.
 */
class MessageOverlayController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootContainer: FrameLayout? = null
    private var lifecycleOwner: OverlayViewTreeOwner? = null
    private var currentMsgId: String? = null

    fun isShowing(): Boolean = rootContainer != null

    fun show(
        message: LocalMessageEntity,
        pendingCount: Int,
        onSubmitReply: (msgId: String, requireReply: Boolean, option: String?, text: String?) -> Unit
    ) {
        if (!Settings.canDrawOverlays(context)) return
        if (currentMsgId == message.msgId && rootContainer != null) return

        dismiss()

        val owner = OverlayViewTreeOwner().apply {
            performRestore(null)
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            handleLifecycleEvent(Lifecycle.Event.ON_START)
            handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        lifecycleOwner = owner

        // Custom FrameLayout intercepting Back key so employee cannot dismiss without replying
        val container = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        container.setViewTreeLifecycleOwner(owner)
        container.setViewTreeSavedStateRegistryOwner(owner)
        container.setViewTreeViewModelStoreOwner(owner)

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                DawamTheme {
                    MandatoryReplyScreenContent(
                        message = message,
                        pendingCount = pendingCount,
                        onSubmitReply = { option, text ->
                            onSubmitReply(message.msgId, message.requireReply, option, text)
                        }
                    )
                }
            }
        }
        container.addView(composeView)

        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Focusable so TextField & Back key interception work!
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        try {
            windowManager.addView(container, params)
            rootContainer = container
            currentMsgId = message.msgId
        } catch (_: Exception) {
            owner.destroy()
            lifecycleOwner = null
            rootContainer = null
            currentMsgId = null
        }
    }

    fun dismiss() {
        val view = rootContainer
        rootContainer = null
        currentMsgId = null
        if (view != null) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Exception) {
                try { windowManager.removeView(view) } catch (_: Exception) {}
            }
        }
        lifecycleOwner?.destroy()
        lifecycleOwner = null
    }

    private class OverlayViewTreeOwner :
        LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val viewModelStore: ViewModelStore = ViewModelStore()

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        fun performRestore(savedState: Bundle?) {
            savedStateController.performRestore(savedState)
        }

        fun handleLifecycleEvent(event: Lifecycle.Event) {
            lifecycleRegistry.handleLifecycleEvent(event)
        }

        fun destroy() {
            handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            viewModelStore.clear()
        }
    }
}
