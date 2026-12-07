package io.github.nexaris.sonae.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val base = Typography()

/**
 * Expressive Typography。最優先情報（震度・到達時間・津波の高さ）を示す Display / Emphasized 系は
 * 太く大きく、本文は読みやすさを優先する。
 */
val SonaeTypography = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Black),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Black),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium,
    titleSmall = base.titleSmall,
    bodyLarge = base.bodyLarge,
    bodyMedium = base.bodyMedium,
    bodySmall = base.bodySmall,
    labelLarge = base.labelLarge,
    labelMedium = base.labelMedium,
    labelSmall = base.labelSmall,
    displayLargeEmphasized = base.displayLargeEmphasized.heavy(96),
    displayMediumEmphasized = base.displayMediumEmphasized.heavy(64),
    displaySmallEmphasized = base.displaySmallEmphasized.heavy(44),
    headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontWeight = FontWeight.Black),
    headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontWeight = FontWeight.ExtraBold),
    titleLargeEmphasized = base.titleLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    titleMediumEmphasized = base.titleMediumEmphasized.copy(fontWeight = FontWeight.Bold),
    titleSmallEmphasized = base.titleSmallEmphasized.copy(fontWeight = FontWeight.Bold),
    bodyLargeEmphasized = base.bodyLargeEmphasized,
    bodyMediumEmphasized = base.bodyMediumEmphasized,
    bodySmallEmphasized = base.bodySmallEmphasized,
    labelLargeEmphasized = base.labelLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    labelMediumEmphasized = base.labelMediumEmphasized.copy(fontWeight = FontWeight.Bold),
    labelSmallEmphasized = base.labelSmallEmphasized.copy(fontWeight = FontWeight.Bold),
)

private fun TextStyle.heavy(size: Int) = copy(
    fontWeight = FontWeight.Black,
    fontSize = size.sp,
    lineHeight = (size * 1.05).sp,
    letterSpacing = 0.sp,
)
