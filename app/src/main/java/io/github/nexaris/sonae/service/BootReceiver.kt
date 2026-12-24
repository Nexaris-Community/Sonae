package io.github.nexaris.sonae.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.nexaris.sonae.appContainer
import kotlinx.coroutines.launch

/** 端末の再起動・アプリ更新後に、常時監視が有効なら自動で再開する。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        val container = context.appContainer
        container.appScope.launch {
            try {
                if (container.settings.current().backgroundMonitoring) {
                    MonitoringService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
