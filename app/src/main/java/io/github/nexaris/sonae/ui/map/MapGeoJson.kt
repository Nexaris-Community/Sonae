package io.github.nexaris.sonae.ui.map

import androidx.compose.ui.graphics.Color
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.ui.theme.intensityColors
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 地図に描画する GeoJSON を生成する（MapLibre 非依存）。 */
object MapGeoJson {
    private const val EARTH_RADIUS_KM = 6371.0

    /** P波・S波の平均的な伝播速度（km/s）。表示用の概算。 */
    const val P_WAVE_KM_S = 7.0
    const val S_WAVE_KM_S = 4.0

    fun earthquakes(list: List<Earthquake>, highlightKey: String?): String = featureCollection(
        list.mapIndexedNotNull { index, eq ->
            val h = eq.hypocenter
            val lat = h.latitude ?: return@mapIndexedNotNull null
            val lon = h.longitude ?: return@mapIndexedNotNull null
            pointFeature(lon, lat) {
                put("key", eq.groupKey)
                put("rank", eq.maxIntensity.rank)
                put("color", intensityColors(eq.maxIntensity).container.toHex())
                put("label", eq.maxIntensity.label)
                put("latest", index == 0 || eq.groupKey == highlightKey)
                put("magnitude", h.magnitude ?: 0.0)
            }
        },
    )

    fun eewEpicenters(alerts: List<EewAlert>): String = featureCollection(
        alerts.filter { !it.isCancelled }.mapNotNull { a ->
            val lat = a.hypocenter.latitude ?: return@mapNotNull null
            val lon = a.hypocenter.longitude ?: return@mapNotNull null
            pointFeature(lon, lat) { put("warning", a.warningIssued) }
        },
    )

    /** 緊急地震速報の震央を中心とする P波・S波の到達範囲（推定）。 */
    fun eewWaves(alerts: List<EewAlert>, now: Instant): String = featureCollection(
        alerts.filter { !it.isCancelled }.flatMap { a ->
            val origin = a.originTime ?: return@flatMap emptyList()
            val h = a.hypocenter
            val lat = h.latitude ?: return@flatMap emptyList()
            val lon = h.longitude ?: return@flatMap emptyList()
            val elapsed = Duration.between(origin, now).toMillis() / 1000.0
            listOfNotNull(
                waveRadiusKm(P_WAVE_KM_S, elapsed, h)?.let { circleFeature(lat, lon, it, "p") },
                waveRadiusKm(S_WAVE_KM_S, elapsed, h)?.let { circleFeature(lat, lon, it, "s") },
            )
        },
    )

    /** 震源の深さを考慮した地表での波面の半径（km）。まだ地表に達していなければ null。 */
    fun waveRadiusKm(speedKmS: Double, elapsedSec: Double, h: Hypocenter): Double? {
        if (elapsedSec <= 0) return null
        val travelled = speedKmS * elapsedSec
        val depth = (h.depthKm ?: 10).toDouble()
        if (travelled <= depth) return null
        val r = sqrt(travelled * travelled - depth * depth)
        return r.takeIf { it < 2000 }
    }

    /** 中心と半径から円ポリゴンの座標列（[経度, 緯度]）を求める。 */
    fun circleCoordinates(lat: Double, lon: Double, radiusKm: Double, steps: Int = 72): List<Pair<Double, Double>> {
        val latR = Math.toRadians(lat)
        val lonR = Math.toRadians(lon)
        val d = radiusKm / EARTH_RADIUS_KM
        return (0..steps).map { i ->
            val bearing = 2 * Math.PI * i / steps
            val pLat = asin(sin(latR) * cos(d) + cos(latR) * sin(d) * cos(bearing))
            val pLon = lonR + atan2(sin(bearing) * sin(d) * cos(latR), cos(d) - sin(latR) * sin(pLat))
            Math.toDegrees(pLon) to Math.toDegrees(pLat)
        }
    }

    private fun circleFeature(lat: Double, lon: Double, radiusKm: Double, kind: String): JsonObject = buildJsonObject {
        put("type", "Feature")
        putJsonObject("properties") { put("kind", kind) }
        putJsonObject("geometry") {
            put("type", "Polygon")
            putJsonArray("coordinates") {
                add(
                    buildJsonArray {
                        circleCoordinates(lat, lon, radiusKm).forEach { (x, y) ->
                            add(buildJsonArray { add(JsonPrimitive(x)); add(JsonPrimitive(y)) })
                        }
                    },
                )
            }
        }
    }

    private fun pointFeature(
        lon: Double,
        lat: Double,
        properties: JsonObjectBuilder.() -> Unit,
    ): JsonObject = buildJsonObject {
        put("type", "Feature")
        putJsonObject("properties", properties)
        putJsonObject("geometry") {
            put("type", "Point")
            putJsonArray("coordinates") {
                add(JsonPrimitive(lon))
                add(JsonPrimitive(lat))
            }
        }
    }

    private fun featureCollection(features: List<JsonObject>): String = buildJsonObject {
        put("type", "FeatureCollection")
        put("features", JsonArray(features))
    }.toString()

    private fun Color.toHex(): String {
        val argb = (alpha * 255).toInt() shl 24 or ((red * 255).toInt() shl 16) or
            ((green * 255).toInt() shl 8) or (blue * 255).toInt()
        return "#%06X".format(argb and 0xFFFFFF)
    }

    /** 国土地理院の地理院タイルを使った MapLibre スタイル。 */
    fun gsiStyle(tile: GsiTile, dark: Boolean): String = buildJsonObject {
        put("version", 8)
        putJsonObject("sources") {
            putJsonObject("gsi") {
                put("type", "raster")
                putJsonArray("tiles") { add(JsonPrimitive(tile.url)) }
                put("tileSize", 256)
                put("minzoom", tile.minZoom)
                put("maxzoom", 18)
                put("attribution", "出典：国土地理院（地理院タイル）")
            }
        }
        putJsonArray("layers") {
            add(
                buildJsonObject {
                    put("id", "background")
                    put("type", "background")
                    putJsonObject("paint") { put("background-color", if (dark) "#1b1f27" else "#dfe8f2") }
                },
            )
            add(
                buildJsonObject {
                    put("id", "gsi")
                    put("type", "raster")
                    put("source", "gsi")
                    if (dark) {
                        putJsonObject("paint") {
                            put("raster-brightness-max", 0.55)
                            put("raster-saturation", -0.6)
                            put("raster-contrast", 0.1)
                        }
                    }
                },
            )
        }
    }.toString()
}

enum class GsiTile(val label: String, val url: String, val minZoom: Int) {
    PALE("淡色地図", "https://cyberjapandata.gsi.go.jp/xyz/pale/{z}/{x}/{y}.png", 2),
    STANDARD("標準地図", "https://cyberjapandata.gsi.go.jp/xyz/std/{z}/{x}/{y}.png", 2),
}
