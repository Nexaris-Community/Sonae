package io.github.nexaris.sonae.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.ui.components.BadgeSize
import io.github.nexaris.sonae.ui.components.IntensityBadge
import io.github.nexaris.sonae.util.JstTime

/** 地震の詳細（震源要素と各地の震度）。 */
@Composable
fun QuakeDetailSheet(
    eq: Earthquake,
    onDismiss: () -> Unit,
    watchedPrefecture: String? = null,
    onShowOnMap: ((Earthquake) -> Unit)? = null,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    // 震度ごと → 都道府県ごとにまとめる
    val grouped = remember(eq) {
        eq.points.groupBy { it.intensity }.toSortedMap(compareByDescending { it.rank })
            .map { (intensity, points) ->
                intensity to points.groupBy { it.prefecture }.map { (pref, ps) -> pref to ps.joinToString("、") { it.address } }
            }
    }
    val myAreaHighlight = remember(eq, watchedPrefecture) {
        if (watchedPrefecture.isNullOrBlank()) {
            null
        } else {
            val matching = eq.points.filter { it.prefecture == watchedPrefecture }
            val maxPoint = matching.maxByOrNull { it.intensity.rank }
            maxPoint?.let { it.intensity to matching.joinToString("、") { p -> p.address } }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IntensityBadge(eq.maxIntensity, size = BadgeSize.Large)
                    Column {
                        Text("最大${eq.maxIntensity.displayName}", style = MaterialTheme.typography.labelLarge)
                        Text(eq.hypocenter.name ?: "震源調査中", style = MaterialTheme.typography.headlineSmallEmphasized)
                        Text("${JstTime.format(eq.originTime)}頃発生", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricChip(
                        label = "規模",
                        value = eq.hypocenter.magnitudeText,
                        modifier = Modifier.weight(1f),
                    )
                    MetricChip(
                        label = "深さ",
                        value = eq.hypocenter.depthText,
                        modifier = Modifier.weight(1f),
                    )
                    MetricChip(
                        label = "津波",
                        value = if (eq.domesticTsunami.isConcern) "心配あり" else "心配なし",
                        highlight = eq.domesticTsunami.isConcern,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (eq.hypocenter.hasLocation && onShowOnMap != null) {
                item {
                    FilledTonalButton(
                        onClick = { onShowOnMap(eq) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text("マップで震央を見る")
                    }
                }
            }
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        eq.hypocenter.latitude?.let { lat ->
                            DetailRow("震央", "北緯%.1f° 東経%.1f°".format(lat, eq.hypocenter.longitude ?: 0.0))
                        }
                        DetailRow("津波詳細", eq.domesticTsunami.label)
                        DetailRow("情報", "${eq.infoType.label}（${JstTime.format(eq.issuedAt)}発表）")
                        eq.comment?.let { DetailRow("付加文", it) }
                    }
                }
            }
            if (myAreaHighlight != null && watchedPrefecture != null) {
                val (intensity, addresses) = myAreaHighlight
                item(key = "my-area") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IntensityBadge(intensity, size = BadgeSize.Small)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.Place, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(
                                        "マイ地域（$watchedPrefecture）の最大震度",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                Text(addresses, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (grouped.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    Text("各地の震度", style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.padding(top = 12.dp))
                }
            }
            items(grouped, key = { it.first.name }) { (intensity, prefs) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IntensityBadge(intensity, size = BadgeSize.Small)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        prefs.forEach { (pref, addresses) ->
                            Text(pref, style = MaterialTheme.typography.titleSmallEmphasized)
                            Text(addresses, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = if (highlight) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = if (highlight) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlight) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                value,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp).fillMaxWidth(0.24f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
