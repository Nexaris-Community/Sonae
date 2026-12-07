package io.github.nexaris.sonae.data.model

import java.time.Instant

/** 震源要素。不明な値は null。 */
data class Hypocenter(
    val name: String?,
    val latitude: Double?,
    val longitude: Double?,
    val depthKm: Int?,
    val magnitude: Double?,
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null

    val depthText: String
        get() = when (depthKm) {
            null -> "深さ不明"
            0 -> "ごく浅い"
            else -> "深さ約${depthKm}km"
        }

    val magnitudeText: String
        get() = magnitude?.let { "M%.1f".format(it) } ?: "M不明"

    companion object {
        val Unknown = Hypocenter(null, null, null, null, null)
    }
}

/** 国内の津波の有無（地震情報に付随する情報）。 */
enum class DomesticTsunami(val label: String, val isConcern: Boolean) {
    NONE("この地震による津波の心配はありません", false),
    NON_EFFECTIVE("若干の海面変動が予想されますが、被害の心配はありません", false),
    CHECKING("津波の有無を調査中です", true),
    WATCH("津波注意報が発表されています", true),
    WARNING("津波警報等が発表されています", true),
    UNKNOWN("津波の情報は不明です", false),
    ;

    companion object {
        fun fromP2P(value: String?): DomesticTsunami = when (value) {
            "None" -> NONE
            "NonEffective" -> NON_EFFECTIVE
            "Checking" -> CHECKING
            "Watch" -> WATCH
            "Warning" -> WARNING
            else -> UNKNOWN
        }
    }
}

/** 地震情報の種類（P2P の issue.type）。 */
enum class QuakeInfoType(val label: String) {
    SCALE_PROMPT("震度速報"),
    DESTINATION("震源に関する情報"),
    SCALE_AND_DESTINATION("震度・震源に関する情報"),
    DETAIL_SCALE("各地の震度に関する情報"),
    FOREIGN("遠地地震に関する情報"),
    OTHER("その他の情報"),
    ;

    companion object {
        fun fromP2P(value: String?): QuakeInfoType = when (value) {
            "ScalePrompt" -> SCALE_PROMPT
            "Destination" -> DESTINATION
            "ScaleAndDestination" -> SCALE_AND_DESTINATION
            "DetailScale" -> DETAIL_SCALE
            "Foreign" -> FOREIGN
            else -> OTHER
        }
    }
}

data class ObservedPoint(
    val prefecture: String,
    val address: String,
    val intensity: Intensity,
    val isArea: Boolean,
)

/** 地震情報（震度速報・震源情報・各地の震度）。 */
data class Earthquake(
    val id: String,
    /** 同一地震を束ねるためのキー（発生時刻の文字列）。 */
    val groupKey: String,
    val originTime: Instant?,
    val issuedAt: Instant?,
    val infoType: QuakeInfoType,
    val hypocenter: Hypocenter,
    val maxIntensity: Intensity,
    val domesticTsunami: DomesticTsunami,
    val points: List<ObservedPoint>,
    val comment: String? = null,
) {
    /**
     * 同一地震の情報を統合する。新しい（this）情報を優先し、不明な値は古い情報で補完する。
     */
    fun mergeOlder(older: Earthquake): Earthquake = copy(
        hypocenter = Hypocenter(
            name = hypocenter.name ?: older.hypocenter.name,
            latitude = hypocenter.latitude ?: older.hypocenter.latitude,
            longitude = hypocenter.longitude ?: older.hypocenter.longitude,
            depthKm = hypocenter.depthKm ?: older.hypocenter.depthKm,
            magnitude = hypocenter.magnitude ?: older.hypocenter.magnitude,
        ),
        maxIntensity = if (maxIntensity == Intensity.UNKNOWN) older.maxIntensity else maxIntensity,
        domesticTsunami = if (domesticTsunami == DomesticTsunami.UNKNOWN) older.domesticTsunami else domesticTsunami,
        points = points.ifEmpty { older.points },
        originTime = originTime ?: older.originTime,
    )
}

enum class EewSource(val label: String) { P2P("P2P地震情報"), WOLFX("Wolfx"), TEST("テスト") }

/** 緊急地震速報の予測対象地域。 */
data class EewArea(
    val name: String,
    val prefecture: String?,
    val intensityFrom: Intensity,
    /** null は「〜程度以上」。 */
    val intensityTo: Intensity?,
    val arrivalTime: Instant?,
    val isWarning: Boolean,
    val hasArrived: Boolean,
) {
    val intensityText: String
        get() = when {
            intensityTo == null -> "${intensityFrom.displayName}以上"
            intensityTo == intensityFrom -> intensityFrom.displayName
            else -> "${intensityFrom.displayName}〜${intensityTo.label}"
        }
}

/** 緊急地震速報（予報・警報）。同一 [eventId] で [serial] が増える続報として更新される。 */
data class EewAlert(
    val eventId: String,
    val serial: Int,
    val source: EewSource,
    val issuedAt: Instant?,
    val originTime: Instant?,
    val hypocenter: Hypocenter,
    val maxIntensity: Intensity,
    /** この報が警報か。 */
    val isWarning: Boolean,
    val isFinal: Boolean,
    val isCancelled: Boolean,
    /** PLUM法などによる仮定震源要素か。 */
    val isAssumption: Boolean,
    val isTraining: Boolean,
    val areas: List<EewArea>,
    /** 端末で受信した時刻（失効判定に使用）。 */
    val receivedAt: Instant = Instant.EPOCH,
    /** このイベントで一度でも警報が発表されたか。 */
    val warningIssued: Boolean = isWarning,
) {
    val title: String
        get() = buildString {
            append("緊急地震速報")
            append(if (warningIssued) "（警報）" else "（予報）")
            if (isCancelled) append(" 取消") else if (isFinal) append(" 最終報") else append(" 第${serial}報")
        }
}

enum class TsunamiGrade(val label: String, val severity: Int) {
    MAJOR_WARNING("大津波警報", 3),
    WARNING("津波警報", 2),
    WATCH("津波注意報", 1),
    UNKNOWN("津波予報（不明）", 0),
    ;

    companion object {
        fun fromP2P(value: String?): TsunamiGrade = when (value) {
            "MajorWarning" -> MAJOR_WARNING
            "Warning" -> WARNING
            "Watch" -> WATCH
            else -> UNKNOWN
        }
    }
}

data class TsunamiArea(
    val name: String,
    val grade: TsunamiGrade,
    /** 直ちに津波が来襲すると予想されているか。 */
    val immediate: Boolean,
    val firstHeight: String?,
    val maxHeight: String?,
)

/** 津波予報（大津波警報・津波警報・津波注意報）。 */
data class TsunamiInfo(
    val id: String,
    val issuedAt: Instant?,
    val cancelled: Boolean,
    val areas: List<TsunamiArea>,
) {
    val highestGrade: TsunamiGrade?
        get() = if (cancelled) null else areas.maxByOrNull { it.grade.severity }?.grade

    val isActive: Boolean get() = !cancelled && areas.isNotEmpty()
}
