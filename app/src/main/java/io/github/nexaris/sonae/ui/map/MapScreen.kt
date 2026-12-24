package io.github.nexaris.sonae.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.nexaris.sonae.data.model.Earthquake
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.ui.MainUiState
import io.github.nexaris.sonae.ui.components.BadgeSize
import io.github.nexaris.sonae.ui.components.IntensityBadge
import io.github.nexaris.sonae.ui.components.rememberNow
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import io.github.nexaris.sonae.ui.theme.LocalEmergencyLevel
import io.github.nexaris.sonae.ui.theme.intensityColors
import io.github.nexaris.sonae.ui.theme.onTsunamiGradeColor
import io.github.nexaris.sonae.ui.theme.tsunamiGradeColor
import io.github.nexaris.sonae.util.JstTime
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource

private val JAPAN_BOUNDS = LatLngBounds.from(46.0, 149.0, 24.0, 122.5)

private const val SRC_QUAKES = "quakes"
private const val SRC_EEW = "eew"
private const val SRC_WAVES = "waves"
private const val LAYER_QUAKES = "quake-circles"

/** 震源マップ。地理院タイルの上に震央（震度で色分け）と緊急地震速報の推定波面を描く。 */
@Composable
fun MapScreen(
    state: MainUiState,
    contentInsets: WindowInsets,
    onRefresh: () -> Unit,
    focusedQuake: Earthquake? = null,
    onFocusConsumed: () -> Unit = {},
    onQuakeDetail: (Earthquake) -> Unit = {},
) {
    var tile by rememberSaveable { mutableStateOf(GsiTile.PALE) }
    var showQuakes by rememberSaveable { mutableStateOf(true) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Earthquake?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val dark = isSystemInDarkTheme() || LocalEmergencyLevel.current != EmergencyLevel.NONE
    val now = rememberNow()
    val quakes = state.earthquakes.take(100)

    val mapView = rememberMapViewWithLifecycle()

    val currentQuakes by rememberUpdatedState(quakes)
    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(JAPAN_BOUNDS, 32))
            m.addOnMapClickListener { point ->
                val features = m.queryRenderedFeatures(m.projection.toScreenLocation(point), LAYER_QUAKES)
                val key = features.firstOrNull()?.getStringProperty("key")
                selected = currentQuakes.firstOrNull { it.groupKey == key }
                key != null
            }
            map = m
        }
    }
    // スタイル（タイル種別・ダーク）の読み込み
    LaunchedEffect(map, tile, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(MapGeoJson.gsiStyle(tile, dark))) { s ->
            setupLayers(s)
            style = s
        }
    }

    LaunchedEffect(style, quakes, showQuakes, selected) {
        val s = style ?: return@LaunchedEffect
        (s.getSource(SRC_QUAKES) as? GeoJsonSource)?.setGeoJson(
            MapGeoJson.earthquakes(if (showQuakes) quakes else emptyList(), selected?.groupKey),
        )
    }
    // 緊急地震速報の発表中のみ、波面を毎秒更新する
    LaunchedEffect(style, state.activeEew, if (state.activeEew.isEmpty()) null else now) {
        val s = style ?: return@LaunchedEffect
        (s.getSource(SRC_EEW) as? GeoJsonSource)?.setGeoJson(MapGeoJson.eewEpicenters(state.activeEew))
        (s.getSource(SRC_WAVES) as? GeoJsonSource)?.setGeoJson(MapGeoJson.eewWaves(state.activeEew, now))
    }
    // 緊急地震速報を受信したら震央へ移動
    val eewKey = state.activeEew.firstOrNull()?.eventId
    LaunchedEffect(map, eewKey) {
        val h = state.activeEew.firstOrNull()?.hypocenter ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        if (h.latitude != null && h.longitude != null) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(h.latitude, h.longitude), 6.0), 800)
        }
    }
    // 履歴・詳細シートから指定された地震の震央へ移動
    LaunchedEffect(map, focusedQuake) {
        val eq = focusedQuake ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        selected = eq
        val h = eq.hypocenter
        if (h.latitude != null && h.longitude != null) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(h.latitude, h.longitude), 7.0), 700)
        }
        onFocusConsumed()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = top + 12.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            ) {
                Text(
                    "震央マップ（直近${quakes.count { it.hypocenter.hasLocation }}件）・${tile.label}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            state.tsunami?.takeIf { it.isActive }?.let { info ->
                val grade = info.highestGrade
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = tsunamiGradeColor(grade),
                    contentColor = onTsunamiGradeColor(grade),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Waves, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            "${grade?.label ?: "津波予報"}発表中（沿岸部の情報はホームで確認）",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            selected?.let { eq ->
                SelectedQuakeCard(
                    eq = eq,
                    onClick = { onQuakeDetail(eq) },
                    onClose = { selected = null },
                )
            }
        }

        val bottom = contentInsets.asPaddingValues().calculateBottomPadding()
        if (showLegend) {
            MapLegendCard(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottom + 88.dp, start = 16.dp, end = 16.dp),
            )
        }
        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottom + 16.dp),
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            floatingActionButton = {
                FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "手動更新")
                }
            },
        ) {
            ToolbarIcon("日本全体を表示") {
                IconButton(onClick = { map?.animateCamera(CameraUpdateFactory.newLatLngBounds(JAPAN_BOUNDS, 32), 600) }) {
                    Icon(Icons.Rounded.Public, contentDescription = "日本全体を表示")
                }
            }
            ToolbarIcon("最新の震央へ移動") {
                IconButton(onClick = {
                    val target = state.activeEew.firstOrNull()?.hypocenter
                        ?.takeIf { it.hasLocation }
                        ?: quakes.firstOrNull { it.hypocenter.hasLocation }?.hypocenter
                    target?.let {
                        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude!!, it.longitude!!), 6.5), 600)
                    }
                }) {
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "最新の震央へ移動")
                }
            }
            ToolbarIcon(if (showQuakes) "震央レイヤーを隠す" else "震央レイヤーを表示") {
                IconToggleButton(checked = showQuakes, onCheckedChange = { showQuakes = it }) {
                    Icon(
                        if (showQuakes) Icons.Rounded.Layers else Icons.Rounded.LayersClear,
                        contentDescription = "震央レイヤー",
                    )
                }
            }
            ToolbarIcon(if (showLegend) "凡例を閉じる" else "凡例を表示") {
                IconToggleButton(checked = showLegend, onCheckedChange = { showLegend = it }) {
                    Icon(Icons.Rounded.Info, contentDescription = "凡例")
                }
            }
            ToolbarIcon("地図の種類を切り替え") {
                IconButton(onClick = { tile = if (tile == GsiTile.PALE) GsiTile.STANDARD else GsiTile.PALE }) {
                    Icon(Icons.Rounded.Map, contentDescription = "地図の種類: ${tile.label}")
                }
            }
        }
    }
}

