package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.remote.MessageParser
import io.github.nexaris.sonae.data.remote.QuakeMessage
import io.github.nexaris.sonae.data.remote.SourceState
import io.github.nexaris.sonae.data.remote.WebSocketSource
import io.github.nexaris.sonae.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** 全体の接続状態。 */
enum class ConnectionStatus(val label: String) {
    CONNECTED("リアルタイム受信中"),
    PARTIAL("一部のみ接続中"),
    CONNECTING("接続しています…"),
    OFFLINE("未接続"),
}

/**
 * WebSocket 接続を管理する。画面表示中（Activity）と常時監視（Service）の双方から
 * 参照カウント方式で利用され、利用者がいなくなると切断する。
 */
class RealtimeHub(
    client: OkHttpClient,
    private val repository: QuakeRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val p2p = WebSocketSource(
        name = "P2P地震情報",
        url = P2P_WS_URL,
        client = client,
        scope = scope,
        onMessage = { text -> MessageParser.parseP2P(text)?.let(repository::onRealtimeMessage) },
    )

    private val wolfx = WebSocketSource(
        name = "Wolfx",
        url = WOLFX_WS_URL,
        client = client,
        scope = scope,
        onMessage = { text ->
            MessageParser.parseWolfxEew(text)?.let { repository.onRealtimeMessage(QuakeMessage.Eew(it)) }
        },
    )

    private var users = 0
    private var settingsJob: Job? = null

    val sources: List<WebSocketSource> = listOf(p2p, wolfx)

    val status: StateFlow<ConnectionStatus> = combine(p2p.state, wolfx.state) { a, b ->
        val states = listOf(a, b).filter { it != SourceState.Stopped }
        when {
            states.isEmpty() -> ConnectionStatus.OFFLINE
            states.all { it is SourceState.Connected } -> ConnectionStatus.CONNECTED
            states.any { it is SourceState.Connected } -> ConnectionStatus.PARTIAL
            states.any { it is SourceState.Connecting } -> ConnectionStatus.CONNECTING
            else -> ConnectionStatus.OFFLINE
        }
    }.stateIn(scope, SharingStarted.Eagerly, ConnectionStatus.OFFLINE)

    @Synchronized
    fun acquire() {
        users++
        if (users == 1) startAll()
    }

    @Synchronized
    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) stopAll()
    }

    fun reconnectNow() = sources.forEach { it.reconnectNow() }

    private fun startAll() {
        p2p.start()
        settingsJob = scope.launch {
            settings.settings.map { it.useWolfxEew }.distinctUntilChanged().collect { useWolfx ->
                if (useWolfx) wolfx.start() else wolfx.stop()
            }
        }
    }

    private fun stopAll() {
        settingsJob?.cancel()
        settingsJob = null
        sources.forEach { it.stop() }
    }

    companion object {
        const val P2P_WS_URL = "wss://api.p2pquake.net/v2/ws"
        const val WOLFX_WS_URL = "wss://ws-api.wolfx.jp/jma_eew"
    }
}
