package io.github.nexaris.sonae.ui

import io.github.nexaris.sonae.data.TestData.T0
import io.github.nexaris.sonae.data.TestData.eew
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class EmergencyStateTest {
    private fun tsunami(vararg grades: TsunamiGrade, cancelled: Boolean = false) =
        TsunamiInfo("t", T0, cancelled, grades.map { TsunamiArea("area-$it", it, false, null, null) })

    @Test
    fun calmWhenNothingIsActive() {
        assertEquals(EmergencyLevel.NONE, emergencyLevelOf(emptyList(), null))
        assertEquals(EmergencyLevel.NONE, emergencyLevelOf(listOf(eew(warning = false)), null))
        assertEquals(EmergencyLevel.NONE, emergencyLevelOf(emptyList(), tsunami(TsunamiGrade.WARNING, cancelled = true)))
    }

    @Test
    fun highestTsunamiGradeWins() {
        assertEquals(EmergencyLevel.TSUNAMI_WATCH, emergencyLevelOf(emptyList(), tsunami(TsunamiGrade.WATCH)))
        assertEquals(
            EmergencyLevel.MAJOR_TSUNAMI_WARNING,
            emergencyLevelOf(emptyList(), tsunami(TsunamiGrade.WATCH, TsunamiGrade.MAJOR_WARNING, TsunamiGrade.WARNING)),
        )
    }

    @Test
    fun eewWarningTakesPriority() {
        assertEquals(
            EmergencyLevel.EEW_WARNING,
            emergencyLevelOf(listOf(eew(warning = true)), tsunami(TsunamiGrade.MAJOR_WARNING)),
        )
        assertEquals(EmergencyLevel.NONE, emergencyLevelOf(listOf(eew(warning = true, cancelled = true)), null))
    }
}
