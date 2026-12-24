# Agent.md — Sonae 開発・運用ガイドライン

このドキュメントは、**Sonae**（Compose Material 3 1.5.0 × 無料防災API で構築した緊急地震速報・津波警報対応 Android アプリ）を AI エージェントおよび開発者が安全かつ一貫した品質で編集・拡張するための仕様・規約集です。

---

## 1. プロジェクト概要

- **リポジトリ**: `Nexaris-Community/Sonae`
- **パッケージ / Application ID**: `io.github.nexaris.sonae`
- **目的**: 維持費 0 円（無料コミュニティAPI・国土地理院タイル・MapLibre Native）で、平常時の心地よい UX と緊急時の即座の視認性を両立したモダンな防災 Android アプリを提供する。
- **重要原則（免責）**: 本アプリは気象庁や公的機関の公式アプリではない。アプリ内およびドキュメントに「テレビ・ラジオ・緊急速報メール等の公式情報と併用すること」の免責事項を必ず維持する。

---

## 2. 技術スタック・固定バージョン

`gradle/libs.versions.toml` および `app/build.gradle.kts` に定義されている主要バージョン:

| 項目 | バージョン / 設定 |
| :--- | :--- |
| Android Gradle Plugin (AGP) | `9.5.3`（Kotlin 組み込み） |
| Kotlin | `2.5.0` |
| Gradle | `9.9.3` |
| Compose BOM | `2026.12.00` |
| Compose Material 3 | `1.5.0`（`ExperimentalMaterial3ExpressiveApi` / `ExperimentalMaterial3Api` を opt-in） |
| `minSdk` / `targetSdk` / `compileSdk` | `26` / `37` / `37.2` |
| Java / JVM target | `17`（実行環境 JDK 17 以上） |
| DataStore Preferences | `1.3.0` |
| Kotlinx Coroutines | `1.11.0` |
| Kotlinx Serialization JSON | `1.13.0` |
| OkHttp | `5.5.1` |
| MapLibre Native | `13.8.0` |
| JUnit / Robolectric / androidx.test.ext | `4.13.2` / `4.18.1` / `1.3.0` |

- **DI 方針**: ライブラリを増やさず、`AppContainer` による手動 DI を維持する。
- **ロギング**: `android.util.Log` を使用する（Timber は導入しない。`lint` で `LogNotTimber` を無効化済み）。

---

## 3. ディレクトリ構成と責務

```
app/src/main/java/io/github/nexaris/sonae/
├── AppContainer.kt              # 手動 DI コンテナ（OkHttp, Repository, RealtimeHub, Settings, Notifier）
├── MainActivity.kt              # Edge-to-Edge、テーマ適用、WebSocket 参照カウント、通知権限要求
├── SonaeApplication.kt          # 通知チャネル初期化、AppContainer 保持
├── alert/
│   ├── AlertNotifier.kt         # 通知チャネル作成・通知発行（続報は同一ID上書き）
│   └── AlertPolicy.kt           # 通知判定の純粋ロジック（ユニットテスト対象）
├── data/
│   ├── model/                   # ドメインモデル（Intensity, Earthquake, EewAlert, TsunamiInfo）
│   ├── remote/                  # REST クライアント、WebSocket（自動再接続）、DTO、JSON パーサー
│   ├── settings/                # DataStore Preferences（SettingsRepository, AppSettings, ThemeMode）
│   ├── EewTracker.kt            # EEW の続報・取消・重複・失効管理
│   ├── QuakeRepository.kt       # 状態の一元管理（StateFlow / SharedFlow）
│   └── RealtimeHub.kt           # WebSocket 接続の参照カウント（Activity / MonitoringService）
├── service/
│   ├── BootReceiver.kt          # 端末再起動・アプリアップデート後の監視サービス自動再開
│   └── MonitoringService.kt     # 常時監視フォアグラウンドサービス（specialUse）
├── ui/
│   ├── EmergencyState.kt        # 緊急度（EmergencyLevel）決定ロジック
│   ├── MainViewModel.kt         # UI 状態統合、設定変更、テスト警報送信・解除
│   ├── SonaeApp.kt              # ルートシェル（ShortNavigationBar / WideNavigationRail、画面遷移）
│   ├── alert/AlertActivity.kt   # ロック画面上の全画面警報表示
│   ├── components/              # 共通UI（IntensityBadge, EewCard, TsunamiCard, QuakeItem, DisclaimerDialog）
│   ├── home/HomeScreen.kt       # ホーム（警報カード・常時監視誘導・最新地震・最近の地震）
│   ├── history/                 # 地震履歴（絞り込み・検索）と詳細ボトムシート
│   ├── map/                     # MapLibre Native 震央マップと P/S 波 GeoJSON 生成
│   ├── settings/                # 設定画面（受信・通知・マイ地域・権限・表示・テスト警報・アプリ情報）
│   └── theme/                   # Color.kt, Type.kt, Theme.kt（M3 Expressive）
└── util/JstTime.kt              # JST 時刻フォーマット・相対時刻

docs/alert-sounds/               # 独自警報音の設計・検証レポートと試作 WAV（提案段階・アプリ未組込）
tools/alert-sounds/              # 警報音の合成・分析・試聴ページ生成スクリプト（Python）
```

