package io.github.nexaris.sonae.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.nexaris.sonae.appContainer
import io.github.nexaris.sonae.data.ConnectionStatus
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewArea
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.remote.QuakeMessage
import io.github.nexaris.sonae.data.settings.AppSettings
import io.github.nexaris.sonae.data.settings.ThemeMode
import io.github.nexaris.sonae.service.MonitoringService
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

data class MainUiState(
    val earthquakes: List<Earthquake> = emptyList(),
    val activeEew: List<EewAlert> = emptyList(),
    val tsunami: TsunamiInfo? = null,
    val connection: ConnectionStatus = ConnectionStatus.OFFLINE,
    val lastUpdated: Instant? = null,
    val refreshing: Boolean = false,
    val error: String? = null,
    val settings: AppSettings = AppSettings(),
    val settingsLoaded: Boolean = false,
) {
    val emergencyLevel: EmergencyLevel get() = emergencyLevelOf(activeEew, tsunami)
    val hasTestAlert: Boolean
        get() = activeEew.any { it.source == EewSource.TEST } ||
            (tsunami?.id?.startsWith("TEST-") == true)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer

    private data class Status(
        val connection: ConnectionStatus,
        val lastUpdated: Instant?,
        val refreshing: Boolean,
        val error: String?,
    )

    private val status = combine(
        container.realtime.status,
        container.repository.lastUpdated,
        container.repository.refreshing,
        container.repository.lastError,
    ) { c, u, r, e -> Status(c, u, r, e) }

    val uiState: StateFlow<MainUiState> = combine(
        container.repository.earthquakes,
        container.repository.activeEew,
        container.repository.tsunami,
        status,
        container.settings.settings,
    ) { quakes, eew, tsunami, st, settings ->
        MainUiState(
            earthquakes = quakes,
            activeEew = eew,
            tsunami = tsunami,
            connection = st.connection,
            lastUpdated = st.lastUpdated,
            refreshing = st.refreshing,
            error = st.error,
            settings = settings,
            settingsLoaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState())

    fun refresh() {
        container.realtime.reconnectNow()
        viewModelScope.launch { container.repository.refresh() }
    }

    fun acceptDisclaimer() = viewModelScope.launch { container.settings.setDisclaimerAccepted(true) }
    fun setUseWolfx(value: Boolean) = viewModelScope.launch { container.settings.setUseWolfxEew(value) }
    fun setEewThreshold(value: Intensity) = viewModelScope.launch { container.settings.setEewForecastThreshold(value) }
    fun setQuakeThreshold(value: Intensity) = viewModelScope.launch { container.settings.setQuakeThreshold(value) }
    fun setTsunamiNotification(value: Boolean) = viewModelScope.launch { container.settings.setTsunamiNotification(value) }
    fun setFullScreenAlert(value: Boolean) = viewModelScope.launch { container.settings.setFullScreenAlert(value) }
    fun setDynamicColor(value: Boolean) = viewModelScope.launch { container.settings.setDynamicColor(value) }
    fun setThemeMode(value: ThemeMode) = viewModelScope.launch { container.settings.setThemeMode(value) }
    fun setWatchedPrefecture(value: String?) = viewModelScope.launch { container.settings.setWatchedPrefecture(value) }

    fun setBackgroundMonitoring(value: Boolean) = viewModelScope.launch {
        container.settings.setBackgroundMonitoring(value)
        val context = getApplication<Application>()
        if (value) MonitoringService.start(context) else MonitoringService.stop(context)
    }

    /** 通知・全画面表示・緊急時テーマの動作確認用に、テスト用の緊急地震速報（警報）を発生させる。 */
    fun sendTestAlert() {
        val now = Instant.now()
        val alert = EewAlert(
            eventId = "TEST-${now.toEpochMilli()}",
            serial = 1,
            source = EewSource.TEST,
            issuedAt = now,
            originTime = now.minusSeconds(5),
            hypocenter = Hypocenter("テスト震源（訓練）", 35.6, 139.8, 40, 6.8),
            maxIntensity = Intensity.I6L,
            isWarning = true,
            isFinal = false,
            isCancelled = false,
            isAssumption = false,
            isTraining = false,
            areas = listOf(
                EewArea("テスト地域A", null, Intensity.I6L, Intensity.I6U, now.plusSeconds(15), true, false),
                EewArea("テスト地域B", null, Intensity.I5U, Intensity.I6L, now.plusSeconds(25), true, false),
                EewArea("テスト地域C", null, Intensity.I5L, Intensity.I5U, now.plusSeconds(40), true, false),
            ),
        )
        container.repository.onRealtimeMessage(QuakeMessage.Eew(alert))
    }

    /** 通知・全画面表示・緊急時テーマ（大津波警報の紫配色）の確認用にテスト津波警報を発生させる。 */
    fun sendTestTsunamiAlert() {
        val now = Instant.now()
        val info = TsunamiInfo(
            id = "TEST-TSUNAMI-${now.toEpochMilli()}",
            issuedAt = now,
            cancelled = false,
            areas = listOf(
                TsunamiArea("テスト沿岸A（訓練）", TsunamiGrade.MAJOR_WARNING, true, null, "10m超"),
                TsunamiArea("テスト沿岸B（訓練）", TsunamiGrade.WARNING, false, "第1波 まもなく", "3m"),
                TsunamiArea("テスト沿岸C（訓練）", TsunamiGrade.WATCH, false, "第1波 確認中", "1m"),
            ),
        )
        container.repository.onRealtimeMessage(QuakeMessage.Tsunami(info))
    }

    /** 表示中のテスト警報（緊急地震速報・津波警報）を手動で解除する。 */
    fun clearTestAlerts() {
        container.repository.clearTestAlerts()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!)
            }
        }
    }
}
