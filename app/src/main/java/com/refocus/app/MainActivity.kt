package com.refocus.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.NotificationHelper
import com.refocus.app.core.RefocusAccessibilityService
import com.refocus.app.ui.AppRoot
import com.refocus.app.ui.AppViewModel
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == AppViewModel.SHIZUKU_REQUEST_CODE) {
            lifecycleScope.launch {
                GuardEngine.onShizukuPermissionResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        GuardEngine.init(applicationContext)
        NotificationHelper.init(applicationContext)
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }
        viewModel.onNewIntent(intent)
        setContent {
            AppRoot(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.onNewIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        super.onDestroy()
    }
}
