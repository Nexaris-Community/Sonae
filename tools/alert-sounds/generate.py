"""
Sonae 警報音の試作（第 3 版）を合成し、検証結果と一緒に書き出す。

    python tools/alert-sounds/generate.py [出力先] [--mp3] [--ogg]

ここで作るのは閉鎖環境での試聴用の試作音であり、公的な警報音でも認証済みの警報音でもない。
自動再生・無限ループはしない（1 ファイル 2〜6 秒の有限長）。

出力（既定: docs/alert-sounds/candidates/）
- DEMO_<kind>_<variant>.wav   48 kHz / 16 bit / モノラル。ピーク −12 dBFS 以下
- DEMO_<kind>_<variant>.json  生成条件・実測値・デジタル検証の結果・未検証事項
- manifest.json               全候補のメタデータ（試聴ページと analyze.py が読む）
- --mp3 / --ogg               試聴ページ用・組み込み検討用の圧縮版（再デコードしてピークとクリップを確認する）

乱数はすべて固定シードなので、同じ環境なら同じ音が生成される。
"""

from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import tempfile
from dataclasses import asdict, dataclass, field
from pathlib import Path

import numpy as np
from scipy.io import wavfile

import analyze
import instruments as ins
import synth as s

SR = s.SR
PEAK_DBFS = -12.0  # 試作用の上限（音圧・安全性の保証ではない）
MIN_S, MAX_S = 2.0, 6.0
NOTICE = "試作音です。実際の災害情報ではありません。閉鎖環境での試聴専用。自動再生しないでください。"

# ------------------------------------------------------------------ 共通モチーフ
#
# Sonae の「声」: 完全4度上行 → 長2度上行（A5 → D6 → E6）。基音は 880〜1320 Hz で、
# 小型スピーカーでも聞こえやすい 400〜1600 Hz の範囲に主成分が入る。
# 情報系（予報・地震情報・解除）では協和的にそのまま、警報系では同じ音高を速いリズムと硬い音色で使う。
A5, D6, E6 = s.note_hz("A5"), s.note_hz("D6"), s.note_hz("E6")
CS6, G5 = s.note_hz("C#6"), s.note_hz("G5")


@dataclass
class Candidate:
    id: str  # DEMO_<kind>_<variant>
    kind: str  # eew-warning / eew-forecast / major-tsunami / tsunami-warning / tsunami-advisory / quake-info-N / all-clear / training
    variant: str  # A / B / C
    category: str  # 試聴ページのまとまり: eew_warning / eew_forecast / tsunami / quake_info / resolve / training
    urgency: str  # 内部の設計ラベル: critical / warning / notice / all-clear / training（公的な警報区分との対応表ではない）
    title: str
    summary: str
    rationale: list[str]
    target_lufs: float
    vibration_ms: list[int]  # VibrationEffect.createWaveform の timings（待機, 振動, 待機, ...）。繰り返さない
    voice_script: str  # 音のあとに続ける音声の台本（音声ファイルは未作成）
    grade: str = ""
    audio: np.ndarray | None = field(default=None, repr=False)
    stats: dict = field(default_factory=dict)


def blank(dur: float) -> np.ndarray:
    return s.silence(dur)


def choke(x: np.ndarray, keep: float, fade: float = 0.07) -> np.ndarray:
    """keep 秒後に余韻を止める（次の音と重なってうなるのを防ぐ。奏者が鍵盤を手で止めるのと同じ）。"""
    n, f = s.n_of(keep), s.n_of(fade)
    if n + f >= len(x):
        return x
    y = x.copy()
    y[n:n + f] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, f))
    y[n + f:] = 0
    return y


def repeat(phrase, times: int, period: float) -> np.ndarray:
    """1 フレーズを period 秒間隔で times 回だけ置く（有限回。ファイル自体はループしない）。"""
    track = blank(period * times)
    for k in range(times):
        track = s.place(track, phrase(k), k * period)
    return track


def tremolo(x: np.ndarray, rate, depth) -> np.ndarray:
    t = np.arange(len(x)) / SR
    return x * (1 - depth * (0.5 - 0.5 * np.cos(2 * np.pi * rate * t)))


def room(x: np.ndarray, *, t60: float = 0.4, send_db: float = -20.0, size: float = 0.6) -> np.ndarray:
    """小さな部屋の短い響きだけを足す（長いリバーブは注意喚起の輪郭をぼかし、音声への接続も遅らせる）。"""
    return s.trim_tail(s.reverb(x, t60=t60, send_db=send_db, loop=False, size=size, predelay=0.006))


# ------------------------------------------------------------------ 緊急地震速報（警報）= critical
#
# 地震系の方向性: 短い区切りのある複合音。注意喚起を早く終え、音声・画面へつなぐ。
# 津波系（持続音＋水の層）と違い、持続する下敷きを持たない。


