package io.github.nexaris.sonae.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.util.JstTime
import java.time.Instant

/** 最新の地震の要約カード。 */
@Composable
fun LatestQuakeCard(eq: Earthquake, now: Instant, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IntensityBadge(eq.maxIntensity, size = BadgeSize.Large)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("最新の地震・${JstTime.relative(eq.originTime, now)}", style = MaterialTheme.typography.labelLarge)
                Text(
                    eq.hypocenter.name ?: "震源調査中",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${JstTime.format(eq.originTime)}頃・${eq.hypocenter.magnitudeText}・${eq.hypocenter.depthText}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    eq.domesticTsunami.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (eq.domesticTsunami.isConcern) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
            }
        }
    }
}

/** 地震履歴の1行。 */
@Composable
fun QuakeListItem(eq: Earthquake, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { IntensityBadge(eq.maxIntensity, size = BadgeSize.Medium) },
            supportingContent = {
                Text("${JstTime.format(eq.originTime)}頃・${eq.hypocenter.magnitudeText}・${eq.hypocenter.depthText}")
            },
            trailingContent = if (eq.domesticTsunami.isConcern) {
                {
                    AssistChip(
                        onClick = onClick,
                        label = { Text("津波") },
                        leadingIcon = { Icon(Icons.Rounded.Waves, null, Modifier.padding(0.dp)) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            labelColor = MaterialTheme.colorScheme.onErrorContainer,
                            leadingIconContentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    )
                }
            } else {
                null
            },
        ) {
                Text(
                    eq.hypocenter.name ?: "震源調査中",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
    }
}
