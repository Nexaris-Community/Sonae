package io.github.nexaris.sonae.data.model

/**
 * 気象庁震度階級。[rank] は大小比較用の序数。
 */
enum class Intensity(val label: String, val rank: Int) {
    UNKNOWN("不明", 0),
    I1("1", 1),
    I2("2", 2),
    I3("3", 3),
    I4("4", 4),
    I5L("5弱", 5),
    I5U("5強", 6),
    I6L("6弱", 7),
    I6U("6強", 8),
    I7("7", 9),
    ;

    val displayName: String get() = if (this == UNKNOWN) "震度不明" else "震度$label"

    /** 震度5弱以上は「強い揺れ」として扱う（気象庁の緊急地震速報（警報）基準に準拠）。 */
    val isStrong: Boolean get() = rank >= I5L.rank

    operator fun plus(other: Intensity): Intensity = if (other.rank > rank) other else this

    companion object {
        /** 通知しきい値として選べる震度。 */
        val selectable: List<Intensity> = listOf(I1, I2, I3, I4, I5L, I5U, I6L)

        /**
         * P2P地震情報 JSON API v2 の震度コード（10, 20, ... 70）から変換する。
         * 46 は「震度5弱以上と推定されるが震度情報を入手していない」を表す。
         */
        fun fromP2PScale(scale: Int): Intensity = when (scale) {
            10 -> I1
            20 -> I2
            30 -> I3
            40 -> I4
            45, 46 -> I5L
            50 -> I5U
            55 -> I6L
            60 -> I6U
            70 -> I7
            else -> UNKNOWN
        }

        /** "5弱" / "5-" / "６強" などの文字列表記から変換する。 */
        fun fromText(text: String?): Intensity {
            if (text.isNullOrBlank()) return UNKNOWN
            val normalized = text.trim()
                .map { c -> if (c in '０'..'９') '0' + (c - '０') else c }
                .joinToString("")
                .removePrefix("震度")
                .replace("＋", "+")
                .replace("－", "-")
                .replace("程度以上", "")
                .replace("以上", "")
            return when (normalized) {
                "1" -> I1
                "2" -> I2
                "3" -> I3
                "4" -> I4
                "5弱", "5-" -> I5L
                "5強", "5+" -> I5U
                "6弱", "6-" -> I6L
                "6強", "6+" -> I6U
                "7" -> I7
                else -> UNKNOWN
            }
        }

        fun fromName(name: String?): Intensity? = entries.firstOrNull { it.name == name }
    }
}
