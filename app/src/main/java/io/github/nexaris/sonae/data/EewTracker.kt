package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.model.EewAlert
import java.time.Duration
import java.time.Instant

/**
 * 緊急地震速報の続報・取消報・複数ソースからの重複を整理する。
 *
 * - 同じイベントID の情報は1件にまとめ、報番号（serial）が古い情報は無視する。
 * - P2P地震情報と Wolfx の両方から同じ報を受信した場合も1回だけ処理する。
 * - 最終受信から [expireAfter] 経過したイベントは表示対象から外す。
 */
class EewTracker(
    private val clock: () -> Instant = Instant::now,
    private val expireAfter: Duration = Duration.ofMinutes(3),
    private val maxAge: Duration = Duration.ofMinutes(5),
) {
    sealed interface Result {
        /** 新しいイベントの第1報（このアプリでの初受信）。 */
        data class New(val alert: EewAlert) : Result

        /** 既知のイベントの続報・取消報。 */
        data class Updated(val alert: EewAlert, val previous: EewAlert) : Result {
            /** 警報への切り替え、または予想最大震度の引き上げ。 */
            val escalated: Boolean
                get() = (alert.warningIssued && !previous.warningIssued) ||
                    alert.maxIntensity.rank > previous.maxIntensity.rank
        }

        data object Ignored : Result
    }

    private val events = LinkedHashMap<String, EewAlert>()

    @Synchronized
    fun accept(incoming: EewAlert): Result {
        val now = clock()
        if (incoming.isTraining) return Result.Ignored
        // 端末の時計ずれも考慮しつつ、明らかに古い報（再接続時の再送など）は無視する
        val issued = incoming.issuedAt
        if (issued != null && Duration.between(issued, now) > maxAge) return Result.Ignored

        val prev = events[incoming.eventId]
        if (prev == null) {
            val alert = incoming.copy(receivedAt = now, warningIssued = incoming.isWarning)
            events[incoming.eventId] = alert
            return Result.New(alert)
        }
        val isNewerSerial = incoming.serial > prev.serial
        val sameSerialButMoreInfo = incoming.serial == prev.serial && (
            (incoming.isCancelled && !prev.isCancelled) ||
                (incoming.isWarning && !prev.warningIssued) ||
                (incoming.areas.size > prev.areas.size)
            )
        if (!isNewerSerial && !sameSerialButMoreInfo) return Result.Ignored

        val merged = incoming.copy(
            receivedAt = now,
            warningIssued = prev.warningIssued || incoming.isWarning,
            // ソースによって地域情報の有無が異なるため、空なら前報の地域を引き継ぐ
            areas = incoming.areas.ifEmpty { prev.areas },
            hypocenter = if (incoming.hypocenter.name == null) prev.hypocenter else incoming.hypocenter,
        )
        events[incoming.eventId] = merged
        return Result.Updated(merged, prev)
    }

    /** 現在有効な緊急地震速報（新しい順）。 */
    @Synchronized
    fun active(): List<EewAlert> {
        val now = clock()
        events.entries.removeAll { Duration.between(it.value.receivedAt, now) > expireAfter.multipliedBy(4) }
        return events.values
            .filter { Duration.between(it.receivedAt, now) <= expireAfter }
            .sortedByDescending { it.receivedAt }
    }

    @Synchronized
    fun removeWhere(predicate: (EewAlert) -> Boolean): Boolean = events.entries.removeAll { predicate(it.value) }

    @Synchronized
    fun clear() = events.clear()
}