def eew_warning_a() -> np.ndarray:
    """
    Pulse Burst: モチーフの音高（A5/D6）のシンセスタブを 5 連打し、間隔を 160→100 ms に詰めながら
    ベロシティも上げる。最後に E6 の長い音がフィルターを開きながら 70 cent 上ずる。1.25 秒 × 3 回。
    """
    def phrase(k):
        track = blank(1.0)
        for i, (at, v) in enumerate(zip([0.0, 0.16, 0.30, 0.42, 0.52], [0.72, 0.78, 0.85, 0.92, 1.0])):
            f = A5 if i % 2 == 0 else D6
            x = ins.stab(f, 0.095, vel=v, bright=0.9, metal=0.3, decay=0.045, sustain=0.55, release=0.025,
                         seed=10 + i + 7 * k)
            track = s.place(track, x, at)
        n = s.n_of(0.37)
        t = np.arange(n) / SR
        rise = s.cents(70 * np.clip(t / 0.3, 0, 1) ** 1.5)
        last = ins.stab(E6, 0.37, vel=1.0, bright=1.1, metal=0.25, decay=0.35, sustain=0.85, release=0.07, pitch=rise,
                        seed=20 + k)
        octave = ins.stab(E6 * 2, 0.37, vel=0.6, bright=0.6, metal=0.0, decay=0.3, sustain=0.9, release=0.07,
                          pitch=rise, seed=24 + k)
        return s.place(track, last + 0.25 * octave * np.clip(t / 0.2, 0, 1), 0.62)

    return room(repeat(phrase, 3, 1.25), t60=0.35, send_db=-21)


def eew_warning_b() -> np.ndarray:
    """
    Pulse Gate: リード風の短いパルスでモチーフ（A5→D6→E6）を一定のテンポ（110 ms 間隔）で 3 連打し、
    250 ms 休む。これを 6 回。速さは一定のまま「タタタ・タタタ」という区切りのリズムで注意を引く。
    2 音を交互に鳴らす形（サイレンや他国の警報に多い）や、同時に鳴らす不協和な 2 音は使わない。
    """
    def group(k):
        track = blank(0.5)
        lift = 0.85 + 0.03 * k  # グループごとに少しずつ明るく
        for i, f in enumerate([A5, D6, E6]):
            d = 0.085 if i < 2 else 0.12
            x = ins.reed(f, d, vel=lift if i < 2 else min(1.0, lift + 0.1), scoop_cents=0 if i < 2 else -50,
                         seed=30 + 3 * k + i)
            if i == 2:  # 3 音目はノコギリ波のスタブを薄く重ね、フィルターの開きで「区切り」を強調する
                x = x + 0.3 * ins.stab(f, d, vel=0.8, bright=0.8, metal=0.0, decay=0.08, sustain=0.6,
                                       release=0.02, detune=4.0, seed=50 + k)
            track = s.place(track, x, i * 0.11)
        return track

    return room(repeat(group, 6, 0.58), t60=0.3, send_db=-22, size=0.5)


def eew_warning_c() -> np.ndarray:
    """
    Chirp Triplet: 560 Hz から 0.16 秒で駆け上がるスタブを「タ・タ・ターン」で。1.3 秒 × 3 回。
    掃引は短く（サイレンの数秒かけた上下とは時間の桁が違う）、3 音目の頂点だけ 11 Hz の揺れを付ける。
    """
    def phrase(k):
        track = blank(1.0)
        for i, (at, d, top) in enumerate([(0.0, 0.13, 1500), (0.19, 0.13, 1500), (0.38, 0.42, 1700)]):
            n = s.n_of(d)
            sweep = min(d, 0.16)
            f = np.concatenate([560 * (top / 560) ** np.linspace(0, 1, s.n_of(sweep)) ** 0.8,
                                np.full(n - s.n_of(sweep), top)])
            x = ins.stab(f, d, vel=0.9 if i < 2 else 1.0, bright=0.7 if i < 2 else 1.0, metal=0.15, decay=0.2,
                         sustain=0.85, release=0.05, detune=5.0, seed=60 + i + 5 * k)
            if i == 2:
                t = np.arange(n) / SR
                x = tremolo(x, 11, 0.3 * np.clip((t - 0.16) / 0.1, 0, 1))
            track = s.place(track, x, at)
        return track

    return room(repeat(phrase, 3, 1.3), t60=0.35, send_db=-21)


# ------------------------------------------------------------------ 緊急地震速報（予報）= warning


