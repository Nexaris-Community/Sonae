package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.model.Intensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntensityTest {
    @Test
    fun fromP2PScale_mapsAllJmaLevels() {
        assertEquals(Intensity.I1, Intensity.fromP2PScale(10))
        assertEquals(Intensity.I4, Intensity.fromP2PScale(40))
        assertEquals(Intensity.I5L, Intensity.fromP2PScale(45))
        assertEquals(Intensity.I5L, Intensity.fromP2PScale(46)) // 5弱以上と推定
        assertEquals(Intensity.I5U, Intensity.fromP2PScale(50))
        assertEquals(Intensity.I6L, Intensity.fromP2PScale(55))
        assertEquals(Intensity.I6U, Intensity.fromP2PScale(60))
        assertEquals(Intensity.I7, Intensity.fromP2PScale(70))
        assertEquals(Intensity.UNKNOWN, Intensity.fromP2PScale(-1))
        assertEquals(Intensity.UNKNOWN, Intensity.fromP2PScale(99))
    }

    @Test
    fun fromText_acceptsJapaneseAndSignNotation() {
        assertEquals(Intensity.I3, Intensity.fromText("3"))
        assertEquals(Intensity.I5L, Intensity.fromText("5弱"))
        assertEquals(Intensity.I5L, Intensity.fromText("5-"))
        assertEquals(Intensity.I6U, Intensity.fromText("6+"))
        assertEquals(Intensity.I6U, Intensity.fromText("震度６強"))
        assertEquals(Intensity.I7, Intensity.fromText("７"))
        assertEquals(Intensity.UNKNOWN, Intensity.fromText("不明"))
        assertEquals(Intensity.UNKNOWN, Intensity.fromText(null))
    }

    @Test
    fun strongThresholdIs5Lower() {
        assertFalse(Intensity.I4.isStrong)
        assertTrue(Intensity.I5L.isStrong)
        assertEquals(Intensity.I6L, Intensity.I4 + Intensity.I6L)
        assertEquals(Intensity.I6L, Intensity.I6L + Intensity.I4)
    }
}
