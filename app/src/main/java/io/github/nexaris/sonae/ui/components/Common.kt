package io.github.nexaris.sonae.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.ConnectionStatus
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.ui.theme.intensityColors
import kotlinx.coroutines.delay
import java.time.Instant

/** 1秒ごとに更新される現在時刻。カウントダウン表示に使う。 */
@Composable
fun rememberNow(periodMillis: Long = 1_000L): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(periodMillis) {
        while (true) {
            now = Instant.now()
            delay(periodMillis - (System.currentTimeMillis() % periodMillis))
        }
    }
    return now
}

enum class BadgeSize(val box: Dp) { Small(40.dp), Medium(56.dp), Large(96.dp) }

/**
 * 震度を表すバッジ。M3 Expressive の MaterialShapes（クッキー形状）で強い揺れほど目立たせる。
 */
@Composable
fun IntensityBadge(
    intensity: Intensity,
    modifier: Modifier = Modifier,
    size: BadgeSize = BadgeSize.Medium,
    outlined: Boolean = false,
) {
    val colors = intensityColors(intensity)
    val shape = when {
        intensity.rank >= Intensity.I6L.rank -> MaterialShapes.Cookie9Sided.toShape()
        intensity.isStrong -> MaterialShapes.Cookie6Sided.toShape()
        else -> MaterialShapes.Square.toShape()
    }
    val style = when (size) {
        BadgeSize.Small -> MaterialTheme.typography.titleMediumEmphasized
        BadgeSize.Medium -> MaterialTheme.typography.headlineSmallEmphasized
        BadgeSize.Large -> MaterialTheme.typography.displaySmallEmphasized
    }
    Surface(
        modifier = modifier
            .size(size.box)
            .semantics { contentDescription = intensity.displayName },
        shape = shape,
        color = colors.container,
        contentColor = colors.content,
        border = if (outlined) BorderStroke(if (size == BadgeSize.Large) 3.dp else 2.dp, Color.White) else null,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = if (intensity == Intensity.UNKNOWN) "?" else intensity.label,
                style = style,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/** 接続状態のインジケーター（接続中は点滅）。 */
@Composable
fun ConnectionDot(status: ConnectionStatus, modifier: Modifier = Modifier) {
    val color = when (status) {
        ConnectionStatus.CONNECTED -> Color(0xFF2E7D32)
        ConnectionStatus.PARTIAL -> Color(0xFFF9A825)
        ConnectionStatus.CONNECTING -> Color(0xFF1E88E5)
        ConnectionStatus.OFFLINE -> Color(0xFF9E9E9E)
    }
    val alpha = if (status == ConnectionStatus.CONNECTING) {
        val transition = rememberInfiniteTransition(label = "dot")
        transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "alpha",
        ).value
    } else {
        1f
    }
    Box(
        modifier
            .size(10.dp)
            .alpha(alpha)
            .background(color, CircleShape),
    )
}

@Composable
fun StatusLine(status: ConnectionStatus, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConnectionDot(status)
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
