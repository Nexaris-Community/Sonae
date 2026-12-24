package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.model.DomesticTsunami
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Hypocenter
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.QuakeInfoType
import java.time.Instant

object TestData {
    val T0: Instant = Instant.parse("2026-12-07T14:00:00Z")

    fun eew(
        serial: Int = 1,
        eventId: String = "E1",
        source: EewSource = EewSource.WOLFX,
        warning: Boolean = false,
        cancelled: Boolean = false,
        training: Boolean = false,
        max: Intensity = Intensity.I4,
        issuedAt: Instant = T0,
    ) = EewAlert(
        eventId = eventId,
        serial = serial,
        source = source,
        issuedAt = issuedAt,
        originTime = issuedAt.minusSeconds(10),
        hypocenter = Hypocenter("テスト", 35.0, 139.0, 10, 6.0),
        maxIntensity = max,
        isWarning = warning,
        isFinal = false,
        isCancelled = cancelled,
        isAssumption = false,
        isTraining = training,
        areas = emptyList(),
    )

    fun quake(
        groupKey: String = "2026/12/07 23:00:00",
        type: QuakeInfoType = QuakeInfoType.DETAIL_SCALE,
        max: Intensity = Intensity.I3,
        name: String? = "千葉県北西部",
        issuedAt: Instant = T0,
        origin: Instant? = T0.minusSeconds(120),
    ) = Earthquake(
        id = "$groupKey-$type",
        groupKey = groupKey,
        originTime = origin,
        issuedAt = issuedAt,
        infoType = type,
        hypocenter = Hypocenter(name, name?.let { 35.7 }, name?.let { 140.0 }, name?.let { 40 }, name?.let { 4.5 }),
        maxIntensity = max,
        domesticTsunami = DomesticTsunami.NONE,
        points = emptyList(),
    )
}
