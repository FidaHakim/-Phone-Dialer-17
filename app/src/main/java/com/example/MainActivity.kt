package com.example

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope

import com.example.localcall.LocalCallIpc
import com.example.telecom.TelecomCallBridge
import com.example.telecom.isAlive
import com.example.ui.DialerAppRoot
import com.example.ui.DialerViewModel
import com.example.ui.enableHighestRefreshRate
import com.example.ui.theme.AiDialerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: DialerViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }

        enableHighestRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        viewModel = ViewModelProvider(this)[DialerViewModel::class.java]
        if (isWakeCallIntent(intent)) {
            applyCallScreenWakeFlags(true)
        }
        handleDialIntent(intent)

        setContent {
            AiDialerTheme {
                DialerAppRoot(viewModel = viewModel)
            }
        }

        // Keep window background simple white; DialerAppRoot reports fully drawn and kicks off post-frame work after frame 1
        window.decorView.post {
            window.setBackgroundDrawable(ColorDrawable(Color.WHITE))
        }

        // Wake and display over lock screen ONLY while an incoming/active cellular or local call is alive
        var lastCallPresent: Boolean? = null
        lifecycleScope.launch {
            combine(
                TelecomCallBridge.snapshot,
                viewModel.incomingCall,
                viewModel.activeCall
            ) { snap, incoming, active ->
                snap.isAlive() || incoming != null || active != null
            }.collect { activeCallPresent ->
                if (activeCallPresent == lastCallPresent) return@collect
                lastCallPresent = activeCallPresent
                applyCallScreenWakeFlags(activeCallPresent)
            }
        }
    }

    private fun isWakeCallIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == LocalCallIpc.ACTION_OPEN_LOCAL_CALL ||
            action == LocalCallIpc.ACTION_ANSWER_LOCAL_CALL
    }

    @Suppress("DEPRECATION")
    private fun applyCallScreenWakeFlags(activeCallPresent: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(activeCallPresent)
            setTurnScreenOn(activeCallPresent)
        }
        val lockFlags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        if (activeCallPresent) {
            window.addFlags(lockFlags)
        } else {
            window.clearFlags(lockFlags)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level == TRIM_MEMORY_RUNNING_CRITICAL ||
                level == TRIM_MEMORY_RUNNING_LOW ||
                level >= TRIM_MEMORY_COMPLETE -> {
                com.example.ui.components.ContactPhotoCache.trimAll()
                com.example.ui.components.trimContactPosterCache()
            }
            level >= TRIM_MEMORY_UI_HIDDEN || level == TRIM_MEMORY_RUNNING_MODERATE -> {
                com.example.ui.components.ContactPhotoCache.trimHalf()
                com.example.ui.components.trimContactPosterCacheHalf()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableHighestRefreshRate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableHighestRefreshRate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        enableHighestRefreshRate()
        if (isWakeCallIntent(intent)) {
            applyCallScreenWakeFlags(true)
        }
        handleDialIntent(intent)
    }

    private fun handleDialIntent(intent: Intent?) {
        when (intent?.action) {
            LocalCallIpc.ACTION_OPEN_LOCAL_CALL -> {
                val peerName = intent.getStringExtra(LocalCallIpc.KEY_PEER_NAME).orEmpty()
                val phoneNumber = intent.getStringExtra(LocalCallIpc.KEY_PHONE_NUMBER).orEmpty()
                val transportName = intent.getStringExtra(LocalCallIpc.KEY_TRANSPORT).orEmpty()
                viewModel.openIncomingLocalCallFromIntent(peerName, phoneNumber, transportName)
                return
            }

            LocalCallIpc.ACTION_ANSWER_LOCAL_CALL -> {
                viewModel.answerIncomingLocalCallFromNotification()
                return
            }
        }
        val data = intent?.data
        if (data?.scheme == "tel") {
            val number = data.schemeSpecificPart.orEmpty()
            if (number.isNotBlank()) {
                viewModel.setDialDigits(number)
            }
        }
    }
}
