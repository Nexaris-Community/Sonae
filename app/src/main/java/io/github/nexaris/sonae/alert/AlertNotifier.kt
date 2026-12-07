package io.github.nexaris.sonae.alert

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.nexaris.sonae.MainActivity
import io.github.nexaris.sonae.R
import io.github.nexaris.sonae.data.AlertEvent
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.settings.AppSettings
import io.github.nexaris.sonae.ui.alert.AlertActivity
import io.github.nexaris.sonae.util.JstTime
import java.time.Instant

/**
 * 通知チャネルの作成と、緊急地震速報・津波予報・地震情報の通知を担当する。
 *
 * 同じイベントの続報は同じ通知IDで上書きし、通知が乱立しないようにする。
 */
class AlertNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private val notifiedEew = LinkedHashSet<String>()

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannelGroups(
            listOf(
                NotificationChannelGroup(GROUP_EMERGENCY, "緊急情報"),
                NotificationChannelGroup(GROUP_INFO, "情報・その他"),
            ),
        )
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channels = listOf(
            NotificationChannel(CH_EEW_WARNING, "緊急地震速報（警報）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "強い揺れが予想される場合の緊急地震速報。アラーム音で通知します。"
                group = GROUP_EMERGENCY
                setSound(alarmSound, alarmAttributes)
                enableVibration(true)
                vibrationPattern = EMERGENCY_VIBRATION
                enableLights(true)
                lightColor = Color.RED
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CH_EEW_FORECAST, "緊急地震速報（予報）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "設定した震度以上が予想される緊急地震速報（予報）。"
                group = GROUP_EMERGENCY
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CH_TSUNAMI, "津波警報・注意報", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "大津波警報・津波警報・津波注意報の発表と解除。"
                group = GROUP_EMERGENCY
                setSound(alarmSound, alarmAttributes)
                enableVibration(true)
                vibrationPattern = EMERGENCY_VIBRATION
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CH_QUAKE, "地震情報", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "発生した地震の震度・震源の情報。"
                group = GROUP_INFO
            },
            NotificationChannel(CH_MONITOR, "常時監視", NotificationManager.IMPORTANCE_MIN).apply {
                description = "バックグラウンドで受信を続けていることを示す常駐通知。"
                group = GROUP_INFO
                setShowBadge(false)
            },
        )
        nm.createNotificationChannels(channels)
    }

    fun handle(event: AlertEvent, settings: AppSettings, now: Instant = Instant.now()) {
        when (event) {
            is AlertEvent.Eew -> handleEew(event, settings)
            is AlertEvent.Quake -> if (AlertPolicy.shouldNotifyQuake(event.earthquake, settings, now)) {
                notifyQuake(event.earthquake)
            }
            is AlertEvent.Tsunami -> if (AlertPolicy.shouldNotifyTsunami(event.info, event.previous, settings)) {
                notifyTsunami(event.info, settings)
            }
        }
    }

    private fun handleEew(event: AlertEvent.Eew, settings: AppSettings) {
        val alert = event.alert
        val already = alert.eventId in notifiedEew
        val decision = AlertPolicy.decideEew(alert, settings, already)
        if (decision == AlertPolicy.EewDecision.NONE) return
        // 初回・警報への切替・震度の引き上げ時のみ音を鳴らす。それ以外の続報は静かに更新。
        val alertAgain = !already || event.escalated
        notifyEew(alert, decision, alertAgain, settings.fullScreenAlert)
        notifiedEew += alert.eventId
        while (notifiedEew.size > 50) notifiedEew.remove(notifiedEew.first())
    }

    fun notifyEew(
        alert: EewAlert,
        decision: AlertPolicy.EewDecision,
        alertAgain: Boolean,
        fullScreen: Boolean,
    ) {
        val isWarning = decision == AlertPolicy.EewDecision.WARNING
        val channel = if (isWarning) CH_EEW_WARNING else CH_EEW_FORECAST
        val title = when (decision) {
            AlertPolicy.EewDecision.CANCEL -> "緊急地震速報は取り消されました"
            else -> buildString {
                append(alert.title)
                if (alert.source == EewSource.TEST) append("【テスト】")
            }
        }
        val hypo = alert.hypocenter
        val text = if (decision == AlertPolicy.EewDecision.CANCEL) {
            "${hypo.name ?: "震源不明"}の緊急地震速報は取り消されました。"
        } else {
            "${hypo.name ?: "震源不明"}で地震 予想最大${alert.maxIntensity.displayName}"
        }
        val bigText = buildString {
            append(text)
            append("\n").append(hypo.magnitudeText).append(" / ").append(hypo.depthText)
            if (isWarning) append("\n強い揺れに警戒してください。身の安全を確保してください。")
            val areas = alert.areas.take(6).joinToString("、") { it.name }
            if (areas.isNotBlank()) append("\n対象地域: ").append(areas)
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_quake)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setCategory(if (isWarning) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (isWarning) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(if (isWarning) 0xFFD32F2F.toInt() else 0xFFF57C00.toInt())
            .setColorized(isWarning)
            .setOnlyAlertOnce(!alertAgain)
            .setAutoCancel(true)
            .setWhen(alert.issuedAt?.toEpochMilli() ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setTimeoutAfter(EEW_TIMEOUT_MS)
            .setContentIntent(mainActivityIntent())
        if (isWarning && fullScreen && canUseFullScreenIntent()) {
            builder.setFullScreenIntent(alertActivityIntent(), true)
        }
        post(eewNotificationId(alert.eventId), builder.build())
    }

    private fun notifyQuake(eq: Earthquake) {
        val title = "${eq.infoType.label}：最大${eq.maxIntensity.displayName}"
        val text = buildString {
            append(eq.hypocenter.name ?: "震源調査中")
            eq.hypocenter.magnitude?.let { append(" ").append(eq.hypocenter.magnitudeText) }
            append("（").append(JstTime.format(eq.originTime)).append("頃）")
        }
        val bigText = buildString {
            append(text)
            append("\n").append(eq.domesticTsunami.label)
            val top = eq.points.take(5).joinToString("、") { "${it.address}(${it.intensity.label})" }
            if (top.isNotBlank()) append("\n").append(top)
        }
        val n = NotificationCompat.Builder(context, CH_QUAKE)
            .setSmallIcon(R.drawable.ic_stat_quake)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setWhen(eq.originTime?.toEpochMilli() ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(mainActivityIntent())
            .build()
        post(QUAKE_ID_BASE + (eq.groupKey.hashCode() and 0xFFFF), n)
    }

    private fun notifyTsunami(info: TsunamiInfo, settings: AppSettings) {
        val grade = info.highestGrade
        val title = when {
            !info.isActive -> "津波警報・注意報は解除されました"
            grade == TsunamiGrade.MAJOR_WARNING -> "大津波警報が発表されました"
            grade == TsunamiGrade.WARNING -> "津波警報が発表されました"
            grade == TsunamiGrade.WATCH -> "津波注意報が発表されました"
            else -> "津波予報が発表されました"
        }
        val text = if (!info.isActive) {
            "現在、津波警報・注意報は発表されていません。"
        } else {
            info.areas.groupBy { it.grade }.entries.sortedByDescending { it.key.severity }
                .joinToString("\n") { (g, areas) -> "【${g.label}】" + areas.joinToString("、") { it.name } }
        }
        val emergency = info.isActive && AlertPolicy.isTsunamiEmergency(info)
        val builder = NotificationCompat.Builder(context, CH_TSUNAMI)
            .setSmallIcon(R.drawable.ic_stat_tsunami)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull())
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    if (emergency) "$text\n海岸や川の河口付近から直ちに離れ、高台や避難ビルなど安全な場所へ避難してください。" else text,
                ),
            )
            .setCategory(if (emergency) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (emergency) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(
                when (grade) {
                    TsunamiGrade.MAJOR_WARNING -> 0xFFC800FF.toInt()
                    TsunamiGrade.WARNING -> 0xFFFF2800.toInt()
                    else -> 0xFFFAF500.toInt()
                },
            )
            .setColorized(emergency)
            .setAutoCancel(true)
            .setContentIntent(mainActivityIntent())
        if (emergency && settings.fullScreenAlert && canUseFullScreenIntent()) {
            builder.setFullScreenIntent(alertActivityIntent(), true)
        }
        post(TSUNAMI_ID, builder.build())
    }

    fun monitorNotification(statusText: String): Notification =
        NotificationCompat.Builder(context, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_quake)
            .setContentTitle("地震・津波情報を監視中")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(mainActivityIntent())
            .build()

    fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        } else {
            true
        }

    fun hasPostPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun post(id: Int, notification: Notification) {
        if (!hasPostPermission()) return
        manager.notify(id, notification)
    }

    private fun mainActivityIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun alertActivityIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        1,
        Intent(context, AlertActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CH_EEW_WARNING = "eew_warning"
        const val CH_EEW_FORECAST = "eew_forecast"
        const val CH_TSUNAMI = "tsunami"
        const val CH_QUAKE = "quake_info"
        const val CH_MONITOR = "monitor"
        private const val GROUP_EMERGENCY = "emergency"
        private const val GROUP_INFO = "info"

        const val MONITOR_ID = 1
        const val TSUNAMI_ID = 2
        private const val EEW_ID_BASE = 0x10000
        private const val QUAKE_ID_BASE = 0x20000
        private const val EEW_TIMEOUT_MS = 10 * 60 * 1000L
        private val EMERGENCY_VIBRATION = longArrayOf(0, 600, 200, 600, 200, 600, 200, 1200)

        fun eewNotificationId(eventId: String): Int = EEW_ID_BASE + (eventId.hashCode() and 0xFFFF)
    }
}