---

## 4. 無料で使える外部 API と運用上の制約

| 用途 | 提供元 | 接続先・方式 | 制約・注意点 |
| :--- | :--- | :--- | :--- |
| 地震情報（551）・津波予報（552）・EEW 警報（556） | P2P地震情報 JSON API v2 | WS `wss://api.p2pquake.net/v2/ws` / REST `/v2/history` | **IP あたり 2 接続まで**。**約 10 分で強制切断**されるため即座の再接続が必須。 |
| 緊急地震速報（予報含む・PLUM法対応） | Wolfx Open API | WS `wss://ws-api.wolfx.jp/jma_eew` / REST `/jma_eew.json` | 登録不要・無料。P2P地震情報と同時受信するため `eventId` と `serial` で重複除去を行う。 |
| 地図タイル | 国土地理院 地理院タイル | 淡色地図・標準地図ラスタータイル | 出典表記および利用規約を遵守する。Google Maps SDK は課金リスクのため使わない。 |

- 再接続は指数バックオフ（1〜60 秒）で行い、ネットワーク復帰時は待機を打ち切って再接続する。
- 多数の一般ユーザーへ配布する場合は、無料枠バックエンド（例: Oracle Cloud Always Free 等）で WebSocket 接続を 1 本に集約し、FCM High Priority でプッシュ配信する構成への移行を検討する。

---

## 5. Compose Material 3 1.5.0（M3 Expressive）設計規約

1. **テーマ分離とアニメーション**
   - 平常時は `Dynamic Color`（Android 12+）またはブランドカラー（`SonaeLightScheme` / `SonaeDarkScheme`）を使用し、`ThemeMode`（端末に合わせる／ライト／ダーク）に対応する。
   - 緊急地震速報（警報）や津波警報・注意報の受信時は、端末のテーマ設定に関わらず `emergencyColorScheme(EmergencyLevel)`（気象庁基準の高コントラスト配色・大津波警報は紫 `#C800FF`）へ強制切り替えする。
   - `MaterialExpressiveTheme` + `MotionScheme.expressive()` を用い、`animateColorScheme` で主要なカラースロットをスプリング補間する。
   - Edge-to-Edge のシステムバー（ステータスバー／ナビゲーションバー）アイコン色は、緊急時の強制ダーク配色も含めた実際の背景輝度に合わせて更新する。
2. **タイポグラフィと形状**
   - 最優先情報（最大震度・予想到達時間・津波の高さ・避難行動）は `display*Emphasized` / `headline*Emphasized` を使用する。
   - 震度バッジは `MaterialShapes`（震度 5 弱未満は `Square`、5 弱以上は `Cookie6Sided`、6 弱以上は `Cookie9Sided`）で強調する。
