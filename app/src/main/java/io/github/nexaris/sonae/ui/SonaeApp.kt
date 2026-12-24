package io.github.nexaris.sonae.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.ui.components.DisclaimerDialog
import io.github.nexaris.sonae.ui.history.HistoryScreen
import io.github.nexaris.sonae.ui.history.QuakeDetailSheet
import io.github.nexaris.sonae.ui.home.HomeScreen
import io.github.nexaris.sonae.ui.map.MapScreen
import io.github.nexaris.sonae.ui.settings.SettingsScreen
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import kotlinx.coroutines.launch

enum class Destination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME("ホーム", Icons.Outlined.Home, Icons.Rounded.Home),
    HISTORY("履歴", Icons.Outlined.Timeline, Icons.Rounded.Timeline),
    MAP("マップ", Icons.Outlined.Map, Icons.Rounded.Map),
    SETTINGS("設定", Icons.Outlined.Settings, Icons.Rounded.Settings),
}

/**
 * アプリのルート。画面幅に応じて ShortNavigationBar（スマートフォン）と
 * WideNavigationRail（タブレット・折りたたみ・横向き）を切り替える。
 */
@Composable
fun SonaeApp(state: MainUiState, viewModel: MainViewModel, onDisclaimerAccepted: () -> Unit) {
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    var detail by remember { mutableStateOf<Earthquake?>(null) }
    var mapFocusQuake by remember { mutableStateOf<Earthquake?>(null) }
    var showDisclaimer by rememberSaveable { mutableStateOf(false) }
    val showEmergencyBadge = state.emergencyLevel != EmergencyLevel.NONE && destination != Destination.HOME

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (wide) {
                val railState = rememberWideNavigationRailState(
                    if (maxWidth >= 1000.dp) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed,
                )
                val scope = rememberCoroutineScope()
                Row(Modifier.fillMaxSize()) {
                    WideNavigationRail(
                        state = railState,
                        header = {
                            IconButton(
                                modifier = Modifier.padding(start = 24.dp),
                                onClick = { scope.launch { if (railState.targetValue == WideNavigationRailValue.Expanded) railState.collapse() else railState.expand() } },
                            ) {
                                if (railState.targetValue == WideNavigationRailValue.Expanded) {
                                    Icon(Icons.AutoMirrored.Rounded.MenuOpen, contentDescription = "メニューを閉じる")
                                } else {
                                    Icon(Icons.Rounded.Menu, contentDescription = "メニューを開く")
                                }
                            }
                        },
                    ) {
                        Destination.entries.forEach { d ->
                            WideNavigationRailItem(
                                selected = d == destination,
                                onClick = { destination = d },
                                icon = {
                                    DestinationIcon(
                                        destination = d,
                                        selected = d == destination,
                                        showBadge = d == Destination.HOME && showEmergencyBadge,
                                    )
                                },
                                label = { Text(d.label) },
                                railExpanded = railState.targetValue == WideNavigationRailValue.Expanded,
                            )
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        DestinationContent(
                            destination = destination,
                            state = state,
                            viewModel = viewModel,
                            contentInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.End),
                            focusedQuake = mapFocusQuake,
                            onFocusConsumed = { mapFocusQuake = null },
                            onNavigate = { destination = it },
                            onQuakeClick = { detail = it },
                            onShowDisclaimer = { showDisclaimer = true },
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        DestinationContent(
                            destination = destination,
                            state = state,
                            viewModel = viewModel,
                            contentInsets = WindowInsets(0, 0, 0, 0),
                            focusedQuake = mapFocusQuake,
                            onFocusConsumed = { mapFocusQuake = null },
                            onNavigate = { destination = it },
                            onQuakeClick = { detail = it },
                            onShowDisclaimer = { showDisclaimer = true },
                        )
                    }
                    ShortNavigationBar {
                        Destination.entries.forEach { d ->
                            ShortNavigationBarItem(
                                selected = d == destination,
                                onClick = { destination = d },
                                icon = {
                                    DestinationIcon(
                                        destination = d,
                                        selected = d == destination,
                                        showBadge = d == Destination.HOME && showEmergencyBadge,
                                    )
                                },
                                label = { Text(d.label) },
                            )
                        }
                    }
                }
            }
        }
    }

    detail?.let { eq ->
        QuakeDetailSheet(
            eq = eq,
            onDismiss = { detail = null },
            watchedPrefecture = state.settings.watchedPrefecture,
            onShowOnMap = { target ->
                detail = null
                mapFocusQuake = target
                destination = Destination.MAP
            },
        )
    }

    if (state.settingsLoaded && !state.settings.disclaimerAccepted) {
        DisclaimerDialog(requireAccept = true, onAccept = onDisclaimerAccepted, onDismiss = {})
    } else if (showDisclaimer) {
        DisclaimerDialog(requireAccept = false, onAccept = {}, onDismiss = { showDisclaimer = false })
    }
}

@Composable
private fun DestinationIcon(destination: Destination, selected: Boolean, showBadge: Boolean) {
    val icon: @Composable () -> Unit = {
        Icon(if (selected) destination.selectedIcon else destination.icon, contentDescription = null)
    }
    if (showBadge) {
        BadgedBox(
            badge = {
                Badge(containerColor = MaterialTheme.colorScheme.primary)
            },
        ) {
            icon()
        }
    } else {
        icon()
    }
}

@Composable
private fun DestinationContent(
    destination: Destination,
    state: MainUiState,
    viewModel: MainViewModel,
    contentInsets: WindowInsets,
    focusedQuake: Earthquake?,
    onFocusConsumed: () -> Unit,
    onNavigate: (Destination) -> Unit,
    onQuakeClick: (Earthquake) -> Unit,
    onShowDisclaimer: () -> Unit,
) {
    val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = destination,
        transitionSpec = { fadeIn(enterSpec) togetherWith fadeOut(exitSpec) },
        label = "destination",
    ) { d ->
        when (d) {
            Destination.HOME -> HomeScreen(
                state = state,
                contentInsets = contentInsets,
                onRefresh = viewModel::refresh,
                onQuakeClick = onQuakeClick,
                onShowHistory = { onNavigate(Destination.HISTORY) },
                onEnableMonitoring = { viewModel.setBackgroundMonitoring(true) },
            )
            Destination.HISTORY -> HistoryScreen(state, contentInsets, viewModel::refresh, onQuakeClick)
            Destination.MAP -> MapScreen(
                state = state,
                contentInsets = contentInsets,
                onRefresh = viewModel::refresh,
                focusedQuake = focusedQuake,
                onFocusConsumed = onFocusConsumed,
                onQuakeDetail = onQuakeClick,
            )
            Destination.SETTINGS -> SettingsScreen(state, viewModel, contentInsets, onShowDisclaimer)
        }
    }
}
