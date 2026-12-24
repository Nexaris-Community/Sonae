package io.github.nexaris.sonae.alert

import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.QuakeInfoType
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.settings.AppSettings
import java.time.Duration
import java.time.Instant

/** 通知するかどうか・どの重要度で通知するかを決める（Android 非依存の純粋なロジック）。 */
object AlertPolicy {

    enum class EewDecision {
        /** 通知しない。 */
        NONE,

        /** 予報として通知（または既存通知を更新）。 */
        FORECAST,

        /** 警報として通知（警報音・全画面表示）。 */
        WARNING,

        /** 既に通知済みのイベントの取消。 */
        CANCEL,
    }

    fun decideEew(alert: EewAlert, settings: AppSettings, alreadyNotified: Boolean): EewDecision = when {
        alert.isTraining -> EewDecision.NONE
        alert.isCancelled -> if (alreadyNotified) EewDecision.CANCEL else EewDecision.NONE
        alert.warningIssued -> EewDecision.WARNING
        alreadyNotified -> EewDecision.FORECAST
        alert.maxIntensity.rank >= settings.eewForecastThreshold.rank -> EewDecision.FORECAST
        else -> EewDecision.NONE
    }

    /** 震度を含む地震情報が、しきい値以上かつ直近のものであれば通知する。 */
    fun shouldNotifyQuake(eq: Earthquake, settings: AppSettings, now: Instant): Boolean {
        if (eq.infoType == QuakeInfoType.FOREIGN) return eq.domesticTsunami.isConcern
        val time = eq.originTime ?: eq.issuedAt ?: return false
        if (Duration.between(time, now) > Duration.ofMinutes(60)) return false
        return eq.maxIntensity.rank >= settings.quakeThreshold.rank
    }

    fun shouldNotifyTsunami(info: TsunamiInfo, previous: TsunamiInfo?, settings: AppSettings): Boolean {
        if (!settings.tsunamiNotification) return false
        // 解除は、直前に有効な津波予報があった場合のみ通知する
        if (!info.isActive) return previous?.isActive == true
        return true
    }

    /** 全画面表示を行うべき津波予報か（津波警報以上）。 */
    fun isTsunamiEmergency(info: TsunamiInfo): Boolean = (info.highestGrade?.severity ?: 0) >= 2
}
