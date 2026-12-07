package io.github.nexaris.sonae.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.TsunamiArea
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.ui.theme.onTsunamiGradeColor
import io.github.nexaris.sonae.ui.theme.tsunamiGradeColor
import io.github.nexaris.sonae.util.JstTime

/** 発表中の津波予報。区分（大津波警報・津波警報・津波注意報）ごとに気象庁の配色で表示する。 */
@Composable
fun TsunamiCard(info: TsunamiInfo, modifier: Modifier = Modifier) {
    val grade = info.highestGrade
    val container = tsunamiGradeColor(grade)
    val content = onTsunamiGradeColor(grade)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Waves, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    grade?.label ?: "津波予報",
                    style = MaterialTheme.typography.displaySmallEmphasized,
                )
            }
            if ((grade?.severity ?: 0) >= 2) {
                Text(
                    "ただちに海岸・河口から離れ、高台や避難ビルへ避難してください",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                )
            } else {
                Text("海の中や海岸付近は危険です。海から離れてください。", style = MaterialTheme.typography.titleMedium)
            }
            info.areas.groupBy { it.grade }.entries.sortedByDescending { it.key.severity }.forEach { (g, areas) ->
                Surface(
                    color = tsunamiGradeColor(g),
                    contentColor = onTsunamiGradeColor(g),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(2.dp, content.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(g.label, style = MaterialTheme.typography.titleMediumEmphasized)
                        areas.forEach { TsunamiAreaRow(it) }
                    }
                }
            }
            Text("${JstTime.format(info.issuedAt)} 気象庁発表", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TsunamiAreaRow(area: TsunamiArea) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(area.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            area.maxHeight?.let { Text("予想 $it", style = MaterialTheme.typography.titleMediumEmphasized) }
            val first = if (area.immediate) "ただちに来襲" else area.firstHeight
            first?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
