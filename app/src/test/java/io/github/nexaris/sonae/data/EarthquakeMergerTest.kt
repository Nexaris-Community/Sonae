package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.TestData.T0
import io.github.nexaris.sonae.data.TestData.quake
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.QuakeInfoType
import io.github.nexaris.sonae.data.remote.EarthquakeMerger
import org.junit.Assert.assertEquals
import org.junit.Test

class EarthquakeMergerTest {
    @Test
    fun scalePromptAndDestinationAreMergedIntoOne() {
        val prompt = quake(type = QuakeInfoType.SCALE_PROMPT, max = Intensity.I5L, name = null, issuedAt = T0)
        val destination = quake(type = QuakeInfoType.DESTINATION, max = Intensity.UNKNOWN, issuedAt = T0.plusSeconds(60))
        val merged = EarthquakeMerger.merge(listOf(prompt), listOf(destination))
        val eq = merged.single()
        assertEquals(QuakeInfoType.DESTINATION, eq.infoType)
        assertEquals("千葉県北西部", eq.hypocenter.name)
        assertEquals("震度速報の震度を引き継ぐ", Intensity.I5L, eq.maxIntensity)
    }

    @Test
    fun olderInfoArrivingLaterDoesNotOverwriteNewer() {
        val detail = quake(type = QuakeInfoType.DETAIL_SCALE, max = Intensity.I5U, issuedAt = T0.plusSeconds(300))
        val prompt = quake(type = QuakeInfoType.SCALE_PROMPT, max = Intensity.I5L, name = null, issuedAt = T0)
        val eq = EarthquakeMerger.merge(listOf(detail), listOf(prompt)).single()
        assertEquals(QuakeInfoType.DETAIL_SCALE, eq.infoType)
        assertEquals(Intensity.I5U, eq.maxIntensity)
    }

    @Test
    fun differentQuakesAreSortedNewestFirst() {
        val a = quake(groupKey = "a", origin = T0.minusSeconds(3600))
        val b = quake(groupKey = "b", origin = T0)
        assertEquals(listOf("b", "a"), EarthquakeMerger.merge(listOf(a), listOf(b)).map { it.groupKey })
    }
}
