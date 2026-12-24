package io.github.nexaris.sonae.ui

import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.TsunamiGrade
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.ui.theme.EmergencyLevel

/** 現在の状況から、画面全体の配色を切り替える緊急度を求める。 */
fun emergencyLevelOf(activeEew: List<EewAlert>, tsunami: TsunamiInfo?): EmergencyLevel {
    val eewWarning = activeEew.any { it.warningIssued && !it.isCancelled }
    val tsunamiLevel = when (tsunami?.takeIf { it.isActive }?.highestGrade) {
        TsunamiGrade.MAJOR_WARNING -> EmergencyLevel.MAJOR_TSUNAMI_WARNING
        TsunamiGrade.WARNING -> EmergencyLevel.TSUNAMI_WARNING
        TsunamiGrade.WATCH -> EmergencyLevel.TSUNAMI_WATCH
        else -> EmergencyLevel.NONE
    }
    return if (eewWarning) EmergencyLevel.EEW_WARNING else tsunamiLevel
}
