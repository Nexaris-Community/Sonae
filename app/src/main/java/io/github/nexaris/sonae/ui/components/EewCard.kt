package io.github.nexaris.sonae.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.EewArea
import io.github.nexaris.sonae.data.model.EewSource
import io.github.nexaris.sonae.ui.theme.JmaColors
import io.github.nexaris.sonae.util.JstTime
import java.time.Duration
import java.time.Instant

/**
 * 緊急地震速報のメインカード。予想最大震度と主要動の到達までの時間を最優先で大きく表示する。
 */
@Composable
fun EewCard(
    alert: EewAlert,
    now: Instant,
    modifier: Modifier = Modifier,
    maxAreas: Int = 8,
    watchedPrefecture: String? = null,
) {
    val warning = alert.warningIssued && !alert.isCancelled
    val container = when {
        alert.isCancelled -> MaterialTheme.colorScheme.surfaceContainerHigh
        warning -> JmaColors.EewRed
        else -> Color(0xFFF57C00)
    }
    val content = if (alert.isCancelled) MaterialTheme.colorScheme.onSurface else Color.White
    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
            .semantics { liveRegion = LiveRegionMode.Assertive },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    alert.title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.weight(1f),
                )
            }
            if (alert.source == EewSource.TEST) {
                Text("【テスト】これは動作確認用の表示です", style = MaterialTheme.typography.labelLargeEmphasized)
            }
            if (alert.isCancelled) {
                Text("この緊急地震速報は取り消されました。", style = MaterialTheme.typography.titleMedium)
                return@Column
            }
            if (warning) {
                Text(
                    "強い揺れに警戒してください",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IntensityBadge(alert.maxIntensity, size = BadgeSize.Large, outlined = true)
                Column(Modifier.weight(1f)) {
                    Text("予想最大震度", style = MaterialTheme.typography.labelLarge)
                    Text(
                        alert.hypocenter.name ?: "震源調査中",
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${alert.hypocenter.magnitudeText}・${alert.hypocenter.depthText}" +
                            if (alert.isAssumption) "（仮定震源）" else "",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    alert.originTime?.let {
                        Text(
                            "発生 ${JstTime.clock(it)}（${elapsedText(it, now)}経過）",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            val orderedAreas = if (watchedPrefecture.isNullOrBlank()) {
                alert.areas
            } else {
                val (mine, others) = alert.areas.partition { areaMatchesPrefecture(it, watchedPrefecture) }
                mine + others
            }
            val areas = orderedAreas.take(maxAreas)
            if (areas.isNotEmpty()) {
                HorizontalDivider(color = content.copy(alpha = 0.3f))
                Text("主な予想地域と主要動の到達", style = MaterialTheme.typography.labelLarge)
                areas.forEach { area ->
                    EewAreaRow(
                        area = area,
                        now = now,
                        isMyArea = !watchedPrefecture.isNullOrBlank() && areaMatchesPrefecture(area, watchedPrefecture),
                    )
                }
                if (alert.areas.size > maxAreas) {
                    Text("ほか${alert.areas.size - maxAreas}地域", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "受信: ${alert.source.label}・第${alert.serial}報・${JstTime.clock(alert.issuedAt)}発表",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun areaMatchesPrefecture(area: EewArea, prefecture: String): Boolean {
    val short = prefecture.removeSuffix("都").removeSuffix("道").removeSuffix("府").removeSuffix("県")
    return area.prefecture?.contains(short) == true || area.name.contains(short)
}

@Composable
private fun EewAreaRow(area: EewArea, now: Instant, isMyArea: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IntensityBadge(area.intensityTo ?: area.intensityFrom, size = BadgeSize.Small, outlined = true)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    area.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isMyArea) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = Color.White,
                        contentColor = Color.Black,
                    ) {
                        Text(
                            "マイ地域",
                            style = MaterialTheme.typography.labelSmallEmphasized,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(area.intensityText, style = MaterialTheme.typography.bodySmall)
        }
        Surface(shape = MaterialTheme.shapes.large, color = Color.Black.copy(alpha = 0.25f), contentColor = Color.White) {
            Text(
                arrivalText(area, now),
                style = MaterialTheme.typography.titleMediumEmphasized,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

fun arrivalText(area: EewArea, now: Instant): String {
    if (area.hasArrived) return "到達済み"
    val t = area.arrivalTime ?: return "--"
    val sec = Duration.between(now, t).seconds
    return if (sec <= 0) "到達" else "あと${sec}秒"
}

private fun elapsedText(origin: Instant, now: Instant): String {
    val sec = Duration.between(origin, now).seconds.coerceAtLeast(0)
    return if (sec < 60) "${sec}秒" else "${sec / 60}分${sec % 60}秒"
}
