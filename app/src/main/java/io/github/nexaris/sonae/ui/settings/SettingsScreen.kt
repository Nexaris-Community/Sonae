package io.github.nexaris.sonae.ui.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.nexaris.sonae.BuildConfig
import io.github.nexaris.sonae.data.model.Intensity
import io.github.nexaris.sonae.ui.MainUiState
import io.github.nexaris.sonae.ui.MainViewModel

@Composable
fun SettingsScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    contentInsets: WindowInsets,
    onShowDisclaimer: () -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val s = state.settings
    // 設定画面から戻ってきたときに権限の状態を再取得する
    var resumeCount by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeCount++
        onPauseOrDispose { }
    }
    val permissions = remember(resumeCount) { PermissionStatus.read(context) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = contentInsets,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("設定") },
                subtitle = { Text("受信・通知・表示") },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Section("受信") {
                    SwitchItem(
                        title = "常時監視（バックグラウンド受信）",
                        description = "フォアグラウンドサービスで WebSocket 接続を維持し、アプリを閉じていても速報を受信します。電池の消費が増えます。",
                        checked = s.backgroundMonitoring,
                        onChange = viewModel::setBackgroundMonitoring,
                    )
                    SwitchItem(
                        title = "Wolfx から緊急地震速報（予報）を受信",
                        description = "P2P地震情報は警報のみを配信します。オンにすると予報（PLUM法を含む）も受信できます。",
                        checked = s.useWolfxEew,
                        onChange = viewModel::setUseWolfx,
                    )
                }
            }
            item {
                Section("通知") {
                    ThresholdItem(
                        title = "緊急地震速報（予報）を通知する震度",
                        description = "選択した震度以上が予想される場合に通知します。緊急地震速報（警報）は設定にかかわらず常に通知します。",
                        selected = s.eewForecastThreshold,
                        options = listOf(Intensity.I3, Intensity.I4, Intensity.I5L, Intensity.I5U, Intensity.I6L),
                        onSelect = viewModel::setEewThreshold,
                    )
                    ThresholdItem(
                        title = "地震情報を通知する震度",
                        description = "選択した震度以上を観測した地震の情報を通知します。",
                        selected = s.quakeThreshold,
                        options = listOf(Intensity.I1, Intensity.I3, Intensity.I4, Intensity.I5L, Intensity.I6L),
                        onSelect = viewModel::setQuakeThreshold,
                    )
                    SwitchItem(
                        title = "津波警報・注意報を通知",
                        description = "大津波警報・津波警報・津波注意報の発表と解除を通知します。",
                        checked = s.tsunamiNotification,
                        onChange = viewModel::setTsunamiNotification,
                    )
                    SwitchItem(
                        title = "ロック画面に全画面で表示",
                        description = "緊急地震速報（警報）・津波警報の受信時に、ロック画面上に全画面で表示します。",
                        checked = s.fullScreenAlert,
                        onChange = viewModel::setFullScreenAlert,
                    )
                }
            }
            item {
                Section("端末の権限・設定") {
                    PermissionItem(
                        icon = Icons.Rounded.Notifications,
                        title = "通知",
                        granted = permissions.notifications,
                        grantedText = "許可されています",
                        deniedText = "通知が許可されていないため、速報を通知できません",
                        onClick = { context.startActivitySafely(appNotificationSettings(context)) },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        PermissionItem(
                            icon = Icons.Rounded.Fullscreen,
                            title = "全画面通知",
                            granted = permissions.fullScreen,
                            grantedText = "許可されています",
                            deniedText = "Android 14 以降は全画面通知の許可が必要です",
                            onClick = {
                                context.startActivitySafely(
                                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()),
                                )
                            },
                        )
                    }
                    PermissionItem(
                        icon = Icons.Rounded.BatteryAlert,
                        title = "電池の最適化",
                        granted = permissions.ignoringBatteryOptimizations,
                        grantedText = "最適化の対象外です（推奨）",
                        deniedText = "最適化により受信が遅れる場合があります。対象外にすることを推奨します",
                        onClick = { context.startActivitySafely(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                    )
                    PermissionItem(
                        icon = Icons.Rounded.DoNotDisturbOn,
                        title = "おやすみモード中の警報音",
                        granted = permissions.dndAccess,
                        grantedText = "おやすみモード中も警報音が鳴ります",
                        deniedText = "許可すると、おやすみモード中でも警報を鳴らせます",
                        onClick = { context.startActivitySafely(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
                    )
                }
            }
            item {
                Section("表示") {
                    SwitchItem(
                        title = "Dynamic Color",
                        description = "平常時は壁紙に合わせた配色にします（Android 12 以降）。緊急時は常に専用の高コントラスト配色に切り替わります。",
                        checked = s.dynamicColor,
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        onChange = viewModel::setDynamicColor,
                    )
                }
            }
            item {
                Section("動作確認") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Campaign, contentDescription = null) },
                        supportingContent = {
                            Text("通知音・全画面表示・緊急時の配色を確認できます（テストである旨が表示されます）。約3分で自動的に消えます。")
                        },
                    ) { Text("テスト警報を発生させる") }
                    FilledTonalButton(
                        onClick = viewModel::sendTestAlert,
                        modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
                    ) { Text("テスト警報を送信") }
                }
            }
            item { AboutSection(onShowDisclaimer) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp),
        )
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) { content() }
        }
    }
}

