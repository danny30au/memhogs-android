package dev.collinsthomas.memhogs

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.collinsthomas.memhogs.shizuku.SHIZUKU_PACKAGE
import dev.collinsthomas.memhogs.ui.MemhogsApp

private const val TAG = "MainActivity"
private const val SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"

class MainActivity : ComponentActivity() {

    private val viewModel: MemhogsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            MemhogsApp(
                state = state,
                onRefresh = viewModel::refresh,
                onRequestPermission = viewModel::requestPermission,
                onOpenShizuku = ::openShizuku,
                onGetShizuku = ::getShizukuFromGitHub,
                onReclaim = viewModel::reclaimBackgroundMemory,
                onForceStop = viewModel::forceStop,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume(animationsEnabled = animationsEnabled())
    }

    private fun animationsEnabled(): Boolean =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) {
            startActivitySafely(launch)
        } else {
            getShizukuFromGitHub()
        }
    }

    private fun getShizukuFromGitHub() {
        startActivitySafely(Intent(Intent.ACTION_VIEW, SHIZUKU_RELEASES_URL.toUri()))
    }

    private fun startActivitySafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity available for intent: ${intent.action}", e)
        }
    }
}
