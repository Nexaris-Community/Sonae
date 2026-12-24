package io.github.nexaris.sonae.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Wolfx Open API の緊急地震速報形式。
 * https://wolfx.jp/apidoc
 * REST: https://api.wolfx.jp/jma_eew.json / WebSocket: wss://ws-api.wolfx.jp/jma_eew
 */

@Serializable
internal data class WolfxEnvelope(val type: String? = null)

@Serializable
internal data class WolfxIssue(
    @SerialName("Source") val source: String? = null,
    @SerialName("Status") val status: String? = null,
)

@Serializable
internal data class WolfxWarnArea(
    @SerialName("Chiiki") val chiiki: String = "",
    @SerialName("Shindo1") val shindo1: String? = null,
    @SerialName("Shindo2") val shindo2: String? = null,
    @SerialName("Time") val time: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("Arrive") val arrive: Boolean = false,
)

@Serializable
internal data class WolfxEew(
    val type: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("Issue") val issue: WolfxIssue? = null,
    @SerialName("EventID") val eventId: String = "",
    @SerialName("Serial") val serial: Int = 0,
    @SerialName("AnnouncedTime") val announcedTime: String? = null,
    @SerialName("OriginTime") val originTime: String? = null,
    @SerialName("Hypocenter") val hypocenter: String? = null,
    @SerialName("Latitude") val latitude: Double? = null,
    @SerialName("Longitude") val longitude: Double? = null,
    @SerialName("Magnitude") val magnitude: Double? = null,
    @SerialName("Depth") val depth: Double? = null,
    @SerialName("MaxIntensity") val maxIntensity: String? = null,
    @SerialName("WarnArea") val warnArea: List<WolfxWarnArea> = emptyList(),
    val isSea: Boolean = false,
    val isTraining: Boolean = false,
    val isAssumption: Boolean = false,
    val isWarn: Boolean = false,
    val isFinal: Boolean = false,
    val isCancel: Boolean = false,
)
