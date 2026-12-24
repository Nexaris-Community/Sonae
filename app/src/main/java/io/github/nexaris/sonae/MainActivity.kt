package io.github.nexaris.sonae

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.nexaris.sonae.data.settings.ThemeMode
import io.github.nexaris.sonae.service.MonitoringService
import io.github.nexaris.sonae.ui.MainViewModel
import io.github.nexaris.sonae.ui.SonaeApp
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import io.github.nexaris.sonae.ui.theme.SonaeTheme
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels { MainViewModel.Factory }
    private var lastRefresh: Instant = Instant.EPOCH

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 結果は設定画面に反映 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (state.settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val useDarkBars = darkTheme || state.emergencyLevel != EmergencyLevel.NONE
            DisposableEffect(useDarkBars) {
                val barStyle = if (useDarkBars) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose {}
            }
            SonaeTheme(
                emergency = state.emergencyLevel,
                dynamicColor = state.settings.dynamicColor,
                darkTheme = darkTheme,
            ) {
                SonaeApp(
                    state = state,
                    viewModel = viewModel,
                    onDisclaimerAccepted = {
                        viewModel.acceptDisclaimer()
                        requestNotificationPermission()
                    },
                )
            }
        }
        // 常時監視が有効なら（再起動後などに）サービスを確実に動かす
        lifecycleScope.launch {
            if (appContainer.settings.current().backgroundMonitoring) MonitoringService.start(this@MainActivity)
        }
    }

    override fun onStart() {
        super.onStart()
        // 画面表示中は WebSocket で受信する
        appContainer.realtime.acquire()
        if (Duration.between(lastRefresh, Instant.now()) > Duration.ofSeconds(60)) {
            lastRefresh = Instant.now()
            lifecycleScope.launch { appContainer.repository.refresh() }
        }
    }

    override fun onStop() {
        appContainer.realtime.release()
        super.onStop()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