def eew_forecast_a() -> np.ndarray:
    """
    モチーフを「タ・タ・ターン」で 1 回だけ。エレピに柔らかいスタブを薄く重ね、最後の E6 を伸ばして閉じる。
    チャイムやベルの音色・上行アルペジオの 2 回反復は使わない（既存の報知チャイムとの混同を避ける）。
    """
    track = blank(2.0)
    for i, (at, f, d, v) in enumerate([(0.0, A5, 0.5, 0.65), (0.2, D6, 0.5, 0.7), (0.4, E6, 1.3, 0.8)]):
        x = ins.epiano(f, d + 0.3, vel=v, seed=70 + i)
        soft = ins.stab(f, d, vel=0.45, bright=0.35, metal=0.0, decay=0.25, sustain=0.2, release=0.2, detune=4.0,
                        seed=74 + i)
        x = x + 0.22 * np.pad(soft, (0, len(x) - len(soft)))
        if i < 2:
            x = choke(x, 0.19)
        else:
            # 伸ばす E6: ゆっくり開くローパスのユニゾン（0.6 秒かけて倍音が増える）と遅れて深まるビブラートで、
            # 打鍵のあとも音色が動き続けるようにする
            n = s.n_of(d)
            t = np.arange(n) / SR
            ff = f * s.cents(6 * np.clip((t - 0.3) / 0.4, 0, 1) * np.sin(2 * np.pi * 5.2 * t))
            sus = s.lowpass(s.supersaw(ff, n, voices=3, detune_cents=4, seed=78), ff * (1.1 + 3.2 * np.clip(t / 0.6, 0, 1)), q=0.8)
            sus = sus / (np.max(np.abs(sus)) + 1e-12) * s.adsr(n, 0.08, 1.0, 1.0, 0.35)
            x = x + 0.3 * np.pad(sus, (0, len(x) - n))
        track = s.place(track, x, at)
    return room(track, t60=0.5, send_db=-19, size=0.8)


def eew_forecast_b() -> np.ndarray:
    """母音「オ」の響きを持つ完全5度（A5+E6）を 2 回ふくらませる。変調もうなりもない。"""
    def swell(k):
        d = 0.75
        n = s.n_of(d)
        x = ins.vocal(A5, d, "o", breath=0.06, seed=80 + k) + 0.8 * ins.vocal(E6, d, "o", breath=0.06, seed=85 + k)
        return x * s.adsr(n, 0.09, 1.0, 1.0, 0.32)

    return room(repeat(swell, 2, 1.05), t60=0.5, send_db=-19, size=0.8)


def eew_forecast_c() -> np.ndarray:
    """柔らかいフィルターのかかった A5→E6 のスライド（0.28 秒）を 2 回。到達点でエレピが鳴る。"""
    def slide(k):
        d = 0.6
        n = s.n_of(d)
        g = s.n_of(0.28)
        f = np.concatenate([A5 * (E6 / A5) ** np.linspace(0, 1, g), np.full(n - g, E6)])
        osc = s.supersaw(f, n, voices=3, detune_cents=4, seed=90 + k)
        x = s.lowpass(osc, f * 2.6, q=1.0) * s.adsr(n, 0.05, 1.0, 1.0, 0.22)
        return x / (np.max(np.abs(x)) + 1e-12) + 0.35 * ins.epiano(E6, d, vel=0.5, seed=95 + k) * np.r_[np.zeros(g), np.ones(n - g)]

    return room(repeat(slide, 2, 1.0), t60=0.45, send_db=-21, size=0.8)


# ------------------------------------------------------------------ 津波
#
# 津波系の方向性: まとまりのある持続音と短いアクセント。地震系との違いは「持続する金管の和音＋水の層」。
# 段階は 1 フレーズ内の時間構造（うねり・アクセントの数と間隔）と和音で区別し、音量だけでは区別しない。
# 音程を数秒かけて上げ下げする形はサイレンと紛らわしいので使わない（音高は固定）。

TSUNAMI_CHORDS = {
    "major": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("D#6")],  # 減三和音（不安定）
    "warning": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("E6")],  # 短三和音
    "advisory": [s.note_hz("A5"), s.note_hz("E6")],  # 空虚5度（中立）
}


def accent(chord, seed: int, level: float = 1.0) -> np.ndarray:
    """金管の和音を短く強く吹く（0.14 秒）。うねりの頂点やパルスに使う。"""
    d = 0.14
    n = s.n_of(d)
    env = s.adsr(n, 0.006, 0.06, 0.6, 0.05)
    x = ins.brass_section(chord, d, env, seed=seed, stagger=0.004)
    return x / (np.max(np.abs(x)) + 1e-12) * level


