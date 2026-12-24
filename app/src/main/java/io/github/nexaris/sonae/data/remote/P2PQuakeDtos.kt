package io.github.nexaris.sonae.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * P2P地震情報 JSON API v2 のデータ形式。
 * https://www.p2pquake.net/develop/json_api_v2/
 * REST では "id"、WebSocket では "_id" が識別子として使われる。
 */

@Serializable
internal data class P2PEnvelope(val code: Int)

@Serializable
internal data class P2PIssue(
    val source: String? = null,
    val time: String? = null,
    val type: String? = null,
    val correct: String? = null,
)

@Serializable
internal data class P2PHypocenter(
    val name: String = "",
    val latitude: Double = -200.0,
    val longitude: Double = -200.0,
    val depth: Double = -1.0,
    val magnitude: Double = -1.0,
    val reduceName: String? = null,
)

@Serializable
internal data class P2PQuakeBody(
    val time: String? = null,
    val hypocenter: P2PHypocenter = P2PHypocenter(),
    val maxScale: Int = -1,
    val domesticTsunami: String? = null,
    val foreignTsunami: String? = null,
)

@Serializable
internal data class P2PPoint(
    val pref: String = "",
    val addr: String = "",
    val isArea: Boolean = false,
    val scale: Int = -1,
)

@Serializable
internal data class P2PComments(val freeFormComment: String? = null)

/** code 551: 地震情報 */
@Serializable
internal data class P2PJmaQuake(
    val code: Int,
    val id: String? = null,
    @SerialName("_id") val wsId: String? = null,
    val issue: P2PIssue = P2PIssue(),
    val earthquake: P2PQuakeBody = P2PQuakeBody(),
    val points: List<P2PPoint> = emptyList(),
    val comments: P2PComments? = null,
)

@Serializable
internal data class P2PTsunamiHeight(
    val arrivalTime: String? = null,
    val condition: String? = null,
    val description: String? = null,
    val value: Double? = null,
    val over: Boolean? = null,
)

@Serializable
internal data class P2PTsunamiArea(
    val grade: String? = null,
    val immediate: Boolean = false,
    val name: String = "",
    val firstHeight: P2PTsunamiHeight? = null,
    val maxHeight: P2PTsunamiHeight? = null,
)

/** code 552: 津波予報 */
@Serializable
internal data class P2PJmaTsunami(
    val code: Int,
    val id: String? = null,
    @SerialName("_id") val wsId: String? = null,
    val cancelled: Boolean = false,
    val issue: P2PIssue = P2PIssue(),
    val areas: List<P2PTsunamiArea> = emptyList(),
)

@Serializable
internal data class P2PEewIssue(
    val time: String? = null,
    val eventId: String = "",
    val serial: String = "0",
)

@Serializable
internal data class P2PEewBody(
    val originTime: String? = null,
    val arrivalTime: String? = null,
    val condition: String? = null,
    val hypocenter: P2PHypocenter = P2PHypocenter(),
)

@Serializable
internal data class P2PEewArea(
    val pref: String? = null,
    val name: String = "",
    val scaleFrom: Int = -1,
    val scaleTo: Int = -1,
    val kindCode: String? = null,
    val arrivalTime: String? = null,
)

/** code 556: 緊急地震速報（警報） */
@Serializable
internal data class P2PEew(
    val code: Int,
    val id: String? = null,
    @SerialName("_id") val wsId: String? = null,
    val test: Boolean? = null,
    val earthquake: P2PEewBody? = null,
    val issue: P2PEewIssue = P2PEewIssue(),
    val cancelled: Boolean = false,
    val areas: List<P2PEewArea> = emptyList(),
)
