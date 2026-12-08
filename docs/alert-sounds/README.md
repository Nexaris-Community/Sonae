# Sonae 警報音 デザイン提案

緊急地震速報・津波・地震情報の通知音を、聴覚警報の研究知見をもとに設計し、**再現可能なコード（`tools/alert-sounds/`）から合成**した候補集です。
既存の音素材やサンプルは一切使っていません。すべての音は numpy による加算合成・物理モデル風合成で、乱数は固定シードです。

> [!NOTE]
> この文書の数値は計算機上の分析値です。**実機での試聴と、人による緊急度評価はまだ行っていません**（[今後の評価](#今後の評価実機人による試聴)を参照）。

## 目次

1. [設計方針](#設計方針)
2. [共通の音響仕様](#共通の音響仕様)
3. [候補](#候補)
4. [客観指標による比較](#客観指標による比較)
5. [推奨案](#推奨案)
6. [バイブレーション](#バイブレーション)
7. [アプリへの組み込み方針](#アプリへの組み込み方針)
8. [再生成の方法](#再生成の方法)
9. [参考文献](#参考文献)

## 設計方針

### 1. 「緊急度」を音響パラメータで設計する

聴覚警報の研究では、聞き手が感じる緊急度は次のパラメータでかなり予測できることが分かっています。

| パラメータ | 緊急度を上げる方向 | 出典 |
| :--- | :--- | :--- |
| 反復速度（発音間隔 IOI） | 速いほど高い。**最も効率のよいパラメータ** | Hellier et al. 1993 |
| 速度の変化 | 一つの塊の中で加速すると高い | Edworthy et al. 1991 |
| 基本周波数 | 高いほど高い | Edworthy et al. 1991 |
| 倍音の調和性 | 不規則（非調和）なほど高い | Edworthy et al. 1991 |
| 立ち上がり | 短いほど高い（ただし非緊急の警報で急峻な立ち上がりは驚愕反応を招く） | Patterson 1982 ほか |
| ラフネス（30〜150 Hz の振幅変調） | 強いほど「警報らしい」。人の悲鳴とアラームに共通する特徴 | Arnal et al. 2015 |

これを逆に使い、**同じ骨格のまま緊急度だけを下げた**音を「予報」「地震情報」に割り当てています。

| | 警報（地震・津波） | 予報 | 地震情報・解除 |
| :--- | :--- | :--- | :--- |
| 反復 | 速い・加速・ループ | ゆっくり・2 回 | 1〜3 音 |
| 倍音 | 非調和・粗い | 調和 | 調和（整数比に調律） |
| 立ち上がり | 8〜15 ms | 40〜80 ms | 打鍵（2 ms ＋自然減衰） |
| ラウドネス | −11〜−13 LUFS | −15 LUFS | −16〜−18 LUFS |

### 2. 一つの「声」を持たせる

すべての音に共通のモチーフ **A5 → D6 → E6（完全4度上行 → 長2度上行）** を埋め込んでいます。

- 地震情報・予報では、モチーフをそのまま協和的に鳴らす
- 警報では、同じ音高を非調和化・高速化して「崩した」形で鳴らす
- 取消・解除では、モチーフを**下行**させて「終わった」ことを示す

アプリの音として学習しやすく、かつ情報と警報を取り違えにくくするためです。

### 3. 公的な警報音・他社の音に似せない

緊急地震速報のチャイム（放送局・携帯電話の緊急速報）、J アラート、防災行政無線のサイレン、米国 WEA の 853 Hz＋960 Hz の二音は**参照も模倣もしていません**。公的な警報との混同は、本物の警報への信頼を損ねるためです。
唯一の例外は「津波B」で、自治体のサイレンの**吹鳴と休止の長さだけ**を借りています（音色はサイレンと別物）。採否は議論の対象です。

### 4. スマートフォンのスピーカーと聞こえの多様性を前提にする

- 端末内蔵スピーカーは 500 Hz 未満をほとんど再生しないため、基本周波数を 520〜1900 Hz に置き、400 Hz 未満の成分は 0% にしている
- 加齢性難聴で聞こえにくくなる 4 kHz 超に頼らず、エネルギーの 87〜99% を 500〜4000 Hz に集めている
- 1 音に 4 つ以上の倍音を持たせ、一部の帯域が騒音や難聴でマスクされても他の帯域で聞き取れるようにしている（Patterson 1982）

## 共通の音響仕様

| 項目 | 値 |
| :--- | :--- |
| 形式 | 48 kHz / モノラル。アプリには Ogg Vorbis（q6）、マスターは 24bit WAV（`--wav` で生成） |
| ラウドネス | ITU-R BS.1770（pyloudnorm）の統合ラウドネスで目標値に合わせる |
| 真のピーク | −1 dBTP 以下（4 倍オーバーサンプリングで測定） |
| リミッター | 先読み 3 ms。パルス音は最大 6 dB、津波の持続音は「うねり」を潰さないよう最大 3 dB まで |
| 位相 | Schroeder 位相で倍音をそろえ、同じピークでも大きく聞こえる（クレストファクターの低い）波形にする |
| ループ | 警報はセルの末尾が無音で終わるので、`FLAG_INSISTENT` で継ぎ目なくループする |

リミッターの上限に達したため、**警報B（−11.6 LUFS）と津波A 大津波警報（−13.1 LUFS）は目標値より 0.6〜1.1 LU 小さく**なっています。ラフネスやクレッシェンドを潰さないことを優先しました。

## 候補

試聴は `candidates/*.ogg` を直接再生するか、`python tools/alert-sounds/build_page.py` で試聴ページ（スマホのスピーカー模擬・交通騒音の重ね合わせ・ループ再生つき）を作ってください。各図の上段は波形、下段はスペクトログラムです。点線は 500 Hz と 4 kHz。

### 緊急地震速報（警報）— 3 案

#### 警報A「Pulse Burst」

非調和なパルスがモチーフの音高（A5/D6）で交互に 5 連打し、間隔を 160 → 100 ms に詰めて加速したあと、E6 の長いパルスが少し上ずって終わります。1 セル 1.25 秒。

- 最も効率のよい緊急度パラメータである**反復速度**と**加速**を正面から使う案
- 倍音を ±4.5% ずらした非調和音で、他アプリの通知音（ほとんどが調和音）と区別する

![警報A](spectrograms/eew_warning_a.png)

#### 警報B「Tremor」

短2度でぶつかる 2 音（A#5/B5、うなり 56 Hz）に 70 Hz の振幅変調を重ね、吹鳴ごとに 45 cent 下がる 0.32 秒の音を 3 回鳴らします。1 セル 1.6 秒。

- 人の悲鳴とアラームに共通する「ラフネス」帯域（30〜150 Hz）に変調を集め、**本能的な不快さ・切迫感**で注意を奪う案
- ラフネス指標は 41%（他の候補は 9% 以下）。最も強く、そのぶん聞き続けると最も疲れる

![警報B](spectrograms/eew_warning_b.png)

#### 警報C「Chirp Triplet」

560 Hz から駆け上がる FM チャープを「タ・タ・ターン」のリズムで鳴らします。1 セル 1.3 秒。

- 上昇グライドは日常の通知音にほとんど無い。帯域を掃くので、端末ごとに異なるスピーカーの共振帯に必ずかかる
- エネルギーが周波数方向に分散するため、騒音下の SNR は 3 案中最も低い（16.4 dB）

![警報C](spectrograms/eew_warning_c.png)

### 緊急地震速報（予報）

各警報案と対になる「緊急度を下げた」版です。ループせず 2 回だけ鳴らします。

| 予報A（Pulse 系） | 予報B（Tremor 系） | 予報C（Chirp 系） |
| :---: | :---: | :---: |
| ![](spectrograms/eew_forecast_a.png) | ![](spectrograms/eew_forecast_b.png) | ![](spectrograms/eew_forecast_c.png) |
| モチーフ A5→D6→E6 をゆっくり、立ち上がり 40 ms | うなりのない完全5度をふくらませる | A5→E6 の緩いスライド |

### 津波 — 2 案 × 3 段階

#### 津波A「Swell Horn」（波が寄せるように和音がふくらむ）

金管風の和音が、音量とともに倍音が開いていくクレッシェンドで「寄せて」きます。段階は**うねりの回数・速さ・和音**で区別します。

| 段階 | うねり | 和音 | ループ |
| :--- | :--- | :--- | :--- |
| 大津波警報 | 0.8 秒 × 3 回（速い）、80 cent 上ずる | 減三和音（A5・C6・D#6）— 最も不安定 | する（3.74 秒） |
| 津波警報 | 1.2 秒 × 2 回 | 短三和音（A5・C6・E6） | する（3.95 秒） |
| 津波注意報 | 2.2 秒 × 1 回 | 空虚5度（A5・E6）— 中立 | しない |

![大津波警報](spectrograms/tsunami_swell_major.png)
![津波警報](spectrograms/tsunami_swell_warning.png)

#### 津波B「Rhythm」（自治体サイレンの吹鳴パターン準拠）

自治体の津波サイレンと同じ吹鳴・休止の長さ（大津波警報 3 秒/2 秒、津波警報 5 秒/6 秒、津波注意報 10 秒/2 秒）を、Sonae の和音で鳴らします。

- 屋外サイレンのパターンを知っている人には直感的
- 一方で 1 周期が最長 12 秒と長く、**津波警報は 6 秒の休止中に通知を見落とす**おそれがある。注意報の 10 秒の持続音も通知音としては長い

### 地震情報（震度に応じて 1〜3 音）

画面を見なくても重大さが分かるよう、**音数で最大震度**を伝えます。マリンバ風の打鍵音で、倍音を整数比（1:4:10）に調律し、重ねたときにうなりが出ないようにしています。

| 震度1〜2（1 音） | 震度3〜4（2 音） | 震度5弱以上（3 音＋オクターブ） |
| :---: | :---: | :---: |
| ![](spectrograms/quake_info_1.png) | ![](spectrograms/quake_info_2.png) | ![](spectrograms/quake_info_3.png) |

### 取消・解除

モチーフを下行（E6 → D6）させ、長三和音（A5・C#6・E6）の長い余韻で閉じます。緊急地震速報の取消報と、津波警報等の解除に共通で使います。

![取消・解除](spectrograms/resolve.png)

## 客観指標による比較

`tools/alert-sounds/analyze.py` で計測した値です（`candidates/metrics.json`）。

| 候補 | 長さ | LUFS | 真のピーク | 重心 | 500–4k Hz | スマホ再生での変化 | ラフネス | 騒音下 SNR | 発音/秒 |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| [警報A「Pulse Burst」](candidates/eew_warning_a.ogg) | 1.25 秒 | -11.0 | -1.9 dBTP | 1915 Hz | 89.4% | +2.2 LU | 8.6% | 18.1 dB | 4.8 |
| [警報B「Tremor」](candidates/eew_warning_b.ogg) | 1.6 秒 | -11.6 | -1.0 dBTP | 1933 Hz | 91.0% | +1.3 LU | 41.3% | 17.3 dB | 1.88 |
| [警報C「Chirp Triplet」](candidates/eew_warning_c.ogg) | 1.3 秒 | -11.0 | -3.5 dBTP | 2172 Hz | 88.7% | +1.9 LU | 1.7% | 16.4 dB | 2.31 |
| [予報A（Pulse 系）](candidates/eew_forecast_a.ogg) | 2.3 秒 | -15.0 | -7.0 dBTP | 1586 Hz | 97.8% | +2.6 LU | 0.5% | 19.6 dB | 2.61 |
| [予報B（Tremor 系）](candidates/eew_forecast_b.ogg) | 2.3 秒 | -15.0 | -4.1 dBTP | 1421 Hz | 97.9% | +2.0 LU | 0.1% | 17.5 dB | 0.87 |
| [予報C（Chirp 系）](candidates/eew_forecast_c.ogg) | 2.2 秒 | -15.0 | -7.4 dBTP | 1603 Hz | 97.6% | +2.4 LU | 0.2% | 19.9 dB | 0.91 |
| [津波A「Swell Horn」大津波警報](candidates/tsunami_swell_major.ogg) | 3.74 秒 | -13.1 | -1.0 dBTP | 1794 Hz | 93.5% | +1.8 LU | 7.3% | 16.1 dB | 0.8 |
| [津波A「Swell Horn」津波警報](candidates/tsunami_swell_warning.ogg) | 3.95 秒 | -13.0 | -1.0 dBTP | 1784 Hz | 93.1% | +1.8 LU | 7.7% | 13.9 dB | 1.27 |
| [津波A「Swell Horn」津波注意報](candidates/tsunami_swell_advisory.ogg) | 3.0 秒 | -15.0 | -5.0 dBTP | 1830 Hz | 93.6% | +1.9 LU | 1.0% | 15.1 dB | 0.33 |
| [津波B「Rhythm」大津波警報](candidates/tsunami_rhythm_major.ogg) | 5.0 秒 | -12.0 | -1.4 dBTP | 1790 Hz | 92.2% | +1.7 LU | 6.9% | 13.7 dB | 0.6 |
| [津波B「Rhythm」津波警報](candidates/tsunami_rhythm_warning.ogg) | 11.0 秒 | -13.0 | -2.8 dBTP | 1836 Hz | 92.1% | +1.8 LU | 7.2% | 13.2 dB | 0.27 |
| [津波B「Rhythm」津波注意報](candidates/tsunami_rhythm_advisory.ogg) | 12.0 秒 | -15.0 | -6.8 dBTP | 1857 Hz | 93.1% | +1.9 LU | 0.9% | 14.5 dB | 0.08 |
| [地震情報（震度1〜2）](candidates/quake_info_1.ogg) | 1.6 秒 | -18.0 | -6.3 dBTP | 1281 Hz | 97.0% | +2.5 LU | 3.9% | 20.4 dB | 0.62 |
| [地震情報（震度3〜4）](candidates/quake_info_2.ogg) | 1.6 秒 | -18.0 | -4.3 dBTP | 1218 Hz | 97.5% | +2.2 LU | 4.3% | 19.3 dB | 0.62 |
| [地震情報（震度5弱以上）](candidates/quake_info_3.ogg) | 2.0 秒 | -16.0 | -3.3 dBTP | 1778 Hz | 92.3% | +2.3 LU | 6.4% | 16.6 dB | 0.5 |
| [取消・解除](candidates/resolve.ogg) | 2.6 秒 | -18.0 | -3.3 dBTP | 1130 Hz | 99.0% | +2.0 LU | 6.3% | 16.1 dB | 0.38 |

指標の定義

- **500–4k Hz**: 全エネルギーのうち 500〜4000 Hz の割合。スマートフォンのスピーカーと高齢者の聴力の両方で残る帯域。400 Hz 未満の割合は全候補 0.0%
- **スマホ再生での変化**: 内蔵スピーカーの特性（600 Hz 以下の減衰、8 kHz 以上の減衰、1.5 kHz 付近の共振）を模したフィルターを通したときのラウドネス変化。全候補で正（小さくならない）＝低域に無駄なエネルギーがない
- **ラフネス**: 30〜150 Hz の振幅変調の深さ。包絡をゆっくりした包絡で正規化し、打鍵の減衰やオンセットは数えない
- **騒音下 SNR**: 道路・車内騒音に近い低域寄りのノイズを**同じラウドネス（SNR 0 LU）**で重ね、音が鳴っている各瞬間に最も抜ける 1/3 オクターブ帯の SNR の中央値（Cooke 2006 の「グリンプス」の考え方）。Patterson のガイドラインでは警報はマスキング閾値より 15〜25 dB 上が目安
- 開発中にこの指標で見つけて直した問題: 鐘の短3度の倍音（ティアス）が長三和音とぶつかってうなる → 整数比の鍵盤系に変更。長2度の打鍵が余韻で重なりうなる → 次の音で前の音を止める（奏者が手で止めるのと同じ）。金管の倍音が高域に広がりすぎて騒音下で弱い → 倍音の傾斜を急にして重心を 2.1 kHz → 1.8 kHz に

## 推奨案

| 用途 | 推奨 | 理由 |
| :--- | :--- | :--- |
| 緊急地震速報（警報） | **警報A「Pulse Burst」** | 発音密度が最も高く（4.8 回/秒）、騒音下 SNR も最良（18.1 dB）。モチーフを保つので予報・地震情報と体系が一貫する。ラフネスは中程度で、数十秒鳴り続けても耐えられる |
| 〃（設定で選択可） | 警報B「Tremor」 | 「より強く」を求める人向け。騒音下でも強いが、不快感も強い |
| 緊急地震速報（予報） | **予報A** | 警報Aと同じ音高の骨格で、緊急度だけを下げた形 |
| 津波 | **津波A「Swell Horn」** | 3 段階を 4 秒以内のセルで区別でき、休止で見落とすことがない。「寄せる波」の比喩も直感的 |
| 〃（設定で選択可） | 津波B「Rhythm」 | 自治体サイレンのパターンに慣れた人向け |
| 地震情報 | 震度別 1〜3 音 | |
| 取消・解除 | 下行＋長三和音 | |

警報C「Chirp Triplet」は、騒音下 SNR が 3 案中最も低いため推奨しませんが、上昇音の識別性は高いので、試聴評価で再検討する価値はあります。

## バイブレーション

音が出せない状況（マナーモード・難聴）でも同じリズムで区別できるよう、**音と同期した**パターンにします。値は `VibrationEffect.createWaveform(timings, repeat)` の `timings`（ms、待機・振動の交互）で、`manifest.json` の `vibration_ms` に全候補分があります。

| 用途 | timings（ms） | repeat |
| :--- | :--- | :--- |
| 警報A | `0, 85, 75, 85, 55, 85, 35, 85, 15, 85, 15, 360, 270` | 0（ループ） |
| 警報B | `0, 320, 100, 320, 100, 320, 440` | 0 |
| 予報A | `0, 160, 60, 160, 60, 380, 270, 160, 60, 160, 60, 380` | −1 |
| 津波A 大津波警報 | `0, 800, 220, 800, 220, 800, 900` | 0 |
| 津波A 津波警報 | `0, 1200, 350, 1200, 1200` | 0 |
| 津波A 津波注意報 | `0, 2200` | −1 |
| 地震情報（震度5弱以上） | `0, 70, 100, 70, 100, 140` | −1 |

## アプリへの組み込み方針

採用案が決まったら、次の手順で組み込みます（この提案の段階ではアプリは変更していません）。

1. `candidates/<id>.ogg` を `app/src/main/res/raw/` にコピー（例: `alert_eew_warning.ogg`）
2. 通知チャネルの音を `RingtoneManager.TYPE_ALARM` から差し替える
   ```kotlin
   val uri = "android.resource://${context.packageName}/${R.raw.alert_eew_warning}".toUri()
   channel.setSound(uri, AudioAttributes.Builder()
       .setUsage(AudioAttributes.USAGE_ALARM)            // アラーム音量に従い、おやすみモードの影響を受けにくい
       .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
       .build())
   channel.vibrationPattern = longArrayOf(0, 85, 75, 85, 55, 85, 35, 85, 15, 85, 15, 360, 270)
   ```
3. **作成済みのチャネルの音は変更できない**ため、チャネル ID に版を付けて作り直す（`eew_warning` → `eew_warning_v2`、古いチャネルは `deleteNotificationChannel`）
4. 警報（緊急地震速報の警報・津波警報）は通知に `FLAG_INSISTENT` を付けてループさせ、全画面表示の「確認」操作、取消報、または 3 分の失効で止める
5. 津波は段階ごとに音が異なるので、チャネルを段階別に分けるか、チャネルは無音にしてアプリ側で `MediaPlayer`（`USAGE_ALARM`）で鳴らす。続報で段階が変わったときに音を切り替えられる後者を推奨
6. 設定画面に「警報音: 標準（A）／強め（B）」「津波: うねり（A）／サイレン準拠（B）」の選択と試聴ボタンを追加

### 音声読み上げ（任意）

警報音の 1 セル目のあとに、`TextToSpeech`（`USAGE_ALARM`）で短く読み上げる案です。音で注意を引き、言葉で行動を伝えます。

- 緊急地震速報（警報）: 「緊急地震速報。強い揺れに備えてください。〇〇、あと 20 秒。」
- 大津波警報: 「大津波警報。ただちに高い所へ避難してください。」

読み上げ中は警報音を止め（`AudioFocus` を取得）、読み上げ後にループを再開します。端末に日本語の音声データが無い場合は読み上げを省略します。

## 再生成の方法

```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r tools/alert-sounds/requirements.txt   # ffmpeg（libvorbis 対応）も必要
cd tools/alert-sounds
python generate.py /tmp/sonae-sounds --wav --mp3      # WAV マスター・MP3 も書き出す
python analyze.py /tmp/sonae-sounds --plots /tmp/sonae-sounds/plots
python generate.py                                    # docs/alert-sounds/candidates/ を更新（OGG のみ）
```

| ファイル | 内容 |
| :--- | :--- |
| `tools/alert-sounds/synth.py` | 合成の部品（複合音、Schroeder 位相、減衰モード、金管、エンベロープ）とマスタリング（ラウドネス、真のピーク、先読みリミッター） |
| `tools/alert-sounds/generate.py` | 各候補の設計と書き出し。候補の説明・設計根拠・バイブレーションもここで定義 |
| `tools/alert-sounds/analyze.py` | 客観指標の計測とスペクトログラムの描画 |
| `tools/alert-sounds/build_page.py`・`listen.html` | 試聴ページの組み立て（MP3 ＋ 1 枚の HTML） |

## 今後の評価（実機・人による試聴）

数値は「聞こえるか」の必要条件しか示しません。採用前に次を行うことを提案します。

1. **実機**: 価格帯の異なる 3 機種以上で、アラーム音量の最大・中間で録音し、歪み（特にパルスの立ち上がりと金管の高域）を確認する
2. **緊急度評価**: 10 人以上（60 歳以上を含む）に、各候補をランダム順で聞かせ、緊急度を 1〜7 で評価してもらう。警報 > 予報 > 地震情報の順に評価され、警報と予報の評定が重ならないことを確認する
3. **識別**: カテゴリを伏せて聞かせ、「警報・予報・情報・解除」を当ててもらう（正答率 90% 以上を目標）
4. **騒音下**: 70 dB(A) 程度の交通騒音を流した部屋で、ポケット・カバンの中の端末から鳴らし、気づくまでの時間を測る
5. **耐性**: 警報を 60 秒ループさせたときの不快感（止めたくなるか、内容を読む余裕があるか）を聞く

## 参考文献

- Edworthy, J., Loxley, S., & Dennis, I. (1991). Improving auditory warning design: Relationship between warning sound parameters and perceived urgency. *Human Factors*, 33(2), 205–231.
- Hellier, E., Edworthy, J., & Dennis, I. (1993). Improving auditory warning design: Quantifying and predicting the effects of different warning parameters on perceived urgency. *Human Factors*, 35(4), 693–706.
- Patterson, R. D. (1982). *Guidelines for auditory warning systems on civil aircraft* (CAA Paper 82017). Civil Aviation Authority.
- Patterson, R. D., Cosgrove, P., Milroy, R., & Lower, M. C. Auditory warnings for the British Rail inductive loop warning system. *Proceedings of the Institute of Acoustics*. [PDF](https://www.ioa.org.uk/system/files/publications/RD%20PATTERSON%20P%20COSGROVE%20R%20MILROY%20MC%20LOWER%20AUDITORY%20WARNINGS%20FOR%20THE%20BRITISH%20RAIL%20INDUCTIVE%20LOOP%20WARNING.pdf)
- Suied, C., Susini, P., & McAdams, S. (2008). Evaluating warning sound urgency with reaction times. *Journal of Experimental Psychology: Applied*, 14(3), 201–212. [PDF](https://www.mcgill.ca/mpcl/files/mpcl/suied_2008_jepappl.pdf)
- Arnal, L. H., Flinker, A., Kleinschmidt, A., Giraud, A.-L., & Poeppel, D. (2015). Human screams occupy a privileged niche in the communication soundscape. *Current Biology*, 25(15), 2051–2056.
- Schroeder, M. R. (1970). Synthesis of low-peak-factor signals and binary sequences with low autocorrelation. *IEEE Transactions on Information Theory*, 16(1), 85–89.
- Cooke, M. (2006). A glimpsing model of speech perception in noise. *Journal of the Acoustical Society of America*, 119(3), 1562–1573.
- ITU-R BS.1770: Algorithms to measure audio programme loudness and true-peak audio level.
- 浜松市「[サイレンの吹鳴パターン](https://www.city.hamamatsu.shizuoka.jp/kiki/disaster/shobo/siren.html)」（津波警報等のサイレンの吹鳴・休止時間）
- 気象庁「[津波警報・注意報、津波情報、津波予報について](https://www.jma.go.jp/jma/kishou/know/jishin/joho/tsunamiinfo.html)」

音声ファイルと生成コードは、リポジトリと同じ Apache License 2.0 で提供します。
