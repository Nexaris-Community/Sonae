package io.github.nexaris.sonae.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.nexaris.sonae.data.model.Intensity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** アプリの配色モード。緊急時は設定に関わらず専用の高コントラスト配色に切り替わる。 */
enum class ThemeMode(val label: String) {
    SYSTEM("端末に合わせる"),
    LIGHT("ライト"),
    DARK("ダーク"),
    ;

    companion object {
        fun fromName(name: String?): ThemeMode? = entries.firstOrNull { it.name == name }
    }
}

data class AppSettings(
    /** Wolfx の緊急地震速報（予報を含む）を受信する。 */
    val useWolfxEew: Boolean = true,
    /** フォアグラウンドサービスで常時監視する。 */
    val backgroundMonitoring: Boolean = false,
    /** この震度以上が予想される緊急地震速報（予報）を通知する。警報は常に通知。 */
    val eewForecastThreshold: Intensity = Intensity.I4,
    /** この震度以上の地震情報を通知する。 */
    val quakeThreshold: Intensity = Intensity.I3,
    val tsunamiNotification: Boolean = true,
    /** ロック画面上に全画面で警報を表示する。 */
    val fullScreenAlert: Boolean = true,
    /** 平常時に Dynamic Color（壁紙由来の配色）を使う。 */
    val dynamicColor: Boolean = true,
    /** 平常時のライト／ダーク設定。 */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** マイ地域（都道府県名）。緊急地震速報や地震詳細で強調表示する。 */
    val watchedPrefecture: String? = null,
    val disclaimerAccepted: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val USE_WOLFX = booleanPreferencesKey("use_wolfx_eew")
        val BACKGROUND = booleanPreferencesKey("background_monitoring")
        val EEW_THRESHOLD = stringPreferencesKey("eew_forecast_threshold")
        val QUAKE_THRESHOLD = stringPreferencesKey("quake_threshold")
        val TSUNAMI = booleanPreferencesKey("tsunami_notification")
        val FULL_SCREEN = booleanPreferencesKey("full_screen_alert")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val WATCHED_PREFECTURE = stringPreferencesKey("watched_prefecture")
        val DISCLAIMER = booleanPreferencesKey("disclaimer_accepted")
    }

    private val defaults = AppSettings()

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            useWolfxEew = p[Keys.USE_WOLFX] ?: defaults.useWolfxEew,
            backgroundMonitoring = p[Keys.BACKGROUND] ?: defaults.backgroundMonitoring,
            eewForecastThreshold = Intensity.fromName(p[Keys.EEW_THRESHOLD]) ?: defaults.eewForecastThreshold,
            quakeThreshold = Intensity.fromName(p[Keys.QUAKE_THRESHOLD]) ?: defaults.quakeThreshold,
            tsunamiNotification = p[Keys.TSUNAMI] ?: defaults.tsunamiNotification,
            fullScreenAlert = p[Keys.FULL_SCREEN] ?: defaults.fullScreenAlert,
            dynamicColor = p[Keys.DYNAMIC_COLOR] ?: defaults.dynamicColor,
            themeMode = ThemeMode.fromName(p[Keys.THEME_MODE]) ?: defaults.themeMode,
            watchedPrefecture = p[Keys.WATCHED_PREFECTURE]?.takeIf { it.isNotBlank() },
            disclaimerAccepted = p[Keys.DISCLAIMER] ?: defaults.disclaimerAccepted,
        )
    }.distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setUseWolfxEew(value: Boolean) = edit { it[Keys.USE_WOLFX] = value }
    suspend fun setBackgroundMonitoring(value: Boolean) = edit { it[Keys.BACKGROUND] = value }
    suspend fun setEewForecastThreshold(value: Intensity) = edit { it[Keys.EEW_THRESHOLD] = value.name }
    suspend fun setQuakeThreshold(value: Intensity) = edit { it[Keys.QUAKE_THRESHOLD] = value.name }
    suspend fun setTsunamiNotification(value: Boolean) = edit { it[Keys.TSUNAMI] = value }
    suspend fun setFullScreenAlert(value: Boolean) = edit { it[Keys.FULL_SCREEN] = value }
    suspend fun setDynamicColor(value: Boolean) = edit { it[Keys.DYNAMIC_COLOR] = value }
    suspend fun setThemeMode(value: ThemeMode) = edit { it[Keys.THEME_MODE] = value.name }
    suspend fun setWatchedPrefecture(value: String?) = edit {
        if (value.isNullOrBlank()) it.remove(Keys.WATCHED_PREFECTURE) else it[Keys.WATCHED_PREFECTURE] = value
    }
    suspend fun setDisclaimerAccepted(value: Boolean) = edit { it[Keys.DISCLAIMER] = value }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }
}
