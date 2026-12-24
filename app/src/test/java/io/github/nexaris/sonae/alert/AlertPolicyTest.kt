package io.github.nexaris.sonae.alert

import io.github.nexaris.sonae.alert.AlertPolicy.EewDecision
import io.github.nexaris.sonae.data.TestData.T0
import io.github.nexaris.sonae.data.TestData.eew
import io.github.nexaris.sonae.data.TestData.quake
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertPolicyTest {
    private val settings = AppSettings(eewForecastThreshold = Intensity.I4, quakeThreshold = Intensity.I3)

    @Test
    fun eewWarningIsAlwaysNotified() {
        val s = settings.copy(eewForecastThreshold = Intensity.I6L)
        assertEquals(EewDecision.WARNING, AlertPolicy.decideEew(eew(warning = true, max = Intensity.I2), s, false))
    }

    @Test
    fun eewForecastRespectsThreshold() {
        assertEquals(EewDecision.NONE, AlertPolicy.decideEew(eew(max = Intensity.I3), settings, false))
        assertEquals(EewDecision.FORECAST, AlertPolicy.decideEew(eew(max = Intensity.I4), settings, false))
        // 一度通知したイベントの続報は、しきい値未満でも通知を更新する
        assertEquals(EewDecision.FORECAST, AlertPolicy.decideEew(eew(max = Intensity.I3), settings, true))
    }

    @Test
    fun cancellationOnlyForNotifiedEvents() {
        assertEquals(EewDecision.NONE, AlertPolicy.decideEew(eew(cancelled = true), settings, false))
        assertEquals(EewDecision.CANCEL, AlertPolicy.decideEew(eew(cancelled = true), settings, true))
        assertEquals(EewDecision.NONE, AlertPolicy.decideEew(eew(training = true, warning = true), settings, false))
    }

    @Test
    fun quakeNotificationRespectsThresholdAndAge() {
        assertTrue(AlertPolicy.shouldNotifyQuake(quake(max = Intensity.I3), settings, T0))
        assertFalse(AlertPolicy.shouldNotifyQuake(quake(max = Intensity.I2), settings, T0))
        assertFalse(
            "1時間以上前の地震は通知しない",
            AlertPolicy.shouldNotifyQuake(quake(max = Intensity.I5L), settings, T0.plusSeconds(7200)),
        )
    }

    @Test
    fun tsunamiReleaseNotifiedOnlyAfterActiveForecast() {
        val active = TsunamiInfo("1", T0, false, listOf(TsunamiArea("相模湾・三浦半島", TsunamiGrade.WARNING, false, null, "3m")))
        val released = TsunamiInfo("2", T0, true, emptyList())
        assertTrue(AlertPolicy.shouldNotifyTsunami(active, null, settings))
        assertTrue(AlertPolicy.shouldNotifyTsunami(released, active, settings))
        assertFalse(AlertPolicy.shouldNotifyTsunami(released, null, settings))
        assertFalse(AlertPolicy.shouldNotifyTsunami(active, null, settings.copy(tsunamiNotification = false)))
        assertTrue(AlertPolicy.isTsunamiEmergency(active))
    }
}
