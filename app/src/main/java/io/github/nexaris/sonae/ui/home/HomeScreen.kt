package io.github.nexaris.sonae.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.ui.MainUiState
import io.github.nexaris.sonae.ui.components.EewCard
import io.github.nexaris.sonae.ui.components.LatestQuakeCard
import io.github.nexaris.sonae.ui.components.QuakeListItem
import io.github.nexaris.sonae.ui.components.StatusLine
import io.github.nexaris.sonae.ui.components.TsunamiCard
import io.github.nexaris.sonae.ui.components.rememberNow
import io.github.nexaris.sonae.util.JstTime

@Composable
fun HomeScreen(
    state: MainUiState,
    contentInsets: WindowInsets,
    onRefresh: () -> Unit,
    onQuakeClick: (Earthquake) -> Unit,
    onShowHistory: () -> Unit,
    onEnableMonitoring: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pullState = rememberPullToRefreshState()
    val now = rememberNow()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = contentInsets,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Sonae") },
                subtitle = {
                    StatusLine(
                        state.connection,
                        "${state.connection.label}・最終更新 ${JstTime.clock(state.lastUpdated)}",
                    )
                },
                actions = {
                    if (state.refreshing) {
                        LoadingIndicator(Modifier.size(40.dp))
                    } else {
                        IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = "更新") }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.activeEew, key = { "eew-${it.eventId}" }) { alert ->
                    EewCard(
                        alert = alert,
                        now = now,
                        modifier = Modifier.animateItem(),
                        watchedPrefecture = state.settings.watchedPrefecture,
                    )
                }
                state.tsunami?.takeIf { it.isActive }?.let { info ->
                    item(key = "tsunami") { TsunamiCard(info, Modifier.animateItem()) }
                }
                if (state.activeEew.isEmpty() && state.tsunami?.isActive != true) {
                    item(key = "calm") { CalmCard() }
                }
                if (state.error != null && state.earthquakes.isNotEmpty()) {
                    item(key = "error-banner") { ErrorBanner(onRetry = onRefresh) }
                }
                if (!state.settings.backgroundMonitoring) {
                    item(key = "monitoring") { MonitoringPromptCard(onEnableMonitoring) }
                }
                val latest = state.earthquakes.firstOrNull()
                if (latest == null) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            if (state.error != null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("情報を取得できませんでした", style = MaterialTheme.typography.titleMedium)
                                    TextButton(onClick = onRefresh) { Text("再試行") }
                                }
                            } else {
                                LoadingIndicator()
                            }
                        }
                    }
                } else {
                    item(key = "latest") { LatestQuakeCard(latest, now, onClick = { onQuakeClick(latest) }) }
                    item(key = "recent-header") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "最近の地震",
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onShowHistory) { Text("すべて見る") }
                        }
                    }
                    items(state.earthquakes.drop(1).take(5), key = { "q-${it.groupKey}" }) { eq ->
                        QuakeListItem(eq, onClick = { onQuakeClick(eq) }, modifier = Modifier.animateItem())
                    }
                }
                item(key = "disclaimer") {
                    Text(
                        "本アプリは気象庁や公的機関の公式アプリではありません。" +
                            "テレビ・ラジオ・緊急速報メール等の公式情報とあわせてご利用ください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null)
            Text(
                "最新情報の取得に失敗しました",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
            ) {
                Text("再試行")
            }
        }
    }
}

@Composable
private fun CalmCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Row(
            Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(40.dp))
            Column {
                Text("現在、発表中の警報はありません", style = MaterialTheme.typography.titleLargeEmphasized)
                Text("緊急地震速報・津波警報等を受信すると、ここに表示されます。", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MonitoringPromptCard(onEnable: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                Text("常時監視はオフです", style = MaterialTheme.typography.titleMediumEmphasized)
            }
            Text(
                "アプリを閉じている間も緊急地震速報・津波警報を受信するには、常時監視をオンにしてください。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = onEnable,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) {
                Text("常時監視をオンにする")
            }
        }
    }
}
