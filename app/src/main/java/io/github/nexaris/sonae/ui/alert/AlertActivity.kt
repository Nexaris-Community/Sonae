package io.github.nexaris.sonae.ui.alert

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nexaris.sonae.MainActivity
import io.github.nexaris.sonae.appContainer
import io.github.nexaris.sonae.data.model.EewAlert
import io.github.nexaris.sonae.data.model.TsunamiInfo
import io.github.nexaris.sonae.ui.components.EewCard
import io.github.nexaris.sonae.ui.components.TsunamiCard
import io.github.nexaris.sonae.ui.components.rememberNow
import io.github.nexaris.sonae.ui.emergencyLevelOf
import io.github.nexaris.sonae.ui.theme.EmergencyLevel
import io.github.nexaris.sonae.ui.theme.SonaeTheme

/**
 * ロック画面上に表示する全画面の警報画面（fullScreenIntent から起動）。
 * 何をすべきかを最初に、大きく示す。
 */
class AlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        enableEdgeToEdge()
        val repository = appContainer.repository
        val settingsRepo = appContainer.settings
        setContent {
            val eew by repository.activeEew.collectAsStateWithLifecycle()
            val tsunami by repository.tsunami.collectAsStateWithLifecycle()
            val settings by settingsRepo.settings.collectAsStateWithLifecycle(initialValue = null)
            val level = emergencyLevelOf(eew, tsunami)
            SonaeTheme(emergency = if (level == EmergencyLevel.NONE) EmergencyLevel.EEW_WARNING else level) {
                AlertScreen(
                    eew = eew.filter { !it.isCancelled },
                    tsunami = tsunami?.takeIf { it.isActive },
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onClose = ::finish,
                    watchedPrefecture = settings?.watchedPrefecture,
                )
            }
        }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
internal fun AlertScreen(
    eew: List<EewAlert>,
    tsunami: TsunamiInfo?,
    onOpenApp: () -> Unit,
    onClose: () -> Unit,
    watchedPrefecture: String? = null,
) {
    val now = rememberNow()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val action = when {
                eew.any { it.warningIssued } -> "頭を守り、\n身の安全を確保"
                tsunami != null && (tsunami.highestGrade?.severity ?: 0) >= 2 -> "ただちに\n高台へ避難"
                tsunami != null -> "海岸から\n離れてください"
                else -> null
            }
            if (action != null) {
                Text(
                    action,
                    style = MaterialTheme.typography.displayMediumEmphasized,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Start,
                )
            }
            eew.forEach { EewCard(it, now, watchedPrefecture = watchedPrefecture) }
            tsunami?.let { TsunamiCard(it) }
            if (eew.isEmpty() && tsunami == null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "現在、発表中の緊急地震速報・津波警報はありません",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Text(
                "揺れを感じたら、落ち着いて身の安全を図ってください。テレビ・ラジオ・自治体の情報も確認してください。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onOpenApp,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) { Text("詳細を見る", style = MaterialTheme.typography.labelLargeEmphasized) }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)),
                ) {
                    Text(
                        "閉じる",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
    }
}