@Composable
private fun SwitchItem(
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(title) }
}

@Composable
private fun ThresholdItem(
    title: String,
    description: String,
    selected: Intensity,
    options: List<Intensity>,
    onSelect: (Intensity) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { i, option ->
                ToggleButton(
                    checked = option == selected,
                    onCheckedChange = { onSelect(option) },
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) { Text(option.label) }
            }
        }
    }
}

@Composable
private fun PermissionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    granted: Boolean,
    grantedText: String,
    deniedText: String,
    onClick: () -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, contentDescription = null) },
        supportingContent = { Text(if (granted) grantedText else deniedText) },
        trailingContent = {
            if (granted) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "OK", tint = Color(0xFF2E7D32))
            } else {
                OutlinedButton(onClick = onClick) {
                    Icon(Icons.Rounded.Error, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("設定")
                }
            }
        },
    ) { Text(title) }
}

@Composable
private fun AboutSection(onShowDisclaimer: () -> Unit) {
    val uri = LocalUriHandler.current
    Section("このアプリについて") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sonae ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                "オープンソースの地震・津波情報アプリです（Apache License 2.0）。" +
                    "気象庁や公的機関の公式アプリではありません。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("データ提供", style = MaterialTheme.typography.titleSmallEmphasized)
            Text(
                "・地震情報・津波予報・緊急地震速報（警報）: P2P地震情報 JSON API v2\n" +
                    "・緊急地震速報（予報）: Wolfx Open API\n" +
                    "・地図: 国土地理院（地理院タイル）／ MapLibre Native\n" +
                    "いずれも元データは気象庁の発表に基づきます。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onShowDisclaimer) { Text("免責事項") }
                TextButton(onClick = { uri.openUri("https://github.com/nexaris-community/sonae") }) { Text("ソースコード") }
            }
        }
    }
}

private data class PermissionStatus(
    val notifications: Boolean,
    val fullScreen: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val dndAccess: Boolean,
) {
    companion object {
        fun read(context: Context): PermissionStatus {
            val nm = context.getSystemService(NotificationManager::class.java)
            val pm = context.getSystemService(PowerManager::class.java)
            return PermissionStatus(
                notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
                fullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm.canUseFullScreenIntent(),
                ignoringBatteryOptimizations = pm.isIgnoringBatteryOptimizations(context.packageName),
                dndAccess = nm.isNotificationPolicyAccessGranted,
            )
        }
    }
}

private fun appNotificationSettings(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

private fun Context.startActivitySafely(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
