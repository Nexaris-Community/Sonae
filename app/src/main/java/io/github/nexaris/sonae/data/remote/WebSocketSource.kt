package io.github.nexaris.sonae.data.remote

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant
import kotlin.coroutines.resume

/** WebSocket 接続の状態。 */
sealed interface SourceState {
    data object Stopped : SourceState
    data object Connecting : SourceState
    data class Connected(val since: Instant) : SourceState
    data class Waiting(val retryAt: Instant, val reason: String?) : SourceState
}

/**
 * 自動再接続する WebSocket 接続。
 *
 * - P2P地震情報は約10分ごとにサーバー側から切断されるため、切断後は即座に再接続する。
 * - 接続に失敗した場合は指数バックオフ（1秒〜60秒）で再試行する。
 * - [reconnectNow] で待機中の再試行を即座に実行できる（ネットワーク復帰時・手動更新時）。
 */
class WebSocketSource(
    val name: String,
    private val url: String,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
    private val clock: () -> Instant = Instant::now,
) {
    private val _state = MutableStateFlow<SourceState>(SourceState.Stopped)
    val state: StateFlow<SourceState> = _state.asStateFlow()

    private var job: Job? = null
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)

    val isRunning: Boolean get() = job?.isActive == true

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runLoop() }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        _state.value = SourceState.Stopped
    }

    fun reconnectNow() {
        wakeUp.trySend(Unit)
    }

    private suspend fun runLoop() {
        var failures = 0
        while (true) {
            _state.value = SourceState.Connecting
            val startedAt = clock()
            val result = connectOnce()
            val livedMillis = clock().toEpochMilli() - startedAt.toEpochMilli()
            // 30秒以上接続が続いた場合はサーバー側の定期切断とみなしてバックオフをリセット
            failures = if (result.opened && livedMillis > STABLE_CONNECTION_MS) 0 else failures + 1
            val delayMs = if (failures == 0) 500L else backoffMillis(failures)
            _state.value = SourceState.Waiting(clock().plusMillis(delayMs), result.reason)
            Log.i(TAG, "$name disconnected (${result.reason}); retry in ${delayMs}ms")
            withTimeoutOrNull(delayMs) { wakeUp.receive() }
        }
    }

    private data class SessionResult(val opened: Boolean, val reason: String?)

    private suspend fun connectOnce(): SessionResult = suspendCancellableCoroutine { cont ->
        var opened = false
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened = true
                _state.value = SourceState.Connected(clock())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    onMessage(text)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "$name: failed to handle message", e)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (cont.isActive) cont.resume(SessionResult(opened, "closed $code $reason".trim()))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (cont.isActive) cont.resume(SessionResult(opened, t.message ?: t.javaClass.simpleName))
            }
        }
        val ws = client.newWebSocket(request, listener)
        cont.invokeOnCancellation { ws.close(1000, "stopped") }
    }

    companion object {
        private const val TAG = "WebSocketSource"
        private const val STABLE_CONNECTION_MS = 30_000L
        const val USER_AGENT = "Sonae/OSS (Android; +https://github.com/nexaris-community/sonae)"

        fun backoffMillis(failures: Int): Long {
            val exp = 1_000L shl (failures - 1).coerceIn(0, 6)
            return exp.coerceAtMost(60_000L)
        }
    }
}
