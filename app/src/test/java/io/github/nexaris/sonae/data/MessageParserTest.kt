package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.Fixtures
import io.github.nexaris.sonae.data.model.DomesticTsunami
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.QuakeInfoType
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.remote.MessageParser
import io.github.nexaris.sonae.data.remote.QuakeMessage
import io.github.nexaris.sonae.util.JstTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageParserTest {
    @Test
    fun parsesP2PQuakeHistory() {
        val messages = MessageParser.parseP2PArray(Fixtures.read("p2p_history_551.json"))
        assertEquals(20, messages.size)
        val eq = (messages.first() as QuakeMessage.Quake).earthquake
        assertEquals(QuakeInfoType.DETAIL_SCALE, eq.infoType)
        assertEquals(Intensity.I2, eq.maxIntensity)
        assertEquals(DomesticTsunami.NONE, eq.domesticTsunami)
        assertEquals(JstTime.parse("2026/12/07 23:09:00"), eq.originTime)
        assertEquals(10, eq.hypocenter.depthKm)
        assertEquals(3.5, eq.hypocenter.magnitude!!, 0.01)
        assertTrue(eq.points.isNotEmpty())
        // 震度の大きい順に並ぶ
        assertEquals(eq.points.maxOf { it.intensity.rank }, eq.points.first().intensity.rank)
    }

    @Test
    fun parsesWebSocketQuakeWithUnderscoreIdAndUnknownHypocenter() {
        val json = """
            {"_id":"abc","code":551,"time":"2026/12/07 23:10:00.000",
             "issue":{"source":"気象庁","time":"2026/12/07 23:10:00","type":"ScalePrompt","correct":"None"},
             "earthquake":{"time":"2026/12/07 23:09:00","hypocenter":{"name":"","latitude":-200,"longitude":-200,"depth":-1,"magnitude":-1},
               "maxScale":45,"domesticTsunami":"Checking","foreignTsunami":"Unknown"},
             "points":[{"pref":"熊本県","addr":"熊本県熊本","isArea":true,"scale":45}]}
        """.trimIndent()
        val eq = (MessageParser.parseP2P(json) as QuakeMessage.Quake).earthquake
        assertEquals("abc", eq.id)
        assertEquals(QuakeInfoType.SCALE_PROMPT, eq.infoType)
        assertEquals(Intensity.I5L, eq.maxIntensity)
        assertNull(eq.hypocenter.name)
        assertNull(eq.hypocenter.latitude)
        assertNull(eq.hypocenter.depthKm)
        assertNull(eq.hypocenter.magnitude)
        assertTrue(eq.domesticTsunami.isConcern)
    }

    @Test
    fun parsesTsunamiForecastAndCancellation() {
        val messages = MessageParser.parseP2PArray(Fixtures.read("p2p_history_552.json"))
            .filterIsInstance<QuakeMessage.Tsunami>()
        assertEquals(2, messages.size)
        val active = messages[0].info
        assertTrue(active.isActive)
        assertEquals(TsunamiGrade.WATCH, active.highestGrade)
        assertEquals("１ｍ", active.areas.first().maxHeight)
        val cancelled = messages[1].info
        assertFalse(cancelled.isActive)
        assertNull(cancelled.highestGrade)
    }

    @Test
    fun parsesP2PEewWarning() {
        val msg = MessageParser.parseP2P(Fixtures.read("p2p_556.json"))
        val alert = (msg as QuakeMessage.Eew).alert
        assertEquals(EewSource.P2P, alert.source)
        assertEquals("20261119022225", alert.eventId)
        assertEquals(1, alert.serial)
        assertTrue(alert.isWarning)
        assertTrue(alert.isAssumption) // 仮定震源要素
        assertEquals(4, alert.areas.size)
        assertNull("scaleTo=99 は「程度以上」", alert.areas.first().intensityTo)
        assertEquals(Intensity.I5L, alert.maxIntensity)
        assertNotNull(alert.areas.first().arrivalTime)
    }

    @Test
    fun parsesWolfxEew() {
        val alert = MessageParser.parseWolfxEew(Fixtures.read("wolfx_eew.json"))
        assertNotNull(alert)
        alert!!
        assertEquals(EewSource.WOLFX, alert.source)
        assertEquals(5, alert.serial)
        assertEquals(Intensity.I3, alert.maxIntensity)
        assertFalse(alert.isWarning)
        assertTrue(alert.isFinal)
        assertEquals(32.3, alert.hypocenter.latitude!!, 0.001)
    }

    @Test
    fun wolfxWarnAreasAreMapped() {
        val json = """
            {"type":"jma_eew","EventID":"20260101161010","Serial":3,"AnnouncedTime":"2026/01/01 16:10:30",
             "OriginTime":"2026/01/01 16:10:09","Hypocenter":"石川県能登地方","Latitude":37.5,"Longitude":137.2,
             "Magnitude":7.4,"Depth":10,"MaxIntensity":"6強",
             "WarnArea":[{"Chiiki":"石川県能登","Shindo1":"6強","Shindo2":"5強","Time":"2026/01/01 16:10:20","Type":"警報","Arrive":true}],
             "isTraining":false,"isAssumption":false,"isWarn":true,"isFinal":false,"isCancel":false}
        """.trimIndent()
        val alert = MessageParser.parseWolfxEew(json)!!
        assertTrue(alert.isWarning)
        assertEquals(Intensity.I6U, alert.maxIntensity)
        val area = alert.areas.single()
        assertEquals(Intensity.I5U, area.intensityFrom)
        assertEquals(Intensity.I6U, area.intensityTo)
        assertTrue(area.isWarning)
        assertTrue(area.hasArrived)
    }

    @Test
    fun ignoresHeartbeatsAndGarbage() {
        assertNull(MessageParser.parseWolfxEew("""{"type":"heartbeat","ver":"1","id":"x","timestamp":1}"""))
        assertNull(MessageParser.parseWolfxEew("""{"type":"pong"}"""))
        assertNull(MessageParser.parseWolfxEew("not json"))
        assertNull(MessageParser.parseP2P("""{"code":555,"_id":"x","areas":[]}"""))
        assertNull(MessageParser.parseP2P("[]"))
        assertNull(MessageParser.parseP2P("{"))
        assertTrue(MessageParser.parseP2PArray("oops").isEmpty())
    }
}
