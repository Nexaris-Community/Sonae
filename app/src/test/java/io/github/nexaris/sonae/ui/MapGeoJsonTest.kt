package io.github.nexaris.sonae.ui

import io.github.nexaris.sonae.data.TestData
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.ui.map.MapGeoJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class MapGeoJsonTest {
    private val shallow = Hypocenter("x", 35.0, 139.0, 0, 6.0)

    @Test
    fun waveHasNotReachedSurfaceYet() {
        val deep = shallow.copy(depthKm = 100)
        assertNull(MapGeoJson.waveRadiusKm(MapGeoJson.S_WAVE_KM_S, 10.0, deep)) // 40km < 100km
        assertNull(MapGeoJson.waveRadiusKm(MapGeoJson.S_WAVE_KM_S, 25.0, deep)) // ちょうど 100km
        assertEquals(sqrt(130.0 * 130 - 100 * 100), MapGeoJson.waveRadiusKm(MapGeoJson.S_WAVE_KM_S, 32.5, deep)!!, 1e-6)
        assertNull(MapGeoJson.waveRadiusKm(MapGeoJson.S_WAVE_KM_S, 0.0, shallow))
    }

    @Test
    fun waveRadiusUsesDepth() {
        val h = shallow.copy(depthKm = 30)
        assertEquals(40.0, MapGeoJson.waveRadiusKm(5.0, 10.0, h)!!, 1e-6) // sqrt(50^2-30^2)
    }

    @Test
    fun circleCoordinatesAreAtRadius() {
        val coords = MapGeoJson.circleCoordinates(35.0, 139.0, 100.0, steps = 36)
        assertEquals(37, coords.size)
        coords.forEach { (lon, lat) -> assertEquals(100.0, haversineKm(35.0, 139.0, lat, lon), 0.5) }
    }

    @Test
    fun earthquakesWithoutLocationAreSkipped() {
        val json = MapGeoJson.earthquakes(listOf(TestData.quake(name = null), TestData.quake(groupKey = "b")), null)
        val features = Json.parseToJsonElement(json).jsonObject["features"]!!.jsonArray
        assertEquals(1, features.size)
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a)).let { abs(it) }
    }
}
