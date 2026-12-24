package io.github.nexaris.sonae.data

import android.util.Log
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.data.remote.EarthquakeMerger
import io.github.nexaris.sonae.data.remote.QuakeApi
import io.github.nexaris.sonae.data.remote.QuakeMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** 通知の対象となるリアルタイムイベント。 */
sealed interface AlertEvent {
    data class Eew(val alert: EewAlert, val isFirst: Boolean, val escalated: Boolean) : AlertEvent
    data class Quake(val earthquake: Earthquake) : AlertEvent
    data class Tsunami(val info: TsunamiInfo, val previous: TsunamiInfo?) : AlertEvent
}

/**
 * 地震・津波・緊急地震速報の状態を一元管理する。
 * REST（履歴）と WebSocket（リアルタイム）の両方の情報がここに集約される。
 */
class QuakeRepository(
    private val api: QuakeApi,
    private val scope: CoroutineScope,
    private val clock: () -> Instant = Instant::now,
) {
    private val eewTracker = EewTracker(clock)
    private val refreshMutex = Mutex()

    private val _earthquakes = MutableStateFlow<List<Earthquake>>(emptyList())
    val earthquakes: StateFlow<List<Earthquake>> = _earthquakes.asStateFlow()

    private val _activeEew = MutableStateFlow<List<EewAlert>>(emptyList())
    val activeEew: StateFlow<List<EewAlert>> = _activeEew.asStateFlow()

    private val _tsunami = MutableStateFlow<TsunamiInfo?>(null)
    val tsunami: StateFlow<TsunamiInfo?> = _tsunami.asStateFlow()

    private val _lastUpdated = MutableStateFlow<Instant?>(null)
    val lastUpdated: StateFlow<Instant?> = _lastUpdated.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<AlertEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AlertEvent> = _events.asSharedFlow()

    init {
        // 緊急地震速報の失効を定期的に反映する
        scope.launch {
            while (true) {
                delay(5_000)
                val active = eewTracker.active()
                if (active != _activeEew.value) _activeEew.value = active
            }
        }
    }

    /** REST API から履歴を取得する。 */
    suspend fun refresh(includeEew: Boolean = true): Result<Unit> = refreshMutex.withLock {
        _refreshing.value = true
        try {
            val quakes = scope.async { runCatching { api.fetchEarthquakes() } }
            val tsunami = scope.async { runCatching { api.fetchLatestTsunami() } }
            val eew = if (includeEew) scope.async { runCatching { api.fetchLatestEew() } } else null

            val quakeResult = quakes.await()
            quakeResult.onSuccess { list -> _earthquakes.update { EarthquakeMerger.merge(it, list) } }
            tsunami.await().onSuccess { info ->
                val current = _tsunami.value
                if (info != null && (current == null || isNewer(info.issuedAt, current.issuedAt))) {
                    _tsunami.value = info
                }
            }
            // 直近の緊急地震速報のみ（EewTracker が古いものを除外する）。起動時の通知は行わない。
            eew?.await()?.getOrNull()?.let { alert ->
                eewTracker.accept(alert)
                _activeEew.value = eewTracker.active()
            }
            val error = quakeResult.exceptionOrNull()
            _lastError.value = error?.message
            if (error == null) _lastUpdated.value = clock()
            if (error != null) Result.failure(error) else Result.success(Unit)
        } finally {
            _refreshing.value = false
        }
    }

    /** WebSocket 等から受信したメッセージを反映し、必要なら通知イベントを発行する。 */
    fun onRealtimeMessage(message: QuakeMessage) {
        _lastUpdated.value = clock()
        when (message) {
            is QuakeMessage.Eew -> handleEew(message.alert)
            is QuakeMessage.Quake -> {
                _earthquakes.update { EarthquakeMerger.merge(it, listOf(message.earthquake)) }
                val merged = _earthquakes.value.firstOrNull { it.groupKey == message.earthquake.groupKey }
                _events.tryEmit(AlertEvent.Quake(merged ?: message.earthquake))
            }
            is QuakeMessage.Tsunami -> {
                val previous = _tsunami.value
                if (previous?.id == message.info.id) return
                _tsunami.value = message.info
                _events.tryEmit(AlertEvent.Tsunami(message.info, previous))
            }
        }
    }

    /** テスト通知用に、訓練扱いではない仮の緊急地震速報を流し込む（通知経路の確認用）。 */
    fun injectTestEew(alert: EewAlert) {
        _events.tryEmit(AlertEvent.Eew(alert, isFirst = true, escalated = false))
    }

    /** 動作確認用のテスト緊急地震速報・テスト津波警報を表示から取り除く。 */
    fun clearTestAlerts() {
        val removed = eewTracker.removeWhere { it.source == EewSource.TEST }
        if (removed) _activeEew.value = eewTracker.active()
        if (_tsunami.value?.id?.startsWith(TEST_ID_PREFIX) == true) {
            _tsunami.value = null
        }
    }

    private fun handleEew(alert: EewAlert) {
        when (val result = eewTracker.accept(alert)) {
            is EewTracker.Result.New -> {
                _activeEew.value = eewTracker.active()
                _events.tryEmit(AlertEvent.Eew(result.alert, isFirst = true, escalated = false))
            }
            is EewTracker.Result.Updated -> {
                _activeEew.value = eewTracker.active()
                _events.tryEmit(AlertEvent.Eew(result.alert, isFirst = false, escalated = result.escalated))
            }
            EewTracker.Result.Ignored -> Log.d(TAG, "EEW ignored: ${alert.eventId}#${alert.serial}")
        }
    }

    private fun isNewer(a: Instant?, b: Instant?): Boolean = when {
        a == null -> false
        b == null -> true
        else -> !a.isBefore(b)
    }

    private companion object {
        const val TAG = "QuakeRepository"
        const val TEST_ID_PREFIX = "TEST-"
    }
}
