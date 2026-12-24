package io.github.nexaris.sonae.data.remote

import io.github.nexaris.sonae.data.model.DomesticTsunami
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewArea
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.ObservedPoint
import io.github.nexaris.sonae.data.model.QuakeInfoType
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.util.JstTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/** API から受信したメッセージをドメインモデルへ変換した結果。 */
sealed interface QuakeMessage {
    data class Quake(val earthquake: Earthquake) : QuakeMessage
    data class Tsunami(val info: TsunamiInfo) : QuakeMessage
    data class Eew(val alert: EewAlert) : QuakeMessage
}

/**
 * P2P地震情報 / Wolfx の JSON を解析する。未対応・不正なメッセージは null を返し、例外は投げない。
 */
object MessageParser {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
    }

    const val CODE_QUAKE = 551
    const val CODE_TSUNAMI = 552
    const val CODE_EEW = 556

    fun parseP2P(text: String): QuakeMessage? = runCatching {
        parseP2PElement(json.parseToJsonElement(text))
    }.getOrNull()

    /** REST の履歴（配列）を解析する。 */
    fun parseP2PArray(text: String): List<QuakeMessage> = runCatching {
        val element = json.parseToJsonElement(text)
        (element as? JsonArray)?.mapNotNull { runCatching { parseP2PElement(it) }.getOrNull() }
    }.getOrNull().orEmpty()

    private fun parseP2PElement(element: JsonElement): QuakeMessage? {
        val obj = element as? JsonObject ?: return null
        return when (obj["code"]?.jsonPrimitive?.intOrNull) {
            CODE_QUAKE -> QuakeMessage.Quake(json.decodeFromJsonElement<P2PJmaQuake>(obj).toDomain())
            CODE_TSUNAMI -> QuakeMessage.Tsunami(json.decodeFromJsonElement<P2PJmaTsunami>(obj).toDomain())
            CODE_EEW -> json.decodeFromJsonElement<P2PEew>(obj).toDomain()?.let { QuakeMessage.Eew(it) }
            else -> null
        }
    }

    /** Wolfx の緊急地震速報（REST / WebSocket 共通）を解析する。heartbeat 等は null。 */
    fun parseWolfxEew(text: String): EewAlert? = try {
        val obj = json.parseToJsonElement(text) as? JsonObject
        val type = obj?.get("type")?.jsonPrimitive?.content
        if (obj == null || obj["EventID"] == null || (type != null && type != "jma_eew")) {
            null
        } else {
            json.decodeFromJsonElement<WolfxEew>(obj).toDomain()
        }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** 予想震度の大きい順、同じ震度なら主要動の到達が早い順。 */
    private val EEW_AREA_ORDER = compareByDescending<EewArea> { (it.intensityTo ?: it.intensityFrom).rank }
        .thenBy { it.arrivalTime ?: java.time.Instant.MAX }

    // ---- P2P ----

    private fun P2PHypocenter.toDomain(): Hypocenter = Hypocenter(
        name = name.takeIf { it.isNotBlank() },
        latitude = latitude.takeIf { it > -200.0 && it != 0.0 },
        longitude = longitude.takeIf { it > -200.0 && it != 0.0 },
        depthKm = depth.takeIf { it >= 0 }?.roundToInt(),
        magnitude = magnitude.takeIf { it >= 0 },
    )

    internal fun P2PJmaQuake.toDomain(): Earthquake = Earthquake(
        id = id ?: wsId ?: "${earthquake.time}-${issue.time}",
        groupKey = earthquake.time ?: (id ?: wsId ?: ""),
        originTime = JstTime.parse(earthquake.time),
        issuedAt = JstTime.parse(issue.time),
        infoType = QuakeInfoType.fromP2P(issue.type),
        hypocenter = earthquake.hypocenter.toDomain(),
        maxIntensity = Intensity.fromP2PScale(earthquake.maxScale),
        domesticTsunami = DomesticTsunami.fromP2P(earthquake.domesticTsunami),
        points = points
            .map { ObservedPoint(it.pref, it.addr, Intensity.fromP2PScale(it.scale), it.isArea) }
            .sortedByDescending { it.intensity.rank },
        comment = comments?.freeFormComment?.takeIf { it.isNotBlank() },
    )

    internal fun P2PJmaTsunami.toDomain(): TsunamiInfo = TsunamiInfo(
        id = id ?: wsId ?: (issue.time ?: ""),
        issuedAt = JstTime.parse(issue.time),
        cancelled = cancelled,
        areas = areas.map { area ->
            TsunamiArea(
                name = area.name,
                grade = TsunamiGrade.fromP2P(area.grade),
                immediate = area.immediate,
                firstHeight = area.firstHeight?.let { fh ->
                    fh.condition ?: fh.arrivalTime?.let { "第1波 ${JstTime.format(JstTime.parse(it))}頃" }
                },
                maxHeight = area.maxHeight?.let { mh ->
                    mh.description ?: mh.value?.let { v -> "${v}m" + if (mh.over == true) "超" else "" }
                },
            )
        }.sortedByDescending { it.grade.severity },
    )

    internal fun P2PEew.toDomain(): EewAlert? {
        if (issue.eventId.isBlank()) return null
        val areaList = areas.map { a ->
            EewArea(
                name = a.name,
                prefecture = a.pref,
                intensityFrom = Intensity.fromP2PScale(a.scaleFrom),
                intensityTo = if (a.scaleTo == 99) null else Intensity.fromP2PScale(a.scaleTo),
                arrivalTime = JstTime.parse(a.arrivalTime),
                // kindCode 10: 警報（主要動未到達）, 11: 警報（既に到達と予測）, 19: 到達予測なし（PLUM）
                isWarning = true,
                hasArrived = a.kindCode == "11",
            )
        }
        val max = areaList.fold(Intensity.UNKNOWN) { acc, a -> acc + (a.intensityTo ?: a.intensityFrom) }
        return EewAlert(
            eventId = issue.eventId,
            serial = issue.serial.toIntOrNull() ?: 0,
            source = EewSource.P2P,
            issuedAt = JstTime.parse(issue.time),
            originTime = JstTime.parse(earthquake?.originTime),
            hypocenter = earthquake?.hypocenter?.toDomain() ?: Hypocenter.Unknown,
            maxIntensity = max,
            isWarning = true, // P2P の 556 は警報のみを配信する
            isFinal = false,
            isCancelled = cancelled,
            isAssumption = earthquake?.condition?.contains("仮定震源") == true,
            isTraining = test == true,
            areas = areaList.sortedWith(EEW_AREA_ORDER),
        )
    }

    // ---- Wolfx ----

    internal fun WolfxEew.toDomain(): EewAlert? {
        if (eventId.isBlank()) return null
        return EewAlert(
            eventId = eventId,
            serial = serial,
            source = EewSource.WOLFX,
            issuedAt = JstTime.parse(announcedTime),
            originTime = JstTime.parse(originTime),
            hypocenter = Hypocenter(
                name = hypocenter?.takeIf { it.isNotBlank() },
                latitude = latitude,
                longitude = longitude,
                depthKm = depth?.roundToInt(),
                magnitude = magnitude?.takeIf { it > 0 },
            ),
            maxIntensity = Intensity.fromText(maxIntensity),
            isWarning = isWarn,
            isFinal = isFinal,
            isCancelled = isCancel,
            isAssumption = isAssumption,
            isTraining = isTraining,
            areas = warnArea.map { w ->
                val a = Intensity.fromText(w.shindo2)
                val b = Intensity.fromText(w.shindo1)
                EewArea(
                    name = w.chiiki,
                    prefecture = null,
                    intensityFrom = if (a.rank <= b.rank && a != Intensity.UNKNOWN) a else b,
                    intensityTo = if (a.rank > b.rank) a else b,
                    arrivalTime = JstTime.parse(w.time),
                    isWarning = w.type == "警報",
                    hasArrived = w.arrive,
                )
            }.sortedWith(EEW_AREA_ORDER),
        )
    }
}

