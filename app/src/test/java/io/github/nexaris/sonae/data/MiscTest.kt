package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.remote.WebSocketSource
import io.github.nexaris.sonae.util.JstTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class MiscTest {
    @Test
    fun parsesJstTimestamps() {
        val expected = Instant.parse("2026-12-07T14:09:00Z")
        assertEquals(expected, JstTime.parse("2026/12/07 23:09:00"))
        assertEquals(expected, JstTime.parse("2026/12/07 23:09"))
        assertEquals(expected.plusMillis(208), JstTime.parse("2026/12/07 23:09:00.208"))
        assertEquals(expected.plusMillis(200), JstTime.parse("2026/12/07 23:09:00.2"))
        assertNull(JstTime.parse(""))
        assertNull(JstTime.parse("invalid"))
    }

    @Test
    fun relativeTime() {
        val now = Instant.parse("2026-12-07T14:09:00Z")
        assertEquals("30秒前", JstTime.relative(now.minusSeconds(30), now))
        assertEquals("5分前", JstTime.relative(now.minusSeconds(300), now))
        assertEquals("2時間前", JstTime.relative(now.minusSeconds(7200), now))
    }

    @Test
    fun reconnectBackoffIsExponentialAndCapped() {
        assertEquals(1_000L, WebSocketSource.backoffMillis(1))
        assertEquals(2_000L, WebSocketSource.backoffMillis(2))
        assertEquals(32_000L, WebSocketSource.backoffMillis(6))
        assertEquals(60_000L, WebSocketSource.backoffMillis(7))
        assertEquals(60_000L, WebSocketSource.backoffMillis(100))
    }
}
