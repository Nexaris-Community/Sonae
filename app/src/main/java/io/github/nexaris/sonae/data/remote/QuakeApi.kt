package io.github.nexaris.sonae.data.remote

import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.TsunamiInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** 起動時・手動更新時に使う REST API クライアント。 */
class QuakeApi(
    private val client: OkHttpClient,
    private val p2pBaseUrl: HttpUrl = "https://api.p2pquake.net/v2/".toHttpUrl(),
    private val wolfxBaseUrl: HttpUrl = "https://api.wolfx.jp/".toHttpUrl(),
) {
    /** 地震情報の履歴（新しい順、同一地震は統合済み）。 */
    suspend fun fetchEarthquakes(limit: Int = 100): List<Earthquake> {
        val url = p2pBaseUrl.newBuilder()
            .addPathSegment("history")
            .addQueryParameter("codes", MessageParser.CODE_QUAKE.toString())
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .build()
        val quakes = MessageParser.parseP2PArray(get(url))
            .filterIsInstance<QuakeMessage.Quake>()
            .map { it.earthquake }
        return EarthquakeMerger.merge(emptyList(), quakes)
    }

    /** 最新の津波予報。 */
    suspend fun fetchLatestTsunami(): TsunamiInfo? {
        val url = p2pBaseUrl.newBuilder()
            .addPathSegment("history")
            .addQueryParameter("codes", MessageParser.CODE_TSUNAMI.toString())
            .addQueryParameter("limit", "1")
            .build()
        return MessageParser.parseP2PArray(get(url))
            .filterIsInstance<QuakeMessage.Tsunami>()
            .firstOrNull()
            ?.info
    }

    /** Wolfx の最新の緊急地震速報（直近に発表されたもの。古い場合は呼び出し側で除外する）。 */
    suspend fun fetchLatestEew(): EewAlert? {
        val url = wolfxBaseUrl.newBuilder().addPathSegment("jma_eew.json").build()
        return MessageParser.parseWolfxEew(get(url))
    }

    private suspend fun get(url: HttpUrl): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}: $url")
            response.body.string()
        }
    }
}

/** 同一地震（発生時刻が同じ）の複数の情報を1件に統合する。 */
object EarthquakeMerger {
    /**
     * @param current 既存の一覧（新しい順）
     * @param incoming 追加する情報（新しい順）
     * @return 統合後の一覧（発生時刻の新しい順）
     */
    fun merge(current: List<Earthquake>, incoming: List<Earthquake>, max: Int = 200): List<Earthquake> {
        val byKey = LinkedHashMap<String, Earthquake>()
        // 古い情報から順に適用し、新しい情報で上書き（不明値は古い情報で補完）
        (current.asReversed() + incoming.asReversed()).forEach { eq ->
            val prev = byKey[eq.groupKey]
            byKey[eq.groupKey] = when {
                prev == null -> eq
                isNewer(eq, prev) -> eq.mergeOlder(prev)
                else -> prev.mergeOlder(eq)
            }
        }
        return byKey.values
            .sortedWith(compareByDescending<Earthquake> { it.originTime ?: it.issuedAt }.thenByDescending { it.issuedAt })
            .take(max)
    }

    private fun isNewer(a: Earthquake, b: Earthquake): Boolean {
        val ai = a.issuedAt ?: return false
        val bi = b.issuedAt ?: return true
        return !ai.isBefore(bi)
    }
}
