package com.gaiaframework.code.android

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.speech.AndroidSpeechDevice
import com.gaiaframework.code.android.core.data.storage.GrantStore
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.domain.Appearance
import com.gaiaframework.code.android.feature.auth.PairingViewModel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel

class MainActivity : ComponentActivity() {
    private var interaction: (() -> Unit)? = null

    override fun onUserInteraction() {
        super.onUserInteraction()
        interaction?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        val keyguard = applicationContext.getSystemService(KeyguardManager::class.java)
        val vault = GrantStore(getSharedPreferences("navigation", MODE_PRIVATE)) { keyguard?.isDeviceLocked != false }
        setContent {
            val workbench = viewModel { WorkbenchViewModel(HttpConnections, AndroidSpeechDevice(applicationContext)) }
            interaction = workbench.pairing::interaction
            val pairing = viewModel { PairingViewModel(vault, HttpConnections) }
            val speech by requireNotNull(workbench.speech).state.collectAsStateWithLifecycle()
            val workspace by workbench.state.collectAsStateWithLifecycle()
            val approving = workspace.approval != null
            androidx.compose.runtime.DisposableEffect(approving) {
                if (approving) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                onDispose { if (approving) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            }
            val dark =
                when (speech.preferences.appearance) {
                    Appearance.SYSTEM -> isSystemInDarkTheme()
                    Appearance.DARK -> true
                    Appearance.LIGHT -> false
                }
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
            AppTheme(dark) { CodeApp(workbench, pairing) }
        }
    }
}