def tsunami_swell(grade: str) -> np.ndarray:
    """
    Swell Horn: 金管の和音がふくらみ、頂点で短いアクセントを吹いて切る。ふくらむときに水の「ザーッ」という層が重なる。
    大津波: 0.8 秒 × 3 回（速い・減三和音）、津波警報: 1.2 秒 × 2 回（短三和音）、注意報: 2.2 秒 × 1 回（空虚5度・アクセントなし）。
    """
    chord = TSUNAMI_CHORDS[grade]
    n_sw, on, gap = {"major": (3, 0.8, 0.22), "warning": (2, 1.2, 0.35), "advisory": (1, 2.2, 0.0)}[grade]
    track = blank(n_sw * on + (n_sw - 1) * gap + 0.4)
    for i in range(n_sw):
        n = s.n_of(on)
        env = s.swell_env(n, rise=on * 0.55, fall=on * 0.2)
        x = ins.brass_section(chord, on, env, seed=100 + 20 * i)
        x = x / (np.max(np.abs(x)) + 1e-12) + 0.1 * ins.wash(on, env, seed=130 + i)
        at = i * (on + gap)
        track = s.place(track, x, at)
        if grade != "advisory":
            track = s.place(track, 0.55 * accent(chord, seed=140 + i), at + on * 0.62)
    return room(track, t60=0.6, send_db=-19, size=1.0)


def tsunami_pulse(grade: str) -> np.ndarray:
    """
    Pulse Horn: 金管の和音を小さく持続させ（下敷き）、その上で短いアクセントを区切って吹く。
    大津波: 3 連 × 3 回、津波警報: 2 連 × 3 回、注意報: 1 回 × 2 回（間隔も長い）。
    A と同じ和音・水の層を使うので同じ「津波の音」と分かり、時間構造で A と区別できる。
    """
    chord = TSUNAMI_CHORDS[grade]
    per, period, ioi = {"major": (3, 0.95, 0.15), "warning": (2, 1.15, 0.2), "advisory": (1, 1.3, 0.0)}[grade]
    groups = 3 if grade != "advisory" else 2
    dur = groups * period + 0.2
    n = s.n_of(dur)
    t = np.arange(n) / SR
    bed_env = np.clip(t / 0.25, 0, 1) * np.clip((dur - 0.1 - t) / 0.35, 0, 1) * 0.28
    bed = ins.brass_section(chord, dur, bed_env, seed=160)
    track = bed / (np.max(np.abs(bed)) + 1e-12) * 0.28 + 0.06 * ins.wash(dur, bed_env / 0.28 * 0.6, seed=165)
    for g in range(groups):
        for j in range(per):
            track = s.place(track, accent(chord, seed=170 + 5 * g + j, level=0.85 if j < per - 1 else 1.0),
                            g * period + j * ioi)
    return room(track, t60=0.5, send_db=-20, size=0.9)


# ------------------------------------------------------------------ 地震情報 = notice、解除 = all-clear、訓練 = training


def quake_info(level: int) -> np.ndarray:
    """
    地震情報の合図。音数で最大震度の大きさを伝える（1 音: 震度1〜2、2 音: 3〜4、3 音: 5弱以上）。
    マレット（木の打鍵と共鳴管）にエレピを薄く重ねる。3 音のときはマレットを硬くし、1 オクターブ上のマレットを重ねる。
    ベルやチャイムの音色は使わない。
    """
    notes = [D6] if level == 1 else [A5, D6] if level == 2 else [A5, D6, E6]
    step = 0.17
    track = blank(MIN_S)
    for i, f in enumerate(notes):
        x = ins.mallet(f, 1.3, hardness=0.45 if level < 3 else 0.75, seed=160 + i)
        x = x + 0.3 * ins.epiano(f, 1.3, vel=0.55, seed=165 + i)
        if level == 3:
            x = x + 0.2 * ins.mallet(f * 2, 1.3, hardness=0.6, tube=0.1, seed=172 + i)
        if i < len(notes) - 1:
            x = choke(x, step)
        track = s.place(track, x, i * step)
    track = s.echo(track, step * 2, feedback=0.25, mix=0.16, lp_hz=3_000, repeats=2)
    return room(track, t60=0.5, send_db=-19, size=0.8)


def resolve() -> np.ndarray:
    """
    取消・解除の通知: マレットでモチーフを下行（E6→D6）させ、エレピの長三和音（A5・C#6・E6）を
    ゆっくりアルペジオで置いて閉じる。「安全宣言」ではなく、解除情報の確認を促す低緊急度の合図。
    """
    track = blank(2.6)
    for i, f in enumerate([E6, D6]):
        track = s.place(track, choke(ins.mallet(f, 1.0, hardness=0.35, seed=180 + i), 0.2 if i == 0 else 0.22) * 0.8, i * 0.24)
    for j, (f, a) in enumerate([(A5, 1.0), (CS6, 0.7), (E6, 0.75)]):
        track = s.place(track, ins.epiano(f, 1.9, vel=0.55, seed=190 + j) * a, 0.5 + 0.06 * j)
    track = s.place(track, 0.07 * ins.pad([A5, CS6, E6], 1.8, attack=0.35, release=0.7, seed=196), 0.5)
    return room(track, t60=0.6, send_db=-18, size=0.9)


