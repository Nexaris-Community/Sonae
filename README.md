# Sonae（そなえ）

**Compose Material 3 1.5.0（M3 Expressive）と無料APIで構築した、緊急地震速報・津波警報対応のオープンソース防災 Android アプリ**

サーバーも課金APIも使わず、**維持費0円**で動かせる構成になっています。平常時は壁紙になじむ Dynamic Color、緊急地震速報（警報）や津波警報を受信すると気象庁の配色に準じた高コントラストの緊急配色へ自動で切り替わり、「予想最大震度」「主要動の到達までの秒数」「予想される津波の高さ」を最優先で大きく表示します。

> [!IMPORTANT]
> 本アプリは気象庁や公的機関の公式アプリではありません。コミュニティが提供する無償APIを利用しており、遅延・欠落・誤りが生じる可能性があります。テレビ・ラジオ・緊急速報メール・自治体の防災情報など、公式の情報とあわせてご利用ください。

| 平常時 | 緊急地震速報（警報） | 大津波警報 | ロック画面の全画面表示 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home_calm.png" width="200"> | <img src="docs/screenshots/home_eew_warning.png" width="200"> | <img src="docs/screenshots/home_major_tsunami.png" width="200"> | <img src="docs/screenshots/alert_fullscreen.png" width="200"> |

| 地震履歴（ダークテーマ） | 設定 | タブレット（WideNavigationRail） |
| :---: | :---: | :---: |
| <img src="docs/screenshots/history.png" width="200"> | <img src="docs/screenshots/settings.png" width="200"> | <img src="docs/screenshots/tablet_home.png" width="420"> |

※ スクリーンショットは Robolectric によるスクリーンショットテストで生成したものです（緊急時の画面はテストデータ）。

## 主な機能

- **緊急地震速報**（警報・予報）のリアルタイム受信
  - 予想最大震度、震源、M、深さ、地域ごとの主要動の到達までのカウントダウン
  - 続報は同じ通知を上書き更新し、取消報にも対応（通知を乱立させない）
  - P2P地震情報と Wolfx の両方から受信しても、イベントID・報番号で重複を除去
- **津波予報**（大津波警報・津波警報・津波注意報）の表示と通知、解除の通知
- **地震情報**（震度速報・震源情報・各地の震度）の履歴と詳細表示。同じ地震の複数の情報は1件に統合
- **震央マップ**：MapLibre Native ＋ 地理院タイル。震度で色分けした震央と、緊急地震速報発表中は推定のP波・S波の波面を表示
- **通知**
  - 緊急地震速報（警報）・津波警報は専用チャネルでアラーム音、ロック画面上に全画面表示（`fullScreenIntent`）
  - 予報・地震情報は設定した震度以上のみ通知
  - 専用の警報音の候補と設計の根拠は [docs/alert-sounds](docs/alert-sounds/README.md)（提案段階。アプリへの組み込みは未実施）
- **常時監視**：フォアグラウンドサービスで WebSocket を維持し、アプリを閉じていても受信（端末再起動後も自動再開）
- **テスト警報**：設定画面から通知音・全画面表示・緊急配色を確認可能
- スマートフォン／タブレット・折りたたみ端末の両方に対応したアダプティブレイアウト

## 使用しているAPI・データ（すべて無料）

