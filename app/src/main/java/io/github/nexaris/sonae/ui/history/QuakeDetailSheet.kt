package io.github.nexaris.sonae.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.ui.components.BadgeSize
import io.github.nexaris.sonae.ui.components.IntensityBadge
import io.github.nexaris.sonae.util.JstTime

/** 地震の詳細（震源要素と各地の震度）。 */
@Composable
fun QuakeDetailSheet(eq: Earthquake, onDismiss: () -> Unit) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    // 震度ごと → 都道府県ごとにまとめる
    val grouped = remember(eq) {
        eq.points.groupBy { it.intensity }.toSortedMap(compareByDescending { it.rank })
            .map { (intensity, points) ->
                intensity to points.groupBy { it.prefecture }.map { (pref, ps) -> pref to ps.joinToString("、") { it.address } }
            }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp),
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DetailRow("規模", eq.hypocenter.magnitudeText)
                    DetailRow("深さ", eq.hypocenter.depthText)
                    eq.hypocenter.latitude?.let { lat ->
                        DetailRow("震央", "北緯%.1f° 東経%.1f°".format(lat, eq.hypocenter.longitude ?: 0.0))
                    }
                    DetailRow("津波", eq.domesticTsunami.label)
                    DetailRow("情報", "${eq.infoType.label}（${JstTime.format(eq.issuedAt)}発表）")
                    eq.comment?.let { DetailRow("付加文", it) }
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
private fun DetailRow(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp).fillMaxWidth(0.2f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