def training() -> np.ndarray:
    """
    訓練・テスト通知の識別音: 同じ高さ（G5）の柔らかい 2 打を、ゆっくり（0.5 秒間隔）。下に 5 度の薄いパッド。
    モチーフ（A5/D6/E6）を使わず、上行も下行もしないので、警報・情報・解除のどれとも違う。
    """
    track = blank(MIN_S)
    for i in range(2):
        x = ins.mallet(G5, 1.1, hardness=0.25, tube=0.45, seed=200 + i) * 0.8 + 0.25 * ins.epiano(G5, 1.1, vel=0.4, seed=205 + i)
        track = s.place(track, choke(x, 0.42) if i == 0 else x, 0.5 * i)
    track = s.place(track, 0.06 * ins.pad([G5, s.note_hz("D6")], 1.4, attack=0.3, release=0.5, seed=208), 0.0)
    return room(track, t60=0.45, send_db=-20, size=0.7)


# ------------------------------------------------------------------ 音声の台本（音声ファイルは未作成）
#
# 注意音と音声は重ねない。音（有限回）→ 音声 → 画面の詳細、の順。行動の文言は公的なガイドラインに合わせて
# 管理者が最終確認する。訓練で使うときは冒頭と終わりに「これは訓練です」を入れる。

VOICE = {
    "eew": "緊急地震速報です。強い揺れに警戒してください。頭を守り、身の安全を確保してください。",
    "eew_forecast": "緊急地震速報（予報）です。揺れに注意してください。",
    "major": "大津波警報が発表されました。直ちに高台や津波避難ビルなど、高い安全な場所へ避難してください。解除されるまで戻らないでください。",
    "warning": "津波警報が発表されました。高台や津波避難ビルなど、安全な場所へ避難してください。",
    "advisory": "津波注意報が発表されました。海の中や海岸付近から離れてください。",
    "quake": "地震情報です。画面で震度と震源を確認してください。",
    "resolve": "情報が取り消し、または解除されました。自治体などの避難情報も確認してください。",
    "training": "これは訓練です。実際の災害情報ではありません。…（訓練の内容）…以上で訓練を終わります。",
}

# ------------------------------------------------------------------ 候補の一覧
#
# バイブレーション: Android の VibrationEffect.createWaveform(timings, -1)（繰り返さない）に渡す値（ms）。
# 音のリズムと同期させる（音が出せない状況でも同じリズムで区別できる）。

def vib_seq(on_off: list[tuple[float, float]]) -> list[int]:
    """(開始秒, 長さ秒) の並びから timings を作る。"""
    out, t = [], 0.0
    for at, d in on_off:
        out += [round((at - t) * 1000), round(d * 1000)]
        t = at + d
    return out


