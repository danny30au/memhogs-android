package dev.collinsthomas.memhogs

import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.collinsthomas.memhogs.ui.MemhogsApp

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
}
