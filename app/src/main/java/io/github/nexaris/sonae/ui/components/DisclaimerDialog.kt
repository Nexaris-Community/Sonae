package io.github.nexaris.sonae.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

const val DISCLAIMER_TEXT =
    "・本アプリは気象庁や公的機関の公式アプリではありません。\n" +
        "・情報はコミュニティが無償で提供する API（P2P地震情報・Wolfx）から取得しており、" +
        "遅延・欠落・誤りが生じる可能性があります。動作や情報の正確性は保証されません。\n" +
        "・緊急地震速報は原理上、強い揺れに間に合わない場合があります。\n" +
        "・端末の省電力機能や通信状況により、通知が届かない・遅れることがあります。\n" +
        "・テレビ・ラジオ・緊急速報メール・自治体の防災情報など、公式の情報とあわせてご利用ください。\n" +
        "・本アプリの利用により生じたいかなる損害についても、開発者は責任を負いません。"

/** 初回起動時に必ず確認してもらう免責事項。 */
@Composable
fun DisclaimerDialog(requireAccept: Boolean, onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!requireAccept) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !requireAccept, dismissOnClickOutside = !requireAccept),
        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
        title = { Text("ご利用の前に") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(DISCLAIMER_TEXT, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            if (requireAccept) {
                Button(onClick = onAccept) { Text("同意して始める") }
            } else {
                TextButton(onClick = onDismiss) { Text("閉じる") }
            }
        },
    )
}