CANDIDATES: list[tuple[Candidate, callable]] = [
    (Candidate(
        "DEMO_eew-warning_A", "eew-warning", "A", "eew_warning", "critical", "地震 A「Pulse Burst」",
        "シンセスタブが加速しながら強さを増して連打し、最後の音がフィルターを開きながら上ずる。1.25 秒のフレーズを 3 回。",
        ["緊急度は反復速度で出す（Hellier 1993）。打鍵の間隔を 160→100 ms に詰め、強さも 0.72→1.0 に上げる",
         "音量ではなく、テンポ・音色の硬さ・音域で警報と情報を区別する",
         "モチーフ（A5/D6/E6）なので、予報・地震情報と同じアプリの音だと学習できる"],
        -22.0, vib_seq([(k * 1.25 + a, d) for k in range(3) for a, d in
                        [(0, .085), (.16, .085), (.30, .085), (.42, .085), (.52, .085), (.62, .36)]]),
        VOICE["eew"]), eew_warning_a),
    (Candidate(
        "DEMO_eew-warning_B", "eew-warning", "B", "eew_warning", "critical", "地震 B「Pulse Gate」",
        "リード風の短いパルスでモチーフを 3 連打し、短く休む。一定のテンポの「タタタ・タタタ」を 6 回。",
        ["リズム重視の案。速さは一定にして、区切り（休符）で注意を引く",
         "第 2 版の B（短2度の 2 音＋70 Hz の変調で悲鳴に寄せた音）は、恐怖を最大化する方向の調整で、"
         "同時に鳴る不協和な 2 音が他国の警報の注意信号の構成に近いため取りやめた",
         "奇数倍音が中心の中空な音色で、A（ノコギリ波の明るいスタブ）と聞き分けられる"],
        -22.0, vib_seq([(g * 0.58 + i * 0.11, 0.085 if i < 2 else 0.12) for g in range(6) for i in range(3)]),
        VOICE["eew"]), eew_warning_b),
    (Candidate(
        "DEMO_eew-warning_C", "eew-warning", "C", "eew_warning", "critical", "地震 C「Chirp Triplet」",
        "560 Hz から短く駆け上がるスタブを「タ・タ・ターン」で。1.3 秒のフレーズを 3 回。",
        ["連続的な周波数変化の案。掃引は 0.16 秒と短く、サイレンの数秒かけた上下とは時間の桁が違う",
         "560→1700 Hz を掃くので、端末ごとのスピーカーの共振帯に必ずかかる",
         "モチーフの音高を使わないので、ほかの音との一貫性は A・B より弱い"],
        -22.0, vib_seq([(k * 1.3 + a, d) for k in range(3) for a, d in [(0, .13), (.19, .13), (.38, .42)]]),
        VOICE["eew"]), eew_warning_c),
    (Candidate(
        "DEMO_eew-forecast_A", "eew-forecast", "A", "eew_forecast", "warning", "予報 A",
        "エレピに柔らかいスタブを重ね、モチーフを「タ・タ・ターン」で 1 回だけ。",
        ["警報 A と同じ音高の骨格を、柔らかい音色・遅いテンポ・1 回だけで", "ベルやチャイムの音色、上行アルペジオの 2 回反復は使わない"],
        -25.0, vib_seq([(0, .16), (.2, .16), (.4, .4)]), VOICE["eew_forecast"]), eew_forecast_a),
    (Candidate(
        "DEMO_eew-forecast_B", "eew-forecast", "B", "eew_forecast", "warning", "予報 B",
        "母音「オ」の響きの完全5度を 2 回ふくらませる。",
        ["変調なし・完全5度でラフネスを最小にする", "立ち上がり 90 ms"],
        -25.0, vib_seq([(0, .75), (1.05, .75)]), VOICE["eew_forecast"]), eew_forecast_b),
    (Candidate(
        "DEMO_eew-forecast_C", "eew-forecast", "C", "eew_forecast", "warning", "予報 C",
        "柔らかいフィルターのかかった A5→E6 のスライドを 2 回。到達点でエレピが鳴る。",
        ["グライド幅を 5 度に抑え、時間も警報 C の約 2 倍にして切迫感を下げる"],
        -25.0, vib_seq([(0, .6), (1.0, .6)]), VOICE["eew_forecast"]), eew_forecast_c),
    (Candidate(
        "DEMO_major-tsunami_A", "major-tsunami", "A", "tsunami", "critical", "津波 A「Swell Horn」大津波警報",
        "金管の減三和音が 0.8 秒ずつ 3 回、速くふくらみ、頂点で短いアクセントを吹いて切る。",
        ["持続音（うねり）と短いアクセントの組み合わせ。地震系の短い区切りの音と聞き分けられる",
         "段階はうねりの回数・速さ・和音で区別（大津波＝3 回・減三和音）。音量だけには頼らない",
         "第 2 版の上行グライドは、サイレンの音程の上げ下げと紛らわしいので取りやめた"],
        -22.0, vib_seq([(i * 1.02, .8) for i in range(3)]), VOICE["major"], grade="major"),
     lambda: tsunami_swell("major")),
    (Candidate(
        "DEMO_tsunami-warning_A", "tsunami-warning", "A", "tsunami", "critical", "津波 A「Swell Horn」津波警報",
        "金管の短三和音が 1.2 秒ずつ 2 回、ゆっくりふくらむ。", ["2 回・短三和音"],
        -23.0, vib_seq([(0, 1.2), (1.55, 1.2)]), VOICE["warning"], grade="warning"), lambda: tsunami_swell("warning")),
    (Candidate(
        "DEMO_tsunami-advisory_A", "tsunami-advisory", "A", "tsunami", "warning", "津波 A「Swell Horn」津波注意報",
        "空虚5度が 2.2 秒、1 回だけふくらむ。アクセントなし。", ["1 回・空虚5度（中立）・アクセントなし"],
        -25.0, vib_seq([(0, 2.2)]), VOICE["advisory"], grade="advisory"), lambda: tsunami_swell("advisory")),
    (Candidate(
        "DEMO_major-tsunami_B", "major-tsunami", "B", "tsunami", "critical", "津波 B「Pulse Horn」大津波警報",
        "小さく持続する金管の和音の上で、短いアクセントを 3 連 × 3 回。",
        ["第 2 版の B（自治体サイレンの吹鳴・休止の長さを借りた案）は、公的信号のリズムの模倣にあたるため取りやめ、"
         "独自の時間構造に置き換えた",
         "A と同じ和音・水の層を使い、同じ「津波の音」と分かるようにする"],
        -22.0, vib_seq([(g * 0.95 + j * 0.15, .1) for g in range(3) for j in range(3)]), VOICE["major"], grade="major"),
     lambda: tsunami_pulse("major")),
    (Candidate(
        "DEMO_tsunami-warning_B", "tsunami-warning", "B", "tsunami", "critical", "津波 B「Pulse Horn」津波警報",
        "持続する短三和音の上で、アクセントを 2 連 × 3 回。", ["2 連・短三和音"],
        -23.0, vib_seq([(g * 1.15 + j * 0.2, .1) for g in range(3) for j in range(2)]), VOICE["warning"], grade="warning"),
     lambda: tsunami_pulse("warning")),
    (Candidate(
        "DEMO_tsunami-advisory_B", "tsunami-advisory", "B", "tsunami", "warning", "津波 B「Pulse Horn」津波注意報",
        "持続する空虚5度の上で、アクセントを 1 回 × 2 回。", ["1 回ずつ・空虚5度"],
        -25.0, vib_seq([(0, .1), (1.3, .1)]), VOICE["advisory"], grade="advisory"), lambda: tsunami_pulse("advisory")),
    (Candidate(
        "DEMO_quake-info-1_A", "quake-info-1", "A", "quake_info", "notice", "地震情報（震度1〜2）",
        "1 音のマリンバ。", ["音数で最大震度の大きさを伝える。画面を見なくても重大さの見当がつく"],
        -27.0, [0, 60], VOICE["quake"]), lambda: quake_info(1)),
    (Candidate(
        "DEMO_quake-info-2_A", "quake-info-2", "A", "quake_info", "notice", "地震情報（震度3〜4）",
        "2 音（A5→D6）。", ["モチーフの冒頭 2 音"], -27.0, [0, 60, 110, 60], VOICE["quake"]), lambda: quake_info(2)),
    (Candidate(
        "DEMO_quake-info-3_A", "quake-info-3", "A", "quake_info", "notice", "地震情報（震度5弱以上）",
        "3 音のモチーフ全体。マレットを硬くし、オクターブ上を重ねる。",
        ["音色を硬くして存在感を上げる（ただし警報ではないので、速い反復はしない）", "第 2 版の FM ベルはチャイムと紛らわしいので外した"],
        -26.0, [0, 70, 100, 70, 100, 140], VOICE["quake"]), lambda: quake_info(3)),
    (Candidate(
        "DEMO_all-clear_A", "all-clear", "A", "resolve", "all-clear", "取消・解除",
        "モチーフを下行させ、エレピの長三和音をゆっくりアルペジオで置いて閉じる。",
        ["上行（警報・情報）に対して下行で「情報が終わった」ことを示す。安全宣言ではない",
         "第 2 版より残響を短くし（1.6→0.6 秒）、ベルを外した"],
        -28.0, [0, 60, 180, 60, 260, 300], VOICE["resolve"]), resolve),
    (Candidate(
        "DEMO_training_A", "training", "A", "training", "training", "訓練・テスト通知",
        "同じ高さの柔らかい 2 打をゆっくり。モチーフを使わない穏やかな識別音。",
        ["訓練・テスト通知が本物の警報・情報と取り違えられないよう、音高・リズム・音色をすべて変える",
         "必ず「これは訓練です」の音声・表示と組み合わせる"],
        -28.0, [0, 60, 440, 60], VOICE["training"]), training),
]