| 用途 | 提供元 | 方式 |
| :--- | :--- | :--- |
| 地震情報（551）・津波予報（552）・緊急地震速報（警報、556） | [P2P地震情報 JSON API v2](https://www.p2pquake.net/develop/json_api_v2/) | WebSocket `wss://api.p2pquake.net/v2/ws`、起動時は REST `/v2/history` |
| 緊急地震速報（予報を含む、PLUM法対応） | [Wolfx Open API](https://wolfx.jp/apidoc) | WebSocket `wss://ws-api.wolfx.jp/jma_eew`、起動時は REST `/jma_eew.json` |
| 地図タイル | [国土地理院 地理院タイル](https://maps.gsi.go.jp/development/ichiran.html)（淡色地図・標準地図） | ラスタータイル |

元データはいずれも気象庁の発表に基づきます。P2P地震情報の WebSocket は約10分ごとにサーバー側から切断されるため、即時再接続します。接続に失敗した場合は指数バックオフ（1〜60秒）で再試行し、ネットワーク復帰時には待機を打ち切ってすぐにつなぎ直します。

## Compose Material 3 1.5.0（M3 Expressive）の活用

| コンポーネント・機能 | 使いどころ |
| :--- | :--- |
| `MaterialExpressiveTheme` ＋ `MotionScheme.expressive()` | テーマ全体。平常時↔緊急時の配色切り替えをスプリングで補間 |
| Dynamic Color / 固定の緊急カラースキーム | 平常時は壁紙由来、緊急時は気象庁の配色（大津波警報の紫など）に強制切り替え |
| Emphasized Typography（`displayLargeEmphasized` など） | 予想最大震度・到達までの秒数・津波の高さ・避難行動の指示 |
| `MaterialShapes`（Cookie 形状） | 震度バッジ。震度5弱以上・6弱以上で形状を変えて強調 |
| `MediumFlexibleTopAppBar`（subtitle） | 接続状態と最終更新時刻をヘッダーに表示 |
| `ToggleButton` ＋ `ButtonGroupDefaults.connected*Shapes` | 履歴の絞り込み、通知しきい値の選択 |
| `HorizontalFloatingToolbar` ＋ `VibrantFloatingActionButton` | 地図上の操作（日本全体・最新の震央・レイヤー切替・地図種別・手動更新） |
| `ShortNavigationBar` / `WideNavigationRail` | 画面幅 600dp 未満／以上で切り替えるナビゲーション |
| `LoadingIndicator` | 読み込み中の表示 |

## アーキテクチャ

```
app/src/main/java/io/github/nexaris/sonae/
├── data/
│   ├── model/          ドメインモデル（震度・地震・緊急地震速報・津波）
│   ├── remote/         REST クライアント、WebSocket（自動再接続）、JSON パーサー
│   ├── settings/       DataStore による設定
│   ├── EewTracker.kt   緊急地震速報の続報・取消・重複・失効の管理
│   ├── QuakeRepository.kt  状態の一元管理と通知イベントの発行
│   └── RealtimeHub.kt  WebSocket 接続の参照カウント管理（画面表示中／常時監視）
├── alert/              通知ポリシー（純粋ロジック）と通知チャネル・通知の発行
├── service/            常時監視のフォアグラウンドサービス、起動時の自動再開
└── ui/                 Compose UI（テーマ、ホーム、履歴、マップ、設定、全画面警報）
```

- 依存性注入は手動（`AppContainer`）。ライブラリは AndroidX・OkHttp・kotlinx.serialization・MapLibre のみ
- 画面表示中は Activity が、常時監視中は Service が `RealtimeHub` を参照し、どちらもいなくなると切断します

### 緊急速報の受信方式について

本アプリは設計ガイドの「個人利用・プロトタイプ向け（サーバー不要・完全無料）」構成を採用し、端末から直接 WebSocket に接続します。
多数のユーザーに配布する場合は、各APIへの負荷・接続数制限（P2P地震情報は IP あたり2接続まで）に配慮し、無料枠サーバーで接続を1本に集約して FCM の高優先度メッセージで配信する構成への移行を検討してください。

## ビルド

必要なもの: JDK 17 以上、Android SDK（compileSdk 37.2 / build-tools 37.0.0）

```bash
./gradlew assembleDebug          # デバッグ APK（app/build/outputs/apk/debug/）
./gradlew testDebugUnitTest      # ユニットテスト＋スクリーンショットテスト（app/build/screenshots/）
./gradlew lintDebug              # Android Lint
```

### GitHub Actions での APK 作成

`.github/workflows/android.yml` がすべてのブランチへの push・Pull Request で動き、テスト・Lint のあとにデバッグ版とリリース版の APK を作ります。

- **ダウンロード**: Actions の実行結果ページの Artifacts「**sonae-apk**」から取得できます
- **GitHub Release**: `v0.1.0` のようなタグを push すると、APK を添付したリリースを自動で作成します
- **リリース署名**: 次のリポジトリシークレットを設定すると、その鍵で署名します。未設定の場合は debug 鍵で署名されます（インストールは可能ですが、配布には専用の鍵を使ってください）

| シークレット | 内容 |
| :--- | :--- |
| `SONAE_KEYSTORE_BASE64` | キーストア（.jks）を `base64 -w0` でエンコードした文字列 |
| `SONAE_KEYSTORE_PASSWORD` | キーストアのパスワード |
| `SONAE_KEY_ALIAS` | 鍵のエイリアス |
| `SONAE_KEY_PASSWORD` | 鍵のパスワード |

| 項目 | バージョン |
| :--- | :--- |
| Compose Material 3 | 1.5.0（Compose BOM 2026.12.00） |
| Android Gradle Plugin | 9.5.3（Kotlin 組み込み） |
| Kotlin | 2.5.0 |
| Gradle | 9.9.3 |
| minSdk / targetSdk | 26 / 37 |
| MapLibre Native | 13.8.0 |

## 端末側の推奨設定

確実に受信するため、アプリの設定画面から以下を確認してください（未設定の項目には「設定」ボタンが表示されます）。

- 通知の許可（Android 13 以降）
- 全画面通知の許可（Android 14 以降）
- 電池の最適化の対象外にする
- おやすみモード中の警報音（通知ポリシーへのアクセス）

## 既知の制限

- 緊急地震速報は原理上、震源に近い地域では強い揺れに間に合わないことがあります
- 端末の省電力機能・メーカー独自のバックグラウンド制限・通信状況によって、通知が遅れたり届かなかったりする場合があります
- 津波予報区の地図上での塗り分けは未対応です（一覧で表示します）

## コントリビュート

Issue・Pull Request を歓迎します。変更の際は `./gradlew testDebugUnitTest lintDebug` が通ることを確認してください。

## ライセンス

[Apache License 2.0](LICENSE)

各データの利用にあたっては、P2P地震情報・Wolfx・国土地理院それぞれの利用規約に従ってください。
