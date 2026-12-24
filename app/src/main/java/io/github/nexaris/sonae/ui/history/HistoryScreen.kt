package io.github.nexaris.sonae.ui.history

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.ui.MainUiState
import io.github.nexaris.sonae.ui.components.QuakeListItem

/** 地震履歴の絞り込み条件。 */
enum class HistoryFilter(val label: String, val predicate: (Earthquake) -> Boolean) {
    ALL("すべて", { true }),
    I3("震度3以上", { it.maxIntensity.rank >= Intensity.I3.rank }),
    I5("震度5弱以上", { it.maxIntensity.rank >= Intensity.I5L.rank }),
    TSUNAMI("津波あり", { it.domesticTsunami.isConcern }),
}

/** 絞り込み条件と検索クエリ（震源地・都道府県・市区町村）で地震一覧を抽出する純粋関数。 */
fun filterEarthquakes(
    earthquakes: List<Earthquake>,
    filter: HistoryFilter,
    query: String,
): List<Earthquake> {
    val trimmed = query.trim()
    return earthquakes.filter { eq ->
        if (!filter.predicate(eq)) return@filter false
        if (trimmed.isEmpty()) return@filter true
        eq.hypocenter.name?.contains(trimmed, ignoreCase = true) == true ||
            eq.points.any {
                it.prefecture.contains(trimmed, ignoreCase = true) ||
                    it.address.contains(trimmed, ignoreCase = true)
            }
    }
}

@Composable
fun HistoryScreen(
    state: MainUiState,
    contentInsets: WindowInsets,
    onRefresh: () -> Unit,
    onQuakeClick: (Earthquake) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pullState = rememberPullToRefreshState()
    val list = remember(state.earthquakes, filter, query) {
        filterEarthquakes(state.earthquakes, filter, query)
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = contentInsets,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("地震履歴") },
                subtitle = { Text("${list.size}件・P2P地震情報（気象庁発表）") },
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
                    top = 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "filters") {
                    FilterButtonGroup(filter, onSelect = { filter = it })
                }
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        placeholder = { Text("震源地・都道府県で検索") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "検索をクリア")
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = CircleShape,
                    )
                }
                if (list.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Rounded.SearchOff,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("該当する地震はありません", style = MaterialTheme.typography.bodyLarge)
                            if (filter != HistoryFilter.ALL || query.isNotBlank()) {
                                FilledTonalButton(onClick = {
                                    filter = HistoryFilter.ALL
                                    query = ""
                                }) {
                                    Text("条件をリセット")
                                }
                            }
                        }
                    }
                }
                items(list, key = { it.groupKey }) { eq ->
                    QuakeListItem(eq, onClick = { onQuakeClick(eq) }, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

/**
 * 接続型ボタングループ（Connected ButtonGroup）。選択状態を形状変化で伝える M3 Expressive のパターン。
 */
@Composable
fun FilterButtonGroup(selected: HistoryFilter, onSelect: (HistoryFilter) -> Unit, modifier: Modifier = Modifier) {
    val options = HistoryFilter.entries
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            val checked = option == selected
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                if (checked) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                }
                Text(option.label, maxLines = 1)
            }
        }
    }
}
