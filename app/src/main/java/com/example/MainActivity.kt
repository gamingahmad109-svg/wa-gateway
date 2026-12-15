package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.ui.MainAppScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.wagateway.SilentNotificationHelper
import com.example.wagateway.WaGatewayViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: WaGatewayViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* User choice handled gracefully by SilentNotificationHelper.canPostNotifications */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SilentNotificationHelper.ensureChannel(this)
        requestNotificationPermissionIfNeeded()
        handleDeepLinkIntent(intent)

        setContent {
            MyApplicationTheme {
                MainAppScreen(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent == null) return
        val openSilent = intent.getBooleanExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_INBOX, false)
        val chatJid = intent.getStringExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_CHAT_JID)
        if (openSilent || !chatJid.isNullOrBlank()) {
            viewModel.openSilentFromExternal(chatJid)
            // Clear extras so configuration changes do not re-trigger navigation
            intent.removeExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_INBOX)
            intent.removeExtra(SilentNotificationHelper.EXTRA_OPEN_SILENT_CHAT_JID)
        }
    }
}