@Composable
private fun MapLegendCard(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendSwatch(Color(0xFF2979FF), "P波（初期微動）")
                LegendSwatch(Color(0xFFFF1744), "S波（主要動）")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(Intensity.I1, Intensity.I2, Intensity.I3, Intensity.I4, Intensity.I5L, Intensity.I5U, Intensity.I6L, Intensity.I6U, Intensity.I7)
                    .forEach { intensity ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .background(intensityColors(intensity).container, CircleShape),
                            )
                            Text(intensity.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
            }
        }
    }
}

@Composable
private fun LegendSwatch(color: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .background(color, CircleShape),
        )
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ToolbarIcon(tooltip: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) { content() }
}

@Composable
private fun SelectedQuakeCard(eq: Earthquake, onClick: () -> Unit, onClose: () -> Unit) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IntensityBadge(eq.maxIntensity, size = BadgeSize.Medium)
            Column(Modifier.weight(1f)) {
                Text(eq.hypocenter.name ?: "震源調査中", style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    "${JstTime.format(eq.originTime)}・${eq.hypocenter.magnitudeText}・${eq.hypocenter.depthText}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "タップして詳細を表示",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "閉じる") }
        }
    }
}

private fun setupLayers(style: Style) {
    style.addSource(GeoJsonSource(SRC_WAVES, MapGeoJson.eewWaves(emptyList(), java.time.Instant.now())))
    style.addSource(GeoJsonSource(SRC_QUAKES, MapGeoJson.earthquakes(emptyList(), null)))
    style.addSource(GeoJsonSource(SRC_EEW, MapGeoJson.eewEpicenters(emptyList())))

    val isS = Expression.eq(Expression.get("kind"), Expression.literal("s"))
    style.addLayer(
        FillLayer("wave-fill", SRC_WAVES).withProperties(
            PropertyFactory.fillColor(Expression.switchCase(isS, Expression.color(0x33FF1744), Expression.color(0x002979FF))),
        ),
    )
    style.addLayer(
        LineLayer("wave-line", SRC_WAVES).withProperties(
            PropertyFactory.lineColor(
                Expression.switchCase(isS, Expression.color(0xFFFF1744.toInt()), Expression.color(0xFF2979FF.toInt())),
            ),
            PropertyFactory.lineWidth(2.5f),
        ),
    )
    style.addLayer(
        CircleLayer(LAYER_QUAKES, SRC_QUAKES).withProperties(
            PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
            PropertyFactory.circleRadius(
                Expression.interpolate(
                    Expression.linear(),
                    Expression.get("rank"),
                    Expression.stop(0, 5f),
                    Expression.stop(4, 9f),
                    Expression.stop(9, 16f),
                ),
            ),
            PropertyFactory.circleStrokeColor(
                Expression.switchCase(
                    Expression.get("latest"),
                    Expression.color(0xFFD50000.toInt()),
                    Expression.color(0xFF263238.toInt()),
                ),
            ),
            PropertyFactory.circleStrokeWidth(
                Expression.switchCase(Expression.get("latest"), Expression.literal(3f), Expression.literal(1f)),
            ),
            PropertyFactory.circleOpacity(0.9f),
        ),
    )
    style.addLayer(
        CircleLayer("eew-epicenter", SRC_EEW).withProperties(
            PropertyFactory.circleColor(Expression.color(0xFFFFFFFF.toInt())),
            PropertyFactory.circleRadius(10f),
            PropertyFactory.circleStrokeColor(Expression.color(0xFFD50000.toInt())),
            PropertyFactory.circleStrokeWidth(5f),
        ),
    )
}

/** MapView のライフサイクルを Compose のライフサイクルに連動させる。 */
@Composable
private fun rememberMapViewWithLifecycle(): MapView {
    val context = LocalContext.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }
    return mapView
}
