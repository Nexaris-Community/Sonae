package io.github.nexaris.sonae.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.data.model.TsunamiGrade

// ---- 平常時のブランドカラー（Dynamic Color 非対応端末・無効時） ----

val SonaeLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF2F5BAA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E2FF),
    onPrimaryContainer = Color(0xFF001A43),
    secondary = Color(0xFF575E71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE2F9),
    onSecondaryContainer = Color(0xFF141B2C),
    tertiary = Color(0xFF006A62),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF9EF2E6),
    onTertiaryContainer = Color(0xFF00201D),
    background = Color(0xFFF8F9FF),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF8F9FF),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEEF4),
    surfaceContainerHigh = Color(0xFFE6E8EE),
    surfaceContainerHighest = Color(0xFFE1E2E9),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0),
)

val SonaeDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFAEC6FF),
    onPrimary = Color(0xFF002E6C),
    primaryContainer = Color(0xFF104390),
    onPrimaryContainer = Color(0xFFD8E2FF),
    secondary = Color(0xFFC0C6DD),
    onSecondary = Color(0xFF293042),
    secondaryContainer = Color(0xFF404659),
    onSecondaryContainer = Color(0xFFDCE2F9),
    tertiary = Color(0xFF82D5CA),
    onTertiary = Color(0xFF003732),
    tertiaryContainer = Color(0xFF005049),
    onTertiaryContainer = Color(0xFF9EF2E6),
    background = Color(0xFF10131A),
    onBackground = Color(0xFFE1E2E9),
    surface = Color(0xFF10131A),
    onSurface = Color(0xFFE1E2E9),
    surfaceVariant = Color(0xFF44474F),
    onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0B0E14),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainer = Color(0xFF1D2026),
    surfaceContainerHigh = Color(0xFF272A31),
    surfaceContainerHighest = Color(0xFF32353C),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474F),
)

// ---- 緊急時の固定カラースキーム ----

/** 画面全体の配色を切り替える緊急度。値が大きいほど優先。 */
enum class EmergencyLevel(val priority: Int) {
    NONE(0),
    TSUNAMI_WATCH(1),
    TSUNAMI_WARNING(2),
    MAJOR_TSUNAMI_WARNING(3),
    EEW_WARNING(4),
}

/** 気象庁の津波警報等の配色に準じた色。 */
object JmaColors {
    val MajorTsunami = Color(0xFFC800FF)
    val TsunamiWarning = Color(0xFFFF2800)
    val TsunamiWatch = Color(0xFFFAF500)
    val EewRed = Color(0xFFD50000)
}

fun tsunamiGradeColor(grade: TsunamiGrade?): Color = when (grade) {
    TsunamiGrade.MAJOR_WARNING -> JmaColors.MajorTsunami
    TsunamiGrade.WARNING -> JmaColors.TsunamiWarning
    TsunamiGrade.WATCH -> JmaColors.TsunamiWatch
    else -> Color(0xFF9E9E9E)
}

fun onTsunamiGradeColor(grade: TsunamiGrade?): Color =
    if (grade == TsunamiGrade.WATCH) Color.Black else Color.White

/**
 * 高コントラストな緊急時配色。端末の壁紙やダークモード設定に関係なく固定する。
 */
fun emergencyColorScheme(level: EmergencyLevel): ColorScheme {
    val (accent, onAccent, tint) = when (level) {
        EmergencyLevel.EEW_WARNING -> Triple(JmaColors.EewRed, Color.White, Color(0xFF2A0505))
        EmergencyLevel.MAJOR_TSUNAMI_WARNING -> Triple(JmaColors.MajorTsunami, Color.White, Color(0xFF1E0628))
        EmergencyLevel.TSUNAMI_WARNING -> Triple(JmaColors.TsunamiWarning, Color.White, Color(0xFF2A0A05))
        EmergencyLevel.TSUNAMI_WATCH -> Triple(JmaColors.TsunamiWatch, Color.Black, Color(0xFF1F1E05))
        EmergencyLevel.NONE -> return SonaeDarkScheme
    }
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        secondary = Color.White,
        onSecondary = Color.Black,
        secondaryContainer = Color(0xFF3A3A3A),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFFFD54F),
        onTertiary = Color.Black,
        tertiaryContainer = Color(0xFF4A3B00),
        onTertiaryContainer = Color(0xFFFFE08A),
        error = Color(0xFFFF8A80),
        onError = Color.Black,
        errorContainer = JmaColors.EewRed,
        onErrorContainer = Color.White,
        background = tint,
        onBackground = Color.White,
        surface = tint,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF3A3A3A),
        onSurfaceVariant = Color(0xFFE0E0E0),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF161616),
        surfaceContainer = Color(0xFF1E1E1E),
        surfaceContainerHigh = Color(0xFF262626),
        surfaceContainerHighest = Color(0xFF303030),
        outline = Color(0xFFBDBDBD),
        outlineVariant = Color(0xFF5A5A5A),
    )
}

// ---- 震度の配色（気象庁の推計震度分布図の配色を参考） ----

data class IntensityColors(val container: Color, val content: Color)

fun intensityColors(intensity: Intensity): IntensityColors = when (intensity) {
    Intensity.UNKNOWN -> IntensityColors(Color(0xFF9E9E9E), Color.White)
    Intensity.I1 -> IntensityColors(Color(0xFFF2F2FF), Color(0xFF1A1A1A))
    Intensity.I2 -> IntensityColors(Color(0xFF00AAFF), Color.White)
    Intensity.I3 -> IntensityColors(Color(0xFF0041FF), Color.White)
    Intensity.I4 -> IntensityColors(Color(0xFFFAE696), Color(0xFF1A1A1A))
    Intensity.I5L -> IntensityColors(Color(0xFFFFE600), Color(0xFF1A1A1A))
    Intensity.I5U -> IntensityColors(Color(0xFFFF9900), Color(0xFF1A1A1A))
    Intensity.I6L -> IntensityColors(Color(0xFFFF2800), Color.White)
    Intensity.I6U -> IntensityColors(Color(0xFFA50021), Color.White)
    Intensity.I7 -> IntensityColors(Color(0xFFB40068), Color.White)
}
