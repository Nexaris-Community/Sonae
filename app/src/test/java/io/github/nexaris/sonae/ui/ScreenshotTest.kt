package io.github.nexaris.sonae.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nexaris.sonae.Fixtures
import io.github.nexaris.sonae.SonaeApplication
import io.github.nexaris.sonae.data.ConnectionStatus
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewArea
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.remote.EarthquakeMerger
import io.github.nexaris.sonae.data.remote.MessageParser
import io.github.nexaris.sonae.data.remote.QuakeMessage
import io.github.nexaris.sonae.data.settings.AppSettings
import io.github.nexaris.sonae.ui.alert.AlertScreen
import io.github.nexaris.sonae.ui.history.HistoryScreen
import io.github.nexaris.sonae.ui.home.HomeScreen
import io.github.nexaris.sonae.ui.settings.SettingsScreen
import io.github.nexaris.sonae.ui.theme.SonaeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/**
 * 主要画面を Robolectric（ネイティブグラフィックス）で描画し、PNG として保存するスクリーンショットテスト。
 * 出力先: app/build/screenshots/
 * 描画時に例外が出ないこと（レイアウト・テーマの退行がないこと）の確認を兼ねる。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = SonaeApplication::class)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val quakes = EarthquakeMerger.merge(
        emptyList(),
        MessageParser.parseP2PArray(Fixtures.read("p2p_history_551.json"))
            .filterIsInstance<QuakeMessage.Quake>().map { it.earthquake },
    )

    private val baseState = MainUiState(
        earthquakes = quakes,
        connection = ConnectionStatus.CONNECTED,
        lastUpdated = Instant.now(),
        settings = AppSettings(disclaimerAccepted = true),
        settingsLoaded = true,
    )

    private fun eewWarning(): EewAlert {
        val now = Instant.now()
        return EewAlert(
            eventId = "20261207120000",
            serial = 4,
            source = EewSource.WOLFX,
            issuedAt = now,
            originTime = now.minusSeconds(12),
            hypocenter = Hypocenter("千葉県北西部", 35.7, 140.1, 40, 6.9),
            maxIntensity = Intensity.I6L,
            isWarning = true,
            isFinal = false,
            isCancelled = false,
            isAssumption = false,
            isTraining = false,
            areas = listOf(
                EewArea("千葉県北西部", "千葉", Intensity.I6L, Intensity.I6U, null, true, true),
                EewArea("東京都23区", "東京", Intensity.I5U, Intensity.I6L, now.plusSeconds(8), true, false),
                EewArea("神奈川県東部", "神奈川", Intensity.I5L, Intensity.I5U, now.plusSeconds(15), true, false),
                EewArea("埼玉県南部", "埼玉", Intensity.I5L, Intensity.I5U, now.plusSeconds(13), true, false),
            ),
        )
    }

    private fun majorTsunami() = TsunamiInfo(
        id = "t1",
        issuedAt = Instant.now(),
        cancelled = false,
        areas = listOf(
            TsunamiArea("岩手県", TsunamiGrade.MAJOR_WARNING, true, null, "10m超"),
            TsunamiArea("宮城県", TsunamiGrade.MAJOR_WARNING, false, "第1波 12月7日 15:10頃", "10m超"),
            TsunamiArea("福島県", TsunamiGrade.WARNING, false, "第1波 12月7日 15:20頃", "3m"),
            TsunamiArea("千葉県九十九里・外房", TsunamiGrade.WATCH, false, null, "1m"),
        ),
    )

    private fun capture(name: String, content: @Composable () -> Unit) {
        compose.setContent(content)
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun homeCalm() = capture("home_calm") {
        SonaeTheme(dynamicColor = false, darkTheme = false) {
            HomeScreen(baseState, WindowInsets(0, 0, 0, 0), {}, {}, {}, {})
        }
    }

    @Test
    fun homeEewWarning() {
        val state = baseState.copy(activeEew = listOf(eewWarning()))
        capture("home_eew_warning") {
            SonaeTheme(emergency = state.emergencyLevel, dynamicColor = false, darkTheme = false) {
                HomeScreen(state, WindowInsets(0, 0, 0, 0), {}, {}, {}, {})
            }
        }
    }

    @Test
    fun homeMajorTsunami() {
        val state = baseState.copy(tsunami = majorTsunami())
        capture("home_major_tsunami") {
            SonaeTheme(emergency = state.emergencyLevel, dynamicColor = false, darkTheme = false) {
                HomeScreen(state, WindowInsets(0, 0, 0, 0), {}, {}, {}, {})
            }
        }
    }

    @Test
    fun history() = capture("history") {
        SonaeTheme(dynamicColor = false, darkTheme = true) {
            HistoryScreen(baseState, WindowInsets(0, 0, 0, 0), {}, {})
        }
    }

    @Test
    fun fullScreenAlert() = capture("alert_fullscreen") {
        SonaeTheme(emergency = io.github.nexaris.sonae.ui.theme.EmergencyLevel.EEW_WARNING, dynamicColor = false) {
            AlertScreen(listOf(eewWarning()), null, {}, {})
        }
    }

    @Test
    fun settings() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        capture("settings") {
            SonaeTheme(dynamicColor = false, darkTheme = false) {
                SettingsScreen(baseState, vm, WindowInsets(0, 0, 0, 0), {})
            }
        }
    }

    @Test
    @Config(qualifiers = "w1000dp-h700dp-xhdpi")
    fun tabletWithNavigationRail() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        capture("tablet_home") {
            SonaeTheme(dynamicColor = false, darkTheme = false) {
                SonaeApp(baseState, vm, onDisclaimerAccepted = {})
            }
        }
    }
}