# ------------------------------------------------------------------ マスタリングと検証

# 試作の既定: 圧縮・歪みは控えめ、真のピーク −12.3 dBTP 以下（16 bit 化後のサンプルピーク −12 dBFS 以下を保証する余裕）
MASTER = dict(comp=(-20.0, 1.6), drive_db=1.0, presence_db=1.0, ceiling_db=-12.3, max_gr_db=3.0)

NOT_TESTED = [
    "実機での音圧（dB SPL）", "人による認知・識別・誤認の試験", "公式音・既存の通知音との混同試験",
    "対象端末（スマートフォン・PC・館内スピーカー等）での再生", "規格への適合", "音声の明瞭度（音声ファイルは未作成）",
    "高齢者・聴覚特性の異なる人による聴取",
]


def pad_edges(x: np.ndarray) -> np.ndarray:
    """先頭 10 ms・末尾 50 ms を無音にし、最短 2 秒にそろえる。"""
    y = np.concatenate([np.zeros(s.n_of(0.01)), x, np.zeros(s.n_of(0.05))])
    if len(y) < s.n_of(MIN_S):
        y = np.concatenate([y, np.zeros(s.n_of(MIN_S) - len(y))])
    return y


def digital_checks(path: Path) -> dict:
    """書き出した WAV を読み直し、形式・長さ・ピーク・クリップ・先頭末尾・DC オフセットを確かめる。"""
    sr, raw = wavfile.read(path)
    channels = 1 if raw.ndim == 1 else raw.shape[1]
    bits = raw.dtype.itemsize * 8
    x = raw.astype(np.float64) / 32768
    peak = np.max(np.abs(x))
    rms = np.sqrt(np.mean(x**2))
    dc = float(np.mean(x))
    clipped = int(np.sum((raw <= -32768) | (raw >= 32767)))
    dur = len(raw) / sr
    db = lambda v: round(20 * np.log10(max(v, 1e-12)), 2)
    checks = {
        "format_48k_16bit_mono": (sr, bits, channels) == (SR, 16, 1),
        "duration_2_to_6_seconds": MIN_S <= dur <= MAX_S,
        "no_clipping": clipped == 0,
        "peak_at_or_below_-12dBFS": db(peak) <= PEAK_DBFS + 0.01,
        "silent_edges": int(raw[0]) == 0 and int(raw[-1]) == 0,
        "small_dc_offset": abs(dc) < 0.001,
    }
    checks = {k: bool(v) for k, v in checks.items()}
    return {
        "sample_rate_hz": int(sr), "bits": bits, "channels": channels, "duration_s": round(dur, 3),
        "peak_dbfs": float(db(peak)), "true_peak_dbtp": float(db(np.max(np.abs(analyze.oversampled(x))))),
        "rms_dbfs": float(db(rms)), "clipped_samples": clipped, "dc_offset": round(dc, 8),
    }, checks


