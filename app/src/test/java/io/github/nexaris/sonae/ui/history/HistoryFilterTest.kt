package io.github.nexaris.sonae.ui.history

import io.github.nexaris.sonae.data.model.DomesticTsunami
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.ObservedPoint
import io.github.nexaris.sonae.data.model.QuakeInfoType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class HistoryFilterTest {
    private val t0 = Instant.parse("2026-12-07T06:00:00Z")

    private val chiba = Earthquake(
        id = "q1",
        groupKey = "g1",
        originTime = t0,
        issuedAt = t0.plusSeconds(120),
        infoType = QuakeInfoType.DETAIL_SCALE,
        hypocenter = Hypocenter("千葉県北西部", 35.7, 140.1, 40, 5.2),
        maxIntensity = Intensity.I4,
        domesticTsunami = DomesticTsunami.NONE,
        points = listOf(
            ObservedPoint("東京都", "東京千代田区", Intensity.I3, isArea = false),
            ObservedPoint("千葉県", "千葉美浜区", Intensity.I4, isArea = false),
        ),
    )

    private val sanriku = Earthquake(
        id = "q2",
        groupKey = "g2",
        originTime = t0.minusSeconds(3600),
        issuedAt = t0.minusSeconds(3480),
        infoType = QuakeInfoType.DETAIL_SCALE,
        hypocenter = Hypocenter("三陸沖", 39.2, 142.5, 20, 7.1),
        maxIntensity = Intensity.I5L,
        domesticTsunami = DomesticTsunami.WATCH,
        points = listOf(
            ObservedPoint("岩手県", "釜石市", Intensity.I5L, isArea = false),
        ),
    )

    private val sample = listOf(chiba, sanriku)

    @Test
    fun filtersByIntensityAndTsunami() {
        assertEquals(listOf("q1", "q2"), filterEarthquakes(sample, HistoryFilter.ALL, "").map { it.id })
        assertEquals(listOf("q1", "q2"), filterEarthquakes(sample, HistoryFilter.I3, "").map { it.id })
        assertEquals(listOf("q2"), filterEarthquakes(sample, HistoryFilter.I5, "").map { it.id })
        assertEquals(listOf("q2"), filterEarthquakes(sample, HistoryFilter.TSUNAMI, "").map { it.id })
    }

    @Test
    fun searchesHypocenterPrefectureAndAddress() {
        assertEquals(listOf("q1"), filterEarthquakes(sample, HistoryFilter.ALL, "千葉県").map { it.id })
        assertEquals(listOf("q1"), filterEarthquakes(sample, HistoryFilter.ALL, "東京都").map { it.id })
        assertEquals(listOf("q1"), filterEarthquakes(sample, HistoryFilter.ALL, "千代田").map { it.id })
        assertEquals(listOf("q2"), filterEarthquakes(sample, HistoryFilter.ALL, "三陸").map { it.id })
        assertEquals(listOf("q2"), filterEarthquakes(sample, HistoryFilter.ALL, "釜石").map { it.id })
        assertEquals(listOf("q1", "q2"), filterEarthquakes(sample, HistoryFilter.ALL, "   ").map { it.id })
    }

    @Test
    fun combinesFilterAndQuery() {
        assertEquals(emptyList<String>(), filterEarthquakes(sample, HistoryFilter.I5, "東京").map { it.id })
        assertEquals(listOf("q2"), filterEarthquakes(sample, HistoryFilter.TSUNAMI, "岩手").map { it.id })
    }
}
