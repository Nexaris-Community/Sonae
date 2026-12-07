package io.github.nexaris.sonae.util

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoField

/** 気象庁・各APIの日時（日本時間）を扱うユーティリティ。 */
object JstTime {
    val ZONE: ZoneId = ZoneId.of("Asia/Tokyo")

    /** "2026/12/07 23:09:00", "2026/12/07 23:09", "2026/12/07 23:09:00.123" を受け付ける。 */
    private val PARSER: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern("uuuu/MM/dd HH:mm")
        .optionalStart().appendPattern(":ss").optionalEnd()
        .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
        .toFormatter()

    private val FULL = DateTimeFormatter.ofPattern("M月d日 H:mm").withZone(ZONE)
    private val FULL_SEC = DateTimeFormatter.ofPattern("M月d日 H:mm:ss").withZone(ZONE)
    private val CLOCK = DateTimeFormatter.ofPattern("H:mm:ss").withZone(ZONE)

    fun parse(text: String?): Instant? {
        if (text.isNullOrBlank()) return null
        return try {
            LocalDateTime.parse(text.trim().replace('-', '/'), PARSER).atZone(ZONE).toInstant()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun format(instant: Instant?): String = instant?.let { FULL.format(it) } ?: "--"
    fun formatWithSeconds(instant: Instant?): String = instant?.let { FULL_SEC.format(it) } ?: "--"
    fun clock(instant: Instant?): String = instant?.let { CLOCK.format(it) } ?: "--:--:--"

    /** 「3分前」のような相対表記。 */
    fun relative(instant: Instant?, now: Instant): String {
        if (instant == null) return ""
        val d = Duration.between(instant, now)
        return when {
            d.isNegative -> "まもなく"
            d.seconds < 60 -> "${d.seconds}秒前"
            d.toMinutes() < 60 -> "${d.toMinutes()}分前"
            d.toHours() < 24 -> "${d.toHours()}時間前"
            else -> "${d.toDays()}日前"
        }
    }
}
