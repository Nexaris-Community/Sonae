package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.Fixtures
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.remote.QuakeApi
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class QuakeApiTest {
    private val server = MockWebServer()
    private lateinit var api: QuakeApi

    @Before
    fun setUp() {
        server.start()
        api = QuakeApi(OkHttpClient(), p2pBaseUrl = server.url("/v2/"), wolfxBaseUrl = server.url("/"))
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun fetchEarthquakesRequestsHistoryAndParses() = runTest {
        server.enqueue(MockResponse.Builder().body(Fixtures.read("p2p_history_551.json")).build())
        val list = api.fetchEarthquakes(limit = 20)
        val request = server.takeRequest()
        assertEquals("/v2/history?codes=551&limit=20", request.target)
        assertEquals(20, list.size)
        assertTrue(list.zipWithNext().all { (a, b) -> !a.originTime!!.isBefore(b.originTime) })
    }

    @Test
    fun fetchLatestTsunami() = runTest {
        server.enqueue(MockResponse.Builder().body(Fixtures.read("p2p_history_552.json")).build())
        val info = api.fetchLatestTsunami()!!
        assertEquals(TsunamiGrade.WATCH, info.highestGrade)
    }

    @Test(expected = IOException::class)
    fun httpErrorIsReported() = runTest {
        server.enqueue(MockResponse.Builder().code(503).build())
        api.fetchEarthquakes()
    }
}
