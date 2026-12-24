package io.github.nexaris.sonae.data

import io.github.nexaris.sonae.data.TestData.T0
import io.github.nexaris.sonae.data.TestData.eew
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.data.model.Intensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EewTrackerTest {
    private var now: Instant = T0
    private val tracker = EewTracker(clock = { now })

    @Test
    fun firstReportIsNew_followUpUpdatesSameEvent() {
        assertTrue(tracker.accept(eew(serial = 1)) is EewTracker.Result.New)
        now = now.plusSeconds(2)
        val r = tracker.accept(eew(serial = 2, max = Intensity.I5L, issuedAt = now))
        assertTrue(r is EewTracker.Result.Updated)
        r as EewTracker.Result.Updated
        assertTrue("震度の引き上げは escalated", r.escalated)
        assertEquals(1, tracker.active().size)
        assertEquals(2, tracker.active().single().serial)
    }

    @Test
    fun olderOrDuplicateSerialIsIgnored() {
        tracker.accept(eew(serial = 3))
        assertEquals(EewTracker.Result.Ignored, tracker.accept(eew(serial = 2)))
        assertEquals(EewTracker.Result.Ignored, tracker.accept(eew(serial = 3)))
    }

    @Test
    fun sameSerialFromOtherSourceIsIgnoredUnlessItAddsWarning() {
        tracker.accept(eew(serial = 1, source = EewSource.WOLFX, warning = false))
        val r = tracker.accept(eew(serial = 1, source = EewSource.P2P, warning = true))
        assertTrue(r is EewTracker.Result.Updated)
        assertTrue((r as EewTracker.Result.Updated).escalated)
        assertEquals(EewTracker.Result.Ignored, tracker.accept(eew(serial = 1, source = EewSource.WOLFX, warning = true)))
    }

    @Test
    fun warningStatusIsStickyAcrossFollowUps() {
        tracker.accept(eew(serial = 1, warning = true))
        val r = tracker.accept(eew(serial = 2, warning = false)) as EewTracker.Result.Updated
        assertTrue(r.alert.warningIssued)
        assertFalse(r.escalated)
    }

    @Test
    fun cancellationWithSameSerialIsAccepted() {
        tracker.accept(eew(serial = 4))
        val r = tracker.accept(eew(serial = 4, cancelled = true))
        assertTrue(r is EewTracker.Result.Updated)
        assertTrue(tracker.active().single().isCancelled)
    }

    @Test
    fun trainingAndStaleReportsAreIgnored() {
        assertEquals(EewTracker.Result.Ignored, tracker.accept(eew(training = true)))
        assertEquals(EewTracker.Result.Ignored, tracker.accept(eew(issuedAt = T0.minusSeconds(600))))
        assertTrue(tracker.active().isEmpty())
    }

    @Test
    fun eventsExpireAfterThreeMinutes() {
        tracker.accept(eew(serial = 1))
        now = now.plusSeconds(170)
        assertEquals(1, tracker.active().size)
        now = now.plusSeconds(20)
        assertTrue(tracker.active().isEmpty())
    }

    @Test
    fun multipleEventsAreTrackedIndependently() {
        tracker.accept(eew(eventId = "A"))
        now = now.plusSeconds(1)
        tracker.accept(eew(eventId = "B", issuedAt = now))
        assertEquals(listOf("B", "A"), tracker.active().map { it.eventId })
    }

    @Test
    fun removeWhereRemovesOnlyMatchingEvents() {
        tracker.accept(eew(eventId = "REAL", source = EewSource.WOLFX))
        now = now.plusSeconds(1)
        tracker.accept(eew(eventId = "TEST-1", source = EewSource.TEST, issuedAt = now))

        assertTrue(tracker.removeWhere { it.source == EewSource.TEST })
        assertFalse(tracker.removeWhere { it.source == EewSource.TEST })
        assertEquals(listOf("REAL"), tracker.active().map { it.eventId })
    }
}