3. **1.5.0 安定コンポーネントの活用方針**
   - ナビゲーション: 画面幅 `600dp` 未満は `ShortNavigationBar`、`600dp` 以上は `WideNavigationRail`（`1000dp` 以上は初期展開）。緊急時にホーム以外のタブを見ている場合は `BadgedBox` + `Badge` で通知する。
   - トップバー: `MediumFlexibleTopAppBar` の `subtitle` スロットに監視状態・最終更新・件数を収める。
   - 絞り込み・単一選択: 接続型 `ToggleButton`（`ButtonGroupDefaults.connected*Shapes`、`Role.RadioButton`、選択時チェックアイコン）。
   - 地図操作: `HorizontalFloatingToolbar` + `VibrantFloatingActionButton` で日本全体・最新震央・震央レイヤー・凡例・地図種別・手動更新をまとめる。
   - 更新・読み込み: `PullToRefreshBox` + `PullToRefreshDefaults.LoadingIndicator`、`LoadingIndicator`。
   - 色コントラスト: `tertiaryContainer` などのコンテナカードでは対応する `on*Container` を明示し、ライト／ダーク／緊急時のいずれでも文字が潰れないようにする。

---

## 6. 防災アプリ固有の安全・実装ルール

- **続報・取消報・重複のハンドリング**:
  - 同じ `eventId` の EEW は新しい通知を乱立させず、同一の通知 ID で上書き更新する。
  - 初回・警報切替・最大震度引き上げ（`escalated`）時のみ再度アラーム音・バイブを鳴らし、それ以外の続報は静かに更新する。
  - 訓練報（`isTraining == true`）は本番アラートとして扱わない。動作確認用のテスト警報は `EewSource.TEST` / ID 接頭辞 `TEST-` で識別し、画面上で「テスト」と明示するとともに手動解除できるようにする。
- **通知チャネルと権限**:
  - 緊急地震速報（警報）・津波警報は `IMPORTANCE_HIGH`（`USAGE_ALARM`・DND バイパス・公開ロック画面表示）で通常の地震情報チャネルと分離する。
  - Android 13 以降の `POST_NOTIFICATIONS`、Android 14 以降の `USE_FULL_SCREEN_INTENT`、電池最適化対象外、DND アクセスは設定画面から状態確認・誘導できるようにする。
- **警報音の誤認防止方針**:
  - `docs/alert-sounds/` の試作音は提案段階であり、アプリへの組み込みは未実施。
  - 公的な報知音（NHK 緊急地震速報チャイム、J アラート、津波サイレン、米国 EAS/WEA 等）の波形・旋律・リズムを模倣・再現しない。無限ループさせず有限長で再生し、利用者が停止・音量調整できる設計を前提とする。
- **アクセシビリティ**:
  - 緊急地震速報カードは `LiveRegionMode.Assertive`、津波カードは `LiveRegionMode.Polite` を設定する。
  - すべてのアイコンボタンに日本語の `contentDescription` を付ける。

---

## 7. 開発・検証コマンド

変更後は必ず以下を実行してすべて成功することを確認する:

```bash
./gradlew testDebugUnitTest      # ユニットテスト＋Robolectric スクリーンショットテスト
./gradlew lintDebug              # Android Lint（abortOnError = true）
./gradlew assembleDebug          # デバッグ APK ビルド
```

- スクリーンショットテスト出力先: `app/build/screenshots/`
- CI: `.github/workflows/android.yml` が全ブランチ push / PR でテスト・Lint・APK ビルドを実行し、`v*` タグで GitHub Release を作成する。
- `AlertPolicy`, `EewTracker`, `EarthquakeMerger`, `MessageParser`, `EmergencyState`, `MapGeoJson`, 履歴フィルタ/検索などのロジックは Android 依存のない純粋関数／クラスに保ち、ユニットテストを追加する。

---

## 8. コーディング規約

- UI 文字列・KDoc・コメント・コミットメッセージは原則**日本語**で記述する。
- 既存の関連しないコメントや KDoc は削除しない。
- 新規 Composable の引数追加時は、既存テストや呼び出し元を壊さないよう可能な限りデフォルト引数を用意する。
- 外部通信・位置情報・通知の例外処理ではクラッシュを避け、ユーザーに再試行手段を提示する。
- リリース用キーストア情報やトークンをリポジトリにコミットしない。
