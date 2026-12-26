package com.gaiaframework.code.android

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gaiaframework.code.android.core.data.GrantStore
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.designsystem.AppTheme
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
        val vault = GrantStore(getSharedPreferences("navigation", MODE_PRIVATE))
        setContent {
            val workbench = viewModel { WorkbenchViewModel(HttpConnections) }
            interaction = workbench.pairing::interaction
            val pairing = viewModel { PairingViewModel(vault, HttpConnections) }
            AppTheme { CodeApp(workbench, pairing) }
        }
    }
}
