"""
Sonae 警報音の候補を合成して書き出す。

    python tools/alert-sounds/generate.py [出力先]

出力（既定: docs/alert-sounds/candidates/）
- <id>.ogg     アプリ組み込み用（Vorbis q6）
- <id>.mp3     試聴ページ用（必要なら --mp3）
- <id>.wav     24bit マスター（--wav 指定時のみ。リポジトリには含めない）
- manifest.json 各候補のメタデータ・ラウドネス・バイブレーションパターン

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

import synth as s

# ------------------------------------------------------------------ 共通モチーフ
#
# Sonae の「声」: 完全4度上行 → 長2度上行（A5 → D6 → E6）。
# 情報系（予報・地震情報・解除）では協和的にそのまま、警報系では倍音を不規則にずらし（非調和化）、
# 速度を上げて同じ音高の骨格を「崩した」形で使う。これにより、カテゴリが違っても同じアプリの音だと
# 学習でき、かつ情報と警報を取り違えにくい。
A5, D6, E6 = s.note_hz("A5"), s.note_hz("D6"), s.note_hz("E6")


@dataclass
class Candidate:
    id: str
    category: str  # eew_warning / eew_forecast / tsunami / quake_info / resolve
    family: str  # A / B / C / -
    title: str
    summary: str
    rationale: list[str]
    target_lufs: float
    loop: bool
    vibration_ms: list[int]  # VibrationEffect.createWaveform の timings（待機, 振動, 待機, 振動, ...）
    grade: str = ""
    audio: np.ndarray | None = field(default=None, repr=False)
    stats: dict = field(default_factory=dict)


# ------------------------------------------------------------------ 部品


def pulse(f0, dur, *, attack=0.012, release=0.03, jitter=0.0, n_partials=7, rolloff=0.8, seed=0, odd_boost=0.0):
    x = s.complex_tone(f0, dur, n_partials=n_partials, rolloff=rolloff, jitter=jitter, seed=seed, odd_boost=odd_boost)
    return x * s.envelope(len(x), attack, release)


def mallet(f0, dur=0.9, *, bright=0.35, seed=0):
    """マリンバ風の打鍵音（地震情報・解除）。bright で高次モードの量を変える。"""
    x = s.modal(f0, dur, s.MARIMBA_RATIOS, [0.55, 0.16, 0.05], [1.0, bright, bright * 0.3], seed=seed)
    # 打鍵の「コツ」感を少しだけ（帯域ノイズ 12 ms）
    click = s.noise_burst(0.012, 2_000, 5_000, seed=seed + 100) * 0.06
    x[: len(click)] += click
    return x


def vibes(f0, dur=2.0, *, seed=0):
    """
    ビブラフォン風の長い余韻（解除の和音）。教会鐘の短3度（ティアス）は長三和音とぶつかって
    うなるため、整数比に調律した鍵盤系のモードを使う。
    """
    return s.modal(f0, dur, [1.0, 4.0, 10.0], [1.1, 0.35, 0.08], [1.0, 0.22, 0.05], seed=seed)


def swell(chord, dur, *, rise=0.55, hold=0.25, fall=0.18, glide_cents=0.0, seed=0, floor=0.08):
    """
    金管の和音を「うねり」で鳴らす。音量が上がるほど倍音が増えるので、
    単なるフェードインではなく「近づいてくる」質感になる。
    """
    n = int(round(dur * s.SR))
    t = np.arange(n) / s.SR
    env = np.ones(n)
    r = int(rise * s.SR)
    f = int(fall * s.SR)
    env[:r] = floor + (1 - floor) * (np.linspace(0, 1, r) ** 1.8)
    env[n - f:] = np.linspace(1, 0, f) ** 1.5
    env[:int(0.012 * s.SR)] *= np.linspace(0, 1, int(0.012 * s.SR))  # 頭のクリック防止
    pitch = 2 ** (glide_cents / 1200 * np.clip(t / max(rise + hold, 1e-3), 0, 1))
    out = np.zeros(n)
    for i, f0 in enumerate(chord):
        # 声部ごとにわずかにデチューン（±4 cent）して厚みを出す
        detune = 2 ** ((i - (len(chord) - 1) / 2) * 4 / 1200)
        fv = s.vibrato(f0 * detune * pitch, dur, rate=5.2 + 0.3 * i, cents=6)
        out += s.brass(fv, dur, brightness_env=env, seed=seed + i)
    out = out / np.max(np.abs(out)) * env
    return out


def choke(x, keep, fade=0.07):
    """keep 秒後に余韻を止める（次の音と長2度で重なってうなるのを防ぐ。奏者が鍵盤を手で止めるのと同じ）。"""
    n, f = int(keep * s.SR), int(fade * s.SR)
    if n + f >= len(x):
        return x
    y = x.copy()
    y[n:n + f] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, f))
    y[n + f:] = 0
    return y


def blank(dur):
    return s.silence(dur)


# ------------------------------------------------------------------ 緊急地震速報（警報）


def eew_warning_a() -> np.ndarray:
    """
    Pulse Burst: モチーフ音高（A5/D6）を非調和化したパルスを、間隔を詰めながら 5 連打し、
    最後に E6 の長いパルスで「上ずって」終わる。1 セル 1.25 秒で FLAG_INSISTENT によりループ。
    """
    onsets = [0.0, 0.16, 0.30, 0.42, 0.52]  # IOI 160→140→120→100 ms（加速）
    track = blank(1.25)
    for i, at in enumerate(onsets):
        f = A5 if i % 2 == 0 else D6
        track = s.place(track, pulse(f, 0.085, jitter=0.045, seed=10 + i, odd_boost=0.4), at)
    last = pulse(s.glide(E6, E6 * 2 ** (70 / 1200), 0.36), 0.36, attack=0.010, release=0.06, jitter=0.045, seed=20, odd_boost=0.4)
    track = s.place(track, last * 1.05, 0.62)
    return track[: int(1.25 * s.SR)]


def eew_warning_b() -> np.ndarray:
    """
    Tremor: 短2度でぶつかる 2 音（A#5/B5 → 56 Hz のうなり）に 70 Hz の振幅変調を重ね、
    人の悲鳴と同じ「ラフネス」帯域（30〜150 Hz）に変調エネルギーを集める。3 連の吹鳴でループ。
    """
    track = blank(1.6)
    for i, at in enumerate([0.0, 0.42, 0.84]):
        dur = 0.32
        drop = s.glide(1.0, 2 ** (-45 / 1200), dur)
        a = s.complex_tone(s.note_hz("A#5") * drop, dur, n_partials=6, rolloff=0.75, seed=30 + i)
        b = s.complex_tone(s.note_hz("B5") * drop, dur, n_partials=6, rolloff=0.75, seed=40 + i)
        x = s.amplitude_mod(a + b, rate=70, depth=0.55)
        x *= s.envelope(len(x), 0.015, 0.045)
        track = s.place(track, x, at)
    return track[: int(1.6 * s.SR)]


def eew_warning_c() -> np.ndarray:
    """
    Chirp Triplet: 560 Hz から上昇する FM チャープを「タ・タ・ターン」のリズムで。
    上昇する音程は日常音にほぼ無く、スピーカーが弱くても帯域を掃くので必ずどこかが聞こえる。
    """
    track = blank(1.3)
    spec = [(0.0, 0.13, 1500), (0.19, 0.13, 1500), (0.38, 0.42, 1700)]
    for i, (at, dur, top) in enumerate(spec):
        sweep_dur = min(dur, 0.16)
        fk = np.concatenate([s.glide(560, top, sweep_dur), np.full(int(round((dur - sweep_dur) * s.SR)), top)])
        x = s.complex_tone(fk, dur, n_partials=4, rolloff=0.7, max_hz=7_000, seed=50 + i)
        x *= s.envelope(len(x), 0.008, 0.05)
        track = s.place(track, x, at)
    return track[: int(1.3 * s.SR)]


# ------------------------------------------------------------------ 緊急地震速報（予報）


def eew_forecast_a() -> np.ndarray:
    """Pulse 系の予報: モチーフ A5→D6→E6 を協和的・ゆっくり・柔らかい立ち上がりで 2 回。"""
    track = blank(2.3)
    for rep, base in enumerate([0.0, 1.05]):
        for i, (at, f) in enumerate([(0.0, A5), (0.22, D6), (0.44, E6)]):
            dur = 0.16 if i < 2 else 0.38
            track = s.place(track, pulse(f, dur, attack=0.04, release=0.09, n_partials=5, rolloff=1.3, seed=60 + i) * 0.9, base + at)
    return track


def eew_forecast_b() -> np.ndarray:
    """Tremor 系の予報: うなりのない完全5度（A5+E6）を 2 回、ふくらませて鳴らす。変調なし。"""
    track = blank(2.3)
    for rep, at in enumerate([0.0, 1.1]):
        dur = 0.7
        x = s.complex_tone(A5, dur, n_partials=5, rolloff=1.2, seed=70) + 0.8 * s.complex_tone(E6, dur, n_partials=5, rolloff=1.2, seed=71)
        x *= s.envelope(len(x), 0.08, 0.3)
        track = s.place(track, x, at)
    return track


def eew_forecast_c() -> np.ndarray:
    """Chirp 系の予報: 上昇しきらない緩いスライド（A5→E6）を 2 回。"""
    track = blank(2.2)
    for i, at in enumerate([0.0, 1.0]):
        fk = np.concatenate([s.glide(A5, E6, 0.28), np.full(int(0.3 * s.SR), E6)])
        x = s.complex_tone(fk, len(fk) / s.SR, n_partials=5, rolloff=1.2, seed=80 + i)
        x *= s.envelope(len(x), 0.05, 0.2)
        track = s.place(track, x, at)
    return track


# ------------------------------------------------------------------ 津波


# 段階ごとの和音: 大津波＝減三和音＋上行グライド（不安定）、津波警報＝短三和音、注意報＝空虚5度（中立）
TSUNAMI_CHORDS = {
    "major": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("D#6")],
    "warning": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("E6")],
    "advisory": [s.note_hz("A5"), s.note_hz("E6")],
}


def tsunami_swell(grade: str) -> np.ndarray:
    """
    Swell Horn: 波が寄せるように和音がふくらむ。段階は「1 セル内のうねりの数・速さ・和音」で区別する。
    大津波: 0.8 秒×3 回（速い）→ 休符、津波警報: 1.2 秒×2 回、注意報: 2.2 秒×1 回（ループしない）。
    """
    chord = TSUNAMI_CHORDS[grade]
    if grade == "major":
        n, on, gap, rest, glide_c = 3, 0.8, 0.22, 0.9, 80
    elif grade == "warning":
        n, on, gap, rest, glide_c = 2, 1.2, 0.35, 1.2, 0
    else:
        n, on, gap, rest, glide_c = 1, 2.2, 0.0, 0.8, 0
    total = n * on + (n - 1) * gap + rest
    track = blank(total)
    for i in range(n):
        rise = on * (0.55 if grade != "advisory" else 0.45)
        x = swell(chord, on, rise=rise, hold=on * 0.25, fall=on * 0.2, glide_cents=glide_c, seed=90 + i)
        track = s.place(track, x, i * (on + gap))
    return track[: int(round(total * s.SR))]


# 津波警報等のサイレン吹鳴パターン（吹鳴秒, 休止秒）。自治体の案内による（例: 浜松市「サイレンの吹鳴パターン」）
OFFICIAL_RHYTHM = {"major": (3.0, 2.0), "warning": (5.0, 6.0), "advisory": (10.0, 2.0)}


def tsunami_rhythm(grade: str) -> np.ndarray:
    """
    Rhythm: 公的なサイレンの「吹鳴/休止」の長さだけを借り、音色は Sonae の和音（サイレンのグライドは使わない）。
    屋外サイレンと同じリズムなので段階を知っている人には直感的だが、1 周期が最長 12 秒と長い。
    """
    on, off = OFFICIAL_RHYTHM[grade]
    chord = TSUNAMI_CHORDS[grade]
    x = swell(chord, on, rise=min(0.6, on * 0.2), hold=on * 0.6, fall=min(0.5, on * 0.15), seed=120)
    return np.concatenate([x, blank(off)])


# ------------------------------------------------------------------ 地震情報・解除


def quake_info(level: int) -> np.ndarray:
    """
    地震情報のチャイム。音数で最大震度の大きさを伝える（1 音: 震度1〜2、2 音: 3〜4、3 音: 5弱以上）。
    3 音のときはオクターブ上を重ね、マリンバより硬いベル寄りの音色にする。
    """
    notes = [D6] if level == 1 else [A5, D6] if level == 2 else [A5, D6, E6]
    track = blank(1.6 if level < 3 else 2.0)
    for i, f in enumerate(notes):
        x = mallet(f, bright=0.35 if level < 3 else 0.6, seed=140 + i)
        if level == 3:
            x = x + 0.35 * mallet(f * 2, dur=0.9, bright=0.2, seed=150 + i)
        if i < len(notes) - 1:
            x = choke(x, 0.17)
        track = s.place(track, x, i * 0.17)
    return track


def resolve() -> np.ndarray:
    """取消・解除: モチーフを下行（E6→D6→A5）させ、最後に長三和音の余韻で「閉じる」。"""
    track = blank(2.6)
    for i, f in enumerate([E6, D6]):
        track = s.place(track, choke(mallet(f, bright=0.25, seed=160 + i), 0.2 if i == 0 else 0.22) * 0.8, i * 0.2)
    chord = sum(vibes(f, 2.0, seed=170 + j) * a for j, (f, a) in enumerate([(A5, 1.0), (s.note_hz("C#6"), 0.6), (E6, 0.7)]))
    track = s.place(track, chord, 0.42)
    return track


# ------------------------------------------------------------------ 候補の一覧

# バイブレーション: Android の VibrationEffect.createWaveform(timings, repeat) に渡す値（ms）。
# 音のリズムと同期させる（音が出せない状況でも同じリズムで区別できる）。
CANDIDATES: list[tuple[Candidate, callable]] = [
    (Candidate(
        "eew_warning_a", "eew_warning", "A", "警報A「Pulse Burst」",
        "非調和なパルスが加速しながら連打し、上ずって終わる。最も「速さ」で緊急度を出す案。",
        ["緊急度に最も効くのは反復速度（Hellier 1993）。IOI を 160→100 ms に詰めて加速感を作る",
         "倍音を ±4.5% ずらした非調和音（Edworthy 1991）",
         "音高はモチーフ（A5/D6/E6）なので、予報・地震情報と同じアプリの音だと学習できる"],
        -11.0, True, [0, 85, 75, 85, 55, 85, 35, 85, 15, 85, 15, 360, 270], audio=None), eew_warning_a),
    (Candidate(
        "eew_warning_b", "eew_warning", "B", "警報B「Tremor」",
        "ぶつかる2音のうなりと 70 Hz の変調で、悲鳴に近い「ざらつき」を出す。最も本能に訴える案。",
        ["30〜150 Hz の振幅変調（ラフネス）は悲鳴とアラームに共通し、恐怖に関わる脳部位を強く賦活する（Arnal 2015）",
         "短2度（A#5/B5）のうなり 56 Hz も同じ帯域に入る",
         "吹鳴ごとに 45 cent 下がる音程で、機械的な一定音より切迫感を出す"],
        -11.0, True, [0, 320, 100, 320, 100, 320, 440], audio=None), eew_warning_b),
    (Candidate(
        "eew_warning_c", "eew_warning", "C", "警報C「Chirp Triplet」",
        "560 Hz から駆け上がるチャープを「タ・タ・ターン」で。帯域を掃くので小さなスピーカーでも抜ける案。",
        ["上昇グライドは日常の通知音にほとんど無く、他アプリの音と取り違えにくい",
         "560→1700 Hz を掃くので、端末ごとのスピーカーの共振帯に必ずかかる",
         "3音目を長くするリズムで「次に何かが来る」予期を作る"],
        -11.0, True, [0, 130, 60, 130, 60, 420, 500], audio=None), eew_warning_c),
    (Candidate(
        "eew_forecast_a", "eew_forecast", "A", "予報A（Pulse 系）",
        "モチーフ A5→D6→E6 を協和的・ゆっくり 2 回。警報Aと同じ音高の骨格。",
        ["立ち上がり 40 ms・純粋な倍音・ゆっくりした IOI で緊急度を意図的に下げる",
         "ループしない（1 回だけ鳴らす）"],
        -15.0, False, [0, 160, 60, 160, 60, 380, 270, 160, 60, 160, 60, 380], audio=None), eew_forecast_a),
    (Candidate(
        "eew_forecast_b", "eew_forecast", "B", "予報B（Tremor 系）",
        "うなりのない完全5度を 2 回ふくらませる。警報Bの「ざらつき」を抜いた形。",
        ["変調なし・完全5度でラフネスを最小にする", "立ち上がり 80 ms"],
        -15.0, False, [0, 700, 400, 700], audio=None), eew_forecast_b),
    (Candidate(
        "eew_forecast_c", "eew_forecast", "C", "予報C（Chirp 系）",
        "A5→E6 の緩いスライドを 2 回。警報Cの上昇を穏やかにした形。",
        ["グライド幅を 5 度に抑え、時間も 2 倍にして切迫感を下げる"],
        -15.0, False, [0, 580, 420, 580], audio=None), eew_forecast_c),
    (Candidate(
        "tsunami_swell_major", "tsunami", "A", "津波A「Swell Horn」大津波警報",
        "減三和音が上ずりながら 3 回、速く寄せる。",
        ["寄せる波を連想させる、倍音が開いていくクレッシェンド",
         "段階はうねりの回数・速さ・和音で区別（大津波＝3回・減三和音・上行）"],
        -12.0, True, [0, 800, 220, 800, 220, 800, 900], grade="major", audio=None), lambda: tsunami_swell("major")),
    (Candidate(
        "tsunami_swell_warning", "tsunami", "A", "津波A「Swell Horn」津波警報",
        "短三和音が 2 回、ゆっくり寄せる。",
        ["2 回・短三和音"], -13.0, True, [0, 1200, 350, 1200, 1200], grade="warning", audio=None), lambda: tsunami_swell("warning")),
    (Candidate(
        "tsunami_swell_advisory", "tsunami", "A", "津波A「Swell Horn」津波注意報",
        "空虚5度が 1 回、長く寄せる。ループしない。",
        ["1 回・空虚5度（中立）・ループなし"], -15.0, False, [0, 2200], grade="advisory", audio=None), lambda: tsunami_swell("advisory")),
    (Candidate(
        "tsunami_rhythm_major", "tsunami", "B", "津波B「Rhythm」大津波警報",
        "公的サイレンの吹鳴パターン（3 秒吹鳴・2 秒休止）を Sonae の和音で。",
        ["屋外サイレンと同じリズムなので、段階を知っている人には直感的",
         "サイレン特有のうなり上げ（グライド）は使わず、音色は別物にする"],
        -12.0, True, [0, 3000, 2000], grade="major", audio=None), lambda: tsunami_rhythm("major")),
    (Candidate(
        "tsunami_rhythm_warning", "tsunami", "B", "津波B「Rhythm」津波警報",
        "5 秒吹鳴・6 秒休止。", ["1 周期 11 秒。休止中に通知を見落とす可能性がある"],
        -13.0, True, [0, 5000, 6000], grade="warning", audio=None), lambda: tsunami_rhythm("warning")),
    (Candidate(
        "tsunami_rhythm_advisory", "tsunami", "B", "津波B「Rhythm」津波注意報",
        "10 秒吹鳴・2 秒休止。", ["10 秒の持続音はスマートフォンの通知音としては長い"],
        -15.0, False, [0, 10000], grade="advisory", audio=None), lambda: tsunami_rhythm("advisory")),
    (Candidate(
        "quake_info_1", "quake_info", "-", "地震情報（震度1〜2）",
        "1 音のマリンバ。", ["音数で最大震度の大きさを伝える。画面を見なくても重大さが分かる"],
        -18.0, False, [0, 60], audio=None), lambda: quake_info(1)),
    (Candidate(
        "quake_info_2", "quake_info", "-", "地震情報（震度3〜4）",
        "2 音（A5→D6）。", ["モチーフの冒頭 2 音"], -18.0, False, [0, 60, 110, 60], audio=None), lambda: quake_info(2)),
    (Candidate(
        "quake_info_3", "quake_info", "-", "地震情報（震度5弱以上）",
        "3 音のモチーフ全体＋オクターブ上。", ["音色を硬くし、オクターブを重ねて存在感を上げる（ただし警報ではない）"],
        -16.0, False, [0, 70, 100, 70, 100, 140], audio=None), lambda: quake_info(3)),
    (Candidate(
        "resolve", "resolve", "-", "取消・解除",
        "モチーフを下行させ、長三和音の余韻で閉じる。",
        ["上行（警報・情報）に対して下行で「終わった」ことを示す", "長三和音の協和で緊張を解く"],
        -18.0, False, [0, 60, 140, 60, 220, 300], audio=None), resolve),
]


# ------------------------------------------------------------------ 書き出し


def run(cmd):
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def export(cand: Candidate, out: Path, want_wav: bool, want_mp3: bool):
    with tempfile.TemporaryDirectory() as tmp:
        raw = Path(tmp) / "raw.wav"
        wavfile.write(raw, s.SR, cand.audio.astype(np.float32))
        meta = ["-metadata", f"title=Sonae {cand.title}", "-metadata", "artist=Sonae contributors",
                "-metadata", "copyright=Apache-2.0"]
        run(["ffmpeg", "-y", "-i", raw, "-c:a", "libvorbis", "-q:a", "6", *meta, out / f"{cand.id}.ogg"])
        if want_mp3:
            run(["ffmpeg", "-y", "-i", raw, "-c:a", "libmp3lame", "-q:a", "2", *meta, out / f"{cand.id}.mp3"])
        if want_wav:
            run(["ffmpeg", "-y", "-i", raw, "-c:a", "pcm_s24le", *meta, out / f"{cand.id}.wav"])


def build() -> list[Candidate]:
    result = []
    for cand, fn in CANDIDATES:
        raw = fn()
        # 津波の「うねり」はクレッシェンドそのものが意味を持つので、リミッターで頂点を潰さない（3 dB まで）。
        # パルス・打鍵音は立ち上がりを守るため 6 dB まで。
        max_gr = 3.0 if cand.category == "tsunami" else 6.0
        cand.audio, info = s.master(raw, cand.target_lufs, max_gr_db=max_gr)
        cand.stats = info | {"duration_s": round(len(cand.audio) / s.SR, 3)}
        result.append(cand)
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out", nargs="?", default=str(Path(__file__).resolve().parents[2] / "docs/alert-sounds/candidates"))
    ap.add_argument("--wav", action="store_true", help="24bit WAV マスターも書き出す")
    ap.add_argument("--mp3", action="store_true", help="試聴ページ用の MP3 も書き出す")
    args = ap.parse_args()
    if not shutil.which("ffmpeg"):
        raise SystemExit("ffmpeg が必要です")
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    cands = build()
    for c in cands:
        export(c, out, args.wav, args.mp3)
        print(f"{c.id:26s} {c.stats['duration_s']:6.2f}s  {c.stats['lufs']:6.1f} LUFS  {c.stats['true_peak_dbtp']:5.1f} dBTP")
    manifest = [{k: v for k, v in asdict(c).items() if k != "audio"} for c in cands]
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
