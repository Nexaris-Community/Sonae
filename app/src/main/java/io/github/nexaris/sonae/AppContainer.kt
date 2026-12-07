package io.github.nexaris.sonae

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import io.github.nexaris.sonae.alert.AlertNotifier
import io.github.nexaris.sonae.data.QuakeRepository
import io.github.nexaris.sonae.data.RealtimeHub
import io.github.nexaris.sonae.data.remote.QuakeApi
import io.github.nexaris.sonae.data.remote.WebSocketSource
import io.github.nexaris.sonae.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.time.Duration

/** 手動 DI コンテナ。アプリ全体で1つだけ生成される。 */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(10))
        .readTimeout(Duration.ofSeconds(20))
        // WebSocket の死活監視。応答がなければ onFailure → 再接続
        .pingInterval(Duration.ofSeconds(30))
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder().header("User-Agent", WebSocketSource.USER_AGENT).build(),
            )
        }
        .build()

    val settings = SettingsRepository(context)
    val api = QuakeApi(httpClient)
    val repository = QuakeRepository(api, appScope)
    val realtime = RealtimeHub(httpClient, repository, settings, appScope)
    val notifier = AlertNotifier(context)

    init {
        notifier.createChannels()
        // ネットワーク復帰時は再接続の待機を打ち切って即座につなぎ直す
        context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = realtime.reconnectNow()
            },
        )
        // リアルタイムイベントを通知へ橋渡しする
        appScope.launch {
            repository.events.collect { event ->
                notifier.handle(event, settings.current())
            }
        }
    }
}
