package io.github.nexaris.sonae.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** 現在の緊急度。緊急時専用の UI 分岐に使う。 */
val LocalEmergencyLevel = compositionLocalOf { EmergencyLevel.NONE }

/**
 * Sonae のテーマ。
 *
 * - 平常時: 端末の壁紙になじむ Dynamic Color（Android 12+）またはブランドカラー
 * - 緊急時: [EmergencyLevel] に応じた高コントラストの固定配色へスプリングモーションで切り替え
 */
@Composable
fun SonaeTheme(
    emergency: EmergencyLevel = EmergencyLevel.NONE,
    dynamicColor: Boolean = true,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val target = when {
        emergency != EmergencyLevel.NONE -> emergencyColorScheme(emergency)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> SonaeDarkScheme
        else -> SonaeLightScheme
    }
    CompositionLocalProvider(LocalEmergencyLevel provides emergency) {
        MaterialExpressiveTheme(
            colorScheme = animateColorScheme(target),
            motionScheme = MotionScheme.expressive(),
            typography = SonaeTypography,
            content = content,
        )
    }
}

@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme {
    val spec: AnimationSpec<Color> = spring(stiffness = 300f)
    @Composable
    fun Color.animate(): Color = animateColorAsState(this, spec, label = "scheme").value
    return target.copy(
        primary = target.primary.animate(),
        onPrimary = target.onPrimary.animate(),
        primaryContainer = target.primaryContainer.animate(),
        onPrimaryContainer = target.onPrimaryContainer.animate(),
        secondaryContainer = target.secondaryContainer.animate(),
        onSecondaryContainer = target.onSecondaryContainer.animate(),
        tertiary = target.tertiary.animate(),
        onTertiary = target.onTertiary.animate(),
        tertiaryContainer = target.tertiaryContainer.animate(),
        onTertiaryContainer = target.onTertiaryContainer.animate(),
        error = target.error.animate(),
        onError = target.onError.animate(),
        errorContainer = target.errorContainer.animate(),
        onErrorContainer = target.onErrorContainer.animate(),
        background = target.background.animate(),
        onBackground = target.onBackground.animate(),
        surface = target.surface.animate(),
        onSurface = target.onSurface.animate(),
        surfaceVariant = target.surfaceVariant.animate(),
        onSurfaceVariant = target.onSurfaceVariant.animate(),
        surfaceContainer = target.surfaceContainer.animate(),
        surfaceContainerLow = target.surfaceContainerLow.animate(),
        surfaceContainerHigh = target.surfaceContainerHigh.animate(),
        surfaceContainerHighest = target.surfaceContainerHighest.animate(),
        outline = target.outline.animate(),
        outlineVariant = target.outlineVariant.animate(),
    )
}