def check_encoded(path: Path) -> float:
    """圧縮版を再デコードし、ピーク（dBFS）を返す。クリップしていれば止める。"""
    out = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "1", "-"], check=True,
                         capture_output=True).stdout
    y = np.frombuffer(out, dtype=np.float32)
    peak = float(np.max(np.abs(y)))
    if peak >= 0.99:
        raise RuntimeError(f"再エンコード後にクリップ: {path}")
    return round(20 * np.log10(peak), 2)


def run(cmd):
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def export(cand: Candidate, out: Path, want_mp3: bool, want_ogg: bool) -> dict:
    wav = out / f"{cand.id}.wav"
    pcm = np.clip(np.round(cand.audio * 32768), -32768, 32767).astype(np.int16)
    wavfile.write(wav, SR, pcm)
    measured, checks = digital_checks(wav)
    acoustic = analyze.analyze(analyze.load(wav))
    info = {
        "notice": NOTICE,
        "id": cand.id, "kind": cand.kind, "variant": cand.variant, "urgency_label": cand.urgency,
        "urgency_note": "内部の設計ラベル。気象庁の警報区分や日本の警戒レベルとの対応表ではない",
        "title": cand.title,
        "generator": {"script": "tools/alert-sounds/generate.py", "seeded": True, "target_lufs": cand.target_lufs,
                      "master": MASTER},
        **measured,
        "lufs": acoustic["lufs"],
        "acoustic": {k: v for k, v in acoustic.items() if k not in ("duration_s", "lufs", "true_peak_dbtp")},
        "checks": checks,
        "digital_checks_passed": all(checks.values()),
        "not_tested": NOT_TESTED,
        "vibration_ms": cand.vibration_ms,
        "voice_script": cand.voice_script,
        "voice_announcement_included": False,
        "approved_for_public_use": False,
        "approved_for_operation": False,
    }
    if not info["digital_checks_passed"]:
        raise RuntimeError(f"デジタル検証に失敗: {wav} {checks}")
    meta = ["-fflags", "+bitexact", "-flags:a", "+bitexact", "-metadata", f"title=DEMO Sonae {cand.title}（試作音）",
            "-metadata", "comment=" + NOTICE, "-metadata", "artist=Sonae contributors", "-metadata", "copyright=Apache-2.0"]
    if want_mp3:
        run(["ffmpeg", "-y", "-i", wav, "-c:a", "libmp3lame", "-q:a", "2", *meta, out / f"{cand.id}.mp3"])
        check_encoded(out / f"{cand.id}.mp3")
    if want_ogg:
        run(["ffmpeg", "-y", "-i", wav, "-c:a", "libvorbis", "-q:a", "6", *meta, out / f"{cand.id}.ogg"])
        check_encoded(out / f"{cand.id}.ogg")
    (out / f"{cand.id}.json").write_text(json.dumps(info, ensure_ascii=False, indent=2) + "\n")
    return info


def build() -> list[Candidate]:
    result = []
    for cand, fn in CANDIDATES:
        y, info = s.master(fn(), cand.target_lufs, loop=False, **MASTER)
        cand.audio = pad_edges(y)
        cand.stats = info
        result.append(cand)
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out", nargs="?", default=str(Path(__file__).resolve().parents[2] / "docs/alert-sounds/candidates"))
    ap.add_argument("--mp3", action="store_true", help="試聴ページ用の MP3 も書き出す")
    ap.add_argument("--ogg", action="store_true", help="組み込み検討用の Ogg Vorbis も書き出す")
    args = ap.parse_args()
    if not shutil.which("ffmpeg"):
        raise SystemExit("ffmpeg が必要です")
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    print("試作音です（実際の災害情報ではありません）。試聴は小さな音量から。")
    manifest = []
    for c in build():
        info = export(c, out, args.mp3, args.ogg)
        print(f"{c.id:26s} {info['duration_s']:5.2f}s  {info['lufs']:6.1f} LUFS  peak {info['peak_dbfs']:6.2f} dBFS  "
              f"TP {info['true_peak_dbtp']:6.2f} dBTP  checks {'OK' if info['digital_checks_passed'] else 'NG'}")
        manifest.append({k: v for k, v in asdict(c).items() if k not in ("audio", "stats")})
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
