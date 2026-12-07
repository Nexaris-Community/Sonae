package io.github.nexaris.sonae.service

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.nexaris.sonae.alert.AlertNotifier
import io.github.nexaris.sonae.appContainer
import io.github.nexaris.sonae.util.JstTime
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * サーバー不要で緊急速報を受信し続けるためのフォアグラウンドサービス。
 *
 * 常駐通知を表示しつつ WebSocket 接続を維持する。受信したイベントは
 * [io.github.nexaris.sonae.AppContainer] 経由で通知される。
 */
class MonitoringService : LifecycleService() {
    private var acquired = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val container = appContainer
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(
                this,
                AlertNotifier.MONITOR_ID,
                container.notifier.monitorNotification("接続しています…"),
                type,
            )
        } catch (e: Exception) {
            // Android 12 以降のバックグラウンド起動制限などで開始できない場合
            Log.w(TAG, "startForeground failed", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!acquired) {
            acquired = true
            container.realtime.acquire()
            lifecycleScope.launch { container.repository.refresh() }
            lifecycleScope.launch {
                combine(container.realtime.status, container.repository.lastUpdated) { status, updated ->
                    "${status.label}・最終受信 ${JstTime.clock(updated)}"
                }.collect { text ->
                    val nm = getSystemService(android.app.NotificationManager::class.java)
                    if (container.notifier.hasPostPermission()) {
                        nm.notify(AlertNotifier.MONITOR_ID, container.notifier.monitorNotification(text))
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (acquired) {
            appContainer.realtime.release()
            acquired = false
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MonitoringService"
        private const val ACTION_STOP = "io.github.nexaris.sonae.action.STOP_MONITORING"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, MonitoringService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitoringService::class.java))
        }
    }
}
