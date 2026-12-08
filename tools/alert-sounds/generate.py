"""
Sonae 警報音の候補を合成して書き出す。

    python tools/alert-sounds/generate.py [出力先] [--wav] [--mp3]

出力（既定: docs/alert-sounds/candidates/）
- <id>.ogg      アプリ組み込み用（Vorbis q6）
- <id>.mp3      試聴ページ用（--mp3）
- <id>.wav      24bit マスター（--wav。リポジトリには含めない）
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

import instruments as ins
import synth as s

SR = s.SR

# ------------------------------------------------------------------ 共通モチーフ
#
# Sonae の「声」: 完全4度上行 → 長2度上行（A5 → D6 → E6）。
# 情報系（予報・地震情報・解除）では協和的にそのまま、警報系では同じ音高を非調和な金属音・速いリズムで
# 「崩した」形で使う。カテゴリが違っても同じアプリの音だと学習でき、かつ情報と警報を取り違えにくい。
A5, D6, E6 = s.note_hz("A5"), s.note_hz("D6"), s.note_hz("E6")
CS6 = s.note_hz("C#6")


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


def blank(dur: float) -> np.ndarray:
    return s.silence(dur)


def choke(x: np.ndarray, keep: float, fade: float = 0.07) -> np.ndarray:
    """keep 秒後に余韻を止める（次の音と長2度で重なってうなるのを防ぐ。奏者が鍵盤を手で止めるのと同じ）。"""
    n, f = s.n_of(keep), s.n_of(fade)
    if n + f >= len(x):
        return x
    y = x.copy()
    y[n:n + f] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, f))
    y[n + f:] = 0
    return y


def cell(x: np.ndarray, dur: float) -> np.ndarray:
    """ループ用に長さを dur 秒ちょうどにそろえる（はみ出した余韻は先頭へ回り込ませる）。"""
    n = s.n_of(dur)
    out = np.zeros(n)
    for k in range(0, len(x), n):
        chunk = x[k:k + n]
        out[: len(chunk)] += chunk
    return out


def tremolo(x: np.ndarray, rate: float, depth: float) -> np.ndarray:
    """
    振幅変調。30〜150 Hz の変調は「ラフネス（粗さ）」として知覚され、
    悲鳴やアラームに共通する聴覚上の特徴（Arnal et al., 2015, Current Biology）。
    """
    t = np.arange(len(x)) / SR
    return x * (1 - depth * (0.5 - 0.5 * np.cos(2 * np.pi * rate * t)))


# ------------------------------------------------------------------ 緊急地震速報（警報）


def eew_warning_a() -> np.ndarray:
    """
    Pulse Burst: モチーフの音高（A5/D6）のシンセスタブを 5 連打し、間隔を 160→100 ms に詰めながら
    ベロシティも上げていく（だんだん明るく・強く）。最後に E6 の長い音がフィルターを開きながら上ずる。
    非調和な金属成分はアタックにだけ乗せ、音程感は保つ。小さな部屋の響きで「その場で鳴っている」実在感を出す。
    """
    dur = 1.25
    track = blank(dur)
    onsets = [0.0, 0.16, 0.30, 0.42, 0.52]
    vels = [0.72, 0.78, 0.85, 0.92, 1.0]
    for i, (at, v) in enumerate(zip(onsets, vels)):
        f = A5 if i % 2 == 0 else D6
        x = ins.stab(f, 0.095, vel=v, bright=0.9, metal=0.4, decay=0.045, sustain=0.55, release=0.025, seed=10 + i)
        track = s.place(track, x, at)
    n = s.n_of(0.37)
    t = np.arange(n) / SR
    rise = s.cents(70 * np.clip(t / 0.3, 0, 1) ** 1.5)
    last = ins.stab(E6, 0.37, vel=1.0, bright=1.25, metal=0.3, decay=0.35, sustain=0.85, release=0.07, pitch=rise, seed=20)
    octave = ins.stab(E6 * 2, 0.37, vel=0.6, bright=0.6, metal=0.0, decay=0.3, sustain=0.9, release=0.07, pitch=rise, seed=21)
    last += 0.28 * octave * np.clip(t / 0.2, 0, 1)
    track = s.place(track, last, 0.62)
    track = cell(track, dur)
    return s.reverb(track, t60=0.4, send_db=-18, loop=True, size=0.6, predelay=0.006)


def eew_warning_b() -> np.ndarray:
    """
    Tremor: 母音「ア」のフォルマントを持つ声のような 2 音（A#5/B5、短2度のうなり 56 Hz）に
    70 Hz の振幅変調を重ね、人の悲鳴と同じ「ラフネス」帯域（30〜150 Hz）に変調を集める。
    吹鳴ごとに 45 cent 下がり、2 回目だけ少し弱くして「叫び」の抑揚を付ける。
    """
    dur = 1.6
    track = blank(dur)
    for i, (at, acc) in enumerate([(0.0, 1.0), (0.42, 0.88), (0.84, 1.0)]):
        d = 0.33
        n = s.n_of(d)
        drop = s.cents(np.linspace(0, -45, n))
        x = ins.vocal(s.note_hz("A#5") * drop, d, "a", seed=30 + i) + ins.vocal(s.note_hz("B5") * drop, d, "a", seed=40 + i)
        x = tremolo(x, rate=70, depth=0.55) * s.adsr(n, 0.012, 0.25, 0.8, 0.05)
        x += ins.tick(n, 0.25, lo=1_800, hi=5_000, dur=0.008, seed=50 + i)
        track = s.place(track, s.saturate(x, 6.0, mix=0.5) * acc, at)
    track = cell(track, dur)
    return s.reverb(track, t60=0.35, send_db=-19, loop=True, size=0.5, predelay=0.005)


def eew_warning_c() -> np.ndarray:
    """
    Chirp Triplet: 560 Hz から駆け上がるスタブを「タ・タ・ターン」で。
    3 音目は頂点で 11 Hz のトレモロ（ラフネス帯域の外）とフィルターの開きで張り詰めさせる。
    """
    dur = 1.3
    track = blank(dur)
    for i, (at, d, top) in enumerate([(0.0, 0.13, 1500), (0.19, 0.13, 1500), (0.38, 0.42, 1700)]):
        n = s.n_of(d)
        sweep = min(d, 0.16)
        f = np.concatenate([560 * (top / 560) ** np.linspace(0, 1, s.n_of(sweep)) ** 0.8, np.full(n - s.n_of(sweep), top)])
        x = ins.stab(f, d, vel=0.9 if i < 2 else 1.0, bright=0.7 if i < 2 else 1.1, metal=0.2, decay=0.2, sustain=0.85,
                     release=0.05, detune=5.0, seed=60 + i)
        if i == 2:
            t = np.arange(n) / SR
            x = tremolo(x, 11, 0.35 * np.clip((t - 0.16) / 0.1, 0, 1))
        track = s.place(track, x, at)
    track = cell(track, dur)
    return s.reverb(track, t60=0.4, send_db=-18, loop=True, size=0.6, predelay=0.006)


# ------------------------------------------------------------------ 緊急地震速報（予報）


def eew_forecast_a() -> np.ndarray:
    """Pulse 系の予報: エレピでモチーフ A5→D6→E6 を 2 回。下に空虚5度のパッドを薄く敷く。"""
    track = blank(2.3)
    for base in (0.0, 1.05):
        for i, (at, f, v) in enumerate([(0.0, A5, 0.7), (0.22, D6, 0.75), (0.44, E6, 0.85)]):
            x = ins.epiano(f, 0.9, vel=v, seed=70 + i)
            if i < 2:
                x = choke(x, 0.3)
            track = s.place(track, x, base + at)
    track += 0.07 * np.pad(ins.pad([A5, E6], 2.1, attack=0.3, release=0.6, seed=75), (0, len(track) - s.n_of(2.1)))
    return s.trim_tail(s.reverb(track, t60=1.0, send_db=-13, loop=False, size=1.0))


def eew_forecast_b() -> np.ndarray:
    """Tremor 系の予報: 母音「オ」の声のような完全5度（A5+E6）を 2 回ふくらませる。変調もうなりもない。"""
    track = blank(2.3)
    for k, at in enumerate((0.0, 1.1)):
        d = 0.75
        n = s.n_of(d)
        x = ins.vocal(A5, d, "o", breath=0.06, seed=80 + k) + 0.8 * ins.vocal(E6, d, "o", breath=0.06, seed=85 + k)
        x *= s.adsr(n, 0.09, 1.0, 1.0, 0.32)
        track = s.place(track, x, at)
    return s.trim_tail(s.reverb(track, t60=1.1, send_db=-13, loop=False))


def eew_forecast_c() -> np.ndarray:
    """
    Chirp 系の予報: 柔らかいフィルターのかかったスライド（A5→E6）を 2 回。
    動く音程に残響を深くかけると細かい揺れ（ラフネス）が出るので、残響は他の予報より 4 dB 浅くする。
    """
    track = blank(2.2)
    for k, at in enumerate((0.0, 1.0)):
        d = 0.6
        n = s.n_of(d)
        f = np.concatenate([A5 * (E6 / A5) ** np.linspace(0, 1, s.n_of(0.28)), np.full(n - s.n_of(0.28), E6)])
        osc = s.supersaw(f, n, voices=3, detune_cents=4, seed=90 + k)
        x = s.lowpass(osc, f * 2.6, q=1.0) * s.adsr(n, 0.05, 1.0, 1.0, 0.22)
        x = x / (np.max(np.abs(x)) + 1e-12) + 0.35 * ins.epiano(E6, d, vel=0.5, seed=95 + k) * np.r_[np.zeros(s.n_of(0.28)), np.ones(n - s.n_of(0.28))]
        track = s.place(track, x, at)
    return s.trim_tail(s.reverb(track, t60=1.0, send_db=-17, loop=False))


# ------------------------------------------------------------------ 津波


# 段階ごとの和音: 大津波＝減三和音＋上行グライド（不安定）、津波警報＝短三和音、注意報＝空虚5度（中立）
TSUNAMI_CHORDS = {
    "major": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("D#6")],
    "warning": [s.note_hz("A5"), s.note_hz("C6"), s.note_hz("E6")],
    "advisory": [s.note_hz("A5"), s.note_hz("E6")],
}


def tsunami_swell(grade: str) -> np.ndarray:
    """
    Swell Horn: 波が寄せるように金管の和音がふくらみ、寄せる瞬間に水の「ザーッ」という層が重なる。
    段階は「1 セル内のうねりの数・速さ・和音」で区別する。
    大津波: 0.8 秒×3 回（速い）→ 休符、津波警報: 1.2 秒×2 回、注意報: 2.2 秒×1 回（ループしない）。
    """
    chord = TSUNAMI_CHORDS[grade]
    if grade == "major":
        n_sw, on, gap, rest, glide_c = 3, 0.8, 0.22, 0.9, 80
    elif grade == "warning":
        n_sw, on, gap, rest, glide_c = 2, 1.2, 0.35, 1.2, 0
    else:
        n_sw, on, gap, rest, glide_c = 1, 2.2, 0.0, 0.8, 0
    total = n_sw * on + (n_sw - 1) * gap + rest
    loop = grade != "advisory"
    track = blank(total)
    for i in range(n_sw):
        n = s.n_of(on)
        env = s.swell_env(n, rise=on * (0.55 if loop else 0.45), fall=on * 0.2)
        t = np.arange(n) / SR
        glide = s.cents(glide_c * np.clip(t / (on * 0.8), 0, 1))
        x = ins.brass_section(chord, on, env, seed=100 + 20 * i, glide=glide)
        x = x / (np.max(np.abs(x)) + 1e-12) + 0.1 * ins.wash(on, env, seed=130 + i)
        track = s.place(track, x, i * (on + gap))
    if loop:
        return s.reverb(cell(track, total), t60=1.3, send_db=-12, loop=True, size=1.4, predelay=0.02)
    return s.trim_tail(s.reverb(track, t60=1.3, send_db=-12, loop=False, size=1.4, predelay=0.02))


# 津波警報等のサイレン吹鳴パターン（吹鳴秒, 休止秒）。自治体の案内による（例: 浜松市「サイレンの吹鳴パターン」）
OFFICIAL_RHYTHM = {"major": (3.0, 2.0), "warning": (5.0, 6.0), "advisory": (10.0, 2.0)}


def tsunami_rhythm(grade: str) -> np.ndarray:
    """
    Rhythm: 公的なサイレンの「吹鳴/休止」の長さだけを借り、音色は Sonae の金管和音（サイレンのグライドは使わない）。
    屋外サイレンと同じリズムなので段階を知っている人には直感的だが、1 周期が最長 12 秒と長い。
    """
    on, off = OFFICIAL_RHYTHM[grade]
    n = s.n_of(on)
    env = s.swell_env(n, rise=min(0.6, on * 0.2), fall=min(0.5, on * 0.15), floor=0.1, power=1.2)
    x = ins.brass_section(TSUNAMI_CHORDS[grade], on, env, seed=140)
    x = x / (np.max(np.abs(x)) + 1e-12) + 0.1 * ins.wash(on, env, seed=150)
    track = np.concatenate([x, blank(off)])
    if grade == "advisory":
        return s.trim_tail(s.reverb(track, t60=1.3, send_db=-12, loop=False, size=1.4, predelay=0.02))
    return s.reverb(track, t60=1.3, send_db=-12, loop=True, size=1.4, predelay=0.02)


# ------------------------------------------------------------------ 地震情報・解除


def quake_info(level: int) -> np.ndarray:
    """
    地震情報のチャイム。音数で最大震度の大きさを伝える（1 音: 震度1〜2、2 音: 3〜4、3 音: 5弱以上）。
    マレット（木の打鍵と共鳴管）にエレピを薄く重ねて音色に時間変化を与え、テンポに合わせたエコーで
    「置いて」いく。3 音のときはマレットを硬くし、FM ベルでオクターブ上を重ねる（ただし警報ではない）。
    """
    notes = [D6] if level == 1 else [A5, D6] if level == 2 else [A5, D6, E6]
    step = 0.17
    track = blank(1.4 if level < 3 else 1.7)
    for i, f in enumerate(notes):
        x = ins.mallet(f, 1.3, hardness=0.45 if level < 3 else 0.75, seed=160 + i)
        x = x + 0.3 * ins.epiano(f, 1.3, vel=0.55, seed=165 + i)
        if level == 3:
            x = x + 0.22 * ins.bell(f * 2, 1.3, index=1.6, seed=170 + i)
        if i < len(notes) - 1:
            x = choke(x, step)
        track = s.place(track, x, i * step)
    # 付点8分相当（音の間隔の 2 倍）のエコーを 2 回。最後の音が残響の中で遠ざかる
    track = s.echo(track, step * 2, feedback=0.32, mix=0.22, lp_hz=3_000, repeats=2)
    return s.trim_tail(s.reverb(track, t60=0.8, send_db=-13, loop=False, size=0.9))


def resolve() -> np.ndarray:
    """
    取消・解除: マレットでモチーフを下行（E6→D6）させ、エレピの長三和音（A5・C#6・E6）を
    ゆっくりアルペジオで置いて「閉じる」。薄いパッドとベルの倍音で余韻を長く保つ。
    """
    track = blank(2.8)
    for i, f in enumerate([E6, D6]):
        track = s.place(track, choke(ins.mallet(f, 1.0, hardness=0.35, seed=180 + i), 0.2 if i == 0 else 0.22) * 0.8, i * 0.2)
    for j, (f, a) in enumerate([(A5, 1.0), (CS6, 0.7), (E6, 0.75)]):
        track = s.place(track, ins.epiano(f, 2.2, vel=0.6, seed=190 + j) * a, 0.42 + 0.03 * j)
    track = s.place(track, 0.1 * ins.bell(A5 * 2, 2.0, index=1.2, seed=195), 0.48)
    track = s.place(track, 0.12 * ins.pad([A5, CS6, E6], 2.2, attack=0.35, release=1.0, seed=196), 0.42)
    return s.trim_tail(s.reverb(track, t60=1.6, send_db=-10, loop=False, size=1.3, predelay=0.015))


# ------------------------------------------------------------------ 候補の一覧

# バイブレーション: Android の VibrationEffect.createWaveform(timings, repeat) に渡す値（ms）。
# 音のリズムと同期させる（音が出せない状況でも同じリズムで区別できる）。
CANDIDATES: list[tuple[Candidate, callable]] = [
    (Candidate(
        "eew_warning_a", "eew_warning", "A", "警報A「Pulse Burst」",
        "シンセスタブが加速しながら強さを増して連打し、最後の音がフィルターを開きながら上ずる。「速さ」で緊急度を出す案。",
        ["緊急度に最も効くのは反復速度（Hellier 1993）。IOI を 160→100 ms に詰め、ベロシティも 0.72→1.0 に上げる",
         "打鍵ごとに開いて閉じるフィルターと、アタックだけに乗る非調和な金属成分（Edworthy 1991）",
         "音高はモチーフ（A5/D6/E6）なので、予報・地震情報と同じアプリの音だと学習できる"],
        -11.0, True, [0, 85, 75, 85, 55, 85, 35, 85, 15, 85, 15, 360, 270]), eew_warning_a),
    (Candidate(
        "eew_warning_b", "eew_warning", "B", "警報B「Tremor」",
        "母音「ア」の響きを持つ声のような 2 音が、うなりと 70 Hz の変調で悲鳴に近いざらつきを出す。最も本能に訴える案。",
        ["30〜150 Hz の振幅変調（ラフネス）は悲鳴とアラームに共通し、恐怖に関わる脳部位を強く賦活する（Arnal 2015）",
         "短2度（A#5/B5）のうなり 56 Hz も同じ帯域に入る",
         "母音のフォルマントで「機械のブザー」ではなく「声」に聞こえる。吹鳴ごとに 45 cent 下がる抑揚"],
        -11.0, True, [0, 330, 90, 330, 90, 330, 430]), eew_warning_b),
    (Candidate(
        "eew_warning_c", "eew_warning", "C", "警報C「Chirp Triplet」",
        "560 Hz から駆け上がるスタブを「タ・タ・ターン」で。帯域を掃くので小さなスピーカーでも抜ける案。",
        ["上昇グライドは日常の通知音にほとんど無く、他アプリの音と取り違えにくい",
         "560→1700 Hz を掃くので、端末ごとのスピーカーの共振帯に必ずかかる",
         "3 音目を長くし、頂点でトレモロとフィルターを開いて「次に何かが来る」予期を作る"],
        -11.0, True, [0, 130, 60, 130, 60, 420, 500]), eew_warning_c),
    (Candidate(
        "eew_forecast_a", "eew_forecast", "A", "予報A（Pulse 系）",
        "エレピでモチーフ A5→D6→E6 を 2 回。警報Aと同じ音高の骨格を、柔らかい楽器で。",
        ["FM エレピの打鍵は柔らかいが輪郭がある。空虚5度のパッドを薄く敷いて響きを支える",
         "ループしない（1 回だけ鳴らす）"],
        -15.0, False, [0, 160, 60, 160, 60, 380, 270, 160, 60, 160, 60, 380]), eew_forecast_a),
    (Candidate(
        "eew_forecast_b", "eew_forecast", "B", "予報B（Tremor 系）",
        "母音「オ」の響きの完全5度を 2 回ふくらませる。警報Bの「ざらつき」を抜いた形。",
        ["変調なし・完全5度でラフネスを最小にする", "立ち上がり 90 ms"],
        -15.0, False, [0, 750, 350, 750]), eew_forecast_b),
    (Candidate(
        "eew_forecast_c", "eew_forecast", "C", "予報C（Chirp 系）",
        "柔らかいフィルターのかかった A5→E6 のスライドを 2 回。到達点でエレピが鳴る。",
        ["グライド幅を 5 度に抑え、時間も 2 倍にして切迫感を下げる"],
        -15.0, False, [0, 600, 400, 600]), eew_forecast_c),
    (Candidate(
        "tsunami_swell_major", "tsunami", "A", "津波A「Swell Horn」大津波警報",
        "金管の減三和音が上ずりながら 3 回、速く寄せる。寄せるたびに水の層が重なる。",
        ["寄せる波を連想させる、倍音が開いていくクレッシェンドと水音",
         "段階はうねりの回数・速さ・和音で区別（大津波＝3回・減三和音・上行）"],
        -12.0, True, [0, 800, 220, 800, 220, 800, 900], grade="major"), lambda: tsunami_swell("major")),
    (Candidate(
        "tsunami_swell_warning", "tsunami", "A", "津波A「Swell Horn」津波警報",
        "金管の短三和音が 2 回、ゆっくり寄せる。",
        ["2 回・短三和音"], -13.0, True, [0, 1200, 350, 1200, 1200], grade="warning"), lambda: tsunami_swell("warning")),
    (Candidate(
        "tsunami_swell_advisory", "tsunami", "A", "津波A「Swell Horn」津波注意報",
        "空虚5度が 1 回、長く寄せる。ループしない。",
        ["1 回・空虚5度（中立）・ループなし"], -15.0, False, [0, 2200], grade="advisory"), lambda: tsunami_swell("advisory")),
    (Candidate(
        "tsunami_rhythm_major", "tsunami", "B", "津波B「Rhythm」大津波警報",
        "公的サイレンの吹鳴パターン（3 秒吹鳴・2 秒休止）を Sonae の金管和音で。",
        ["屋外サイレンと同じリズムなので、段階を知っている人には直感的",
         "サイレン特有のうなり上げ（グライド）は使わず、音色は別物にする"],
        -12.0, True, [0, 3000, 2000], grade="major"), lambda: tsunami_rhythm("major")),
    (Candidate(
        "tsunami_rhythm_warning", "tsunami", "B", "津波B「Rhythm」津波警報",
        "5 秒吹鳴・6 秒休止。", ["1 周期 11 秒。休止中に通知を見落とす可能性がある"],
        -13.0, True, [0, 5000, 6000], grade="warning"), lambda: tsunami_rhythm("warning")),
    (Candidate(
        "tsunami_rhythm_advisory", "tsunami", "B", "津波B「Rhythm」津波注意報",
        "10 秒吹鳴・2 秒休止。", ["10 秒の持続音はスマートフォンの通知音としては長い"],
        -15.0, False, [0, 10000], grade="advisory"), lambda: tsunami_rhythm("advisory")),
    (Candidate(
        "quake_info_1", "quake_info", "-", "地震情報（震度1〜2）",
        "1 音のマリンバ。", ["音数で最大震度の大きさを伝える。画面を見なくても重大さが分かる"],
        -18.0, False, [0, 60]), lambda: quake_info(1)),
    (Candidate(
        "quake_info_2", "quake_info", "-", "地震情報（震度3〜4）",
        "2 音（A5→D6）。", ["モチーフの冒頭 2 音"], -18.0, False, [0, 60, 110, 60]), lambda: quake_info(2)),
    (Candidate(
        "quake_info_3", "quake_info", "-", "地震情報（震度5弱以上）",
        "3 音のモチーフ全体。マレットを硬くし、ベルでオクターブ上を重ねる。",
        ["音色を硬くし、オクターブを重ねて存在感を上げる（ただし警報ではない）"],
        -16.0, False, [0, 70, 100, 70, 100, 140]), lambda: quake_info(3)),
    (Candidate(
        "resolve", "resolve", "-", "取消・解除",
        "モチーフを下行させ、エレピの長三和音をアルペジオで置いて閉じる。",
        ["上行（警報・情報）に対して下行で「終わった」ことを示す", "長三和音の協和と長い余韻で緊張を解く"],
        -18.0, False, [0, 60, 140, 60, 220, 300]), resolve),
]


# ------------------------------------------------------------------ 書き出し


def run(cmd):
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def export(cand: Candidate, out: Path, want_wav: bool, want_mp3: bool):
    with tempfile.TemporaryDirectory() as tmp:
        raw = Path(tmp) / "raw.wav"
        wavfile.write(raw, SR, cand.audio.astype(np.float32))
        # bitexact: エンコーダー名・ランダムなストリーム番号を埋め込まず、同じ入力から同じファイルを作る
        meta = ["-fflags", "+bitexact", "-flags:a", "+bitexact",
                "-metadata", f"title=Sonae {cand.title}", "-metadata", "artist=Sonae contributors",
                "-metadata", "copyright=Apache-2.0"]
        run(["ffmpeg", "-y", "-i", raw, "-c:a", "libvorbis", "-q:a", "6", *meta, out / f"{cand.id}.ogg"])
        if want_mp3:
            run(["ffmpeg", "-y", "-i", raw, "-c:a", "libmp3lame", "-q:a", "2", *meta, out / f"{cand.id}.mp3"])
        if want_wav:
            run(["ffmpeg", "-y", "-i", raw, "-c:a", "pcm_s24le", *meta, out / f"{cand.id}.wav"])


# カテゴリごとのマスタリング設定（バスコンプのしきい値・比、サチュレーション、リミッターの上限）
MASTER = {
    "eew_warning": dict(comp=(-14.0, 3.0), drive_db=4.0, max_gr_db=6.0),
    "eew_forecast": dict(comp=(-18.0, 2.0), drive_db=2.0, max_gr_db=6.0),
    # 津波の「うねり」はクレッシェンドそのものが意味を持つので、リミッターで頂点を潰さない
    "tsunami": dict(comp=(-16.0, 2.0), drive_db=3.0, max_gr_db=3.0),
    "quake_info": dict(comp=(-20.0, 1.8), drive_db=1.5, max_gr_db=6.0),
    "resolve": dict(comp=(-20.0, 1.8), drive_db=1.5, max_gr_db=6.0),
}


def build() -> list[Candidate]:
    result = []
    for cand, fn in CANDIDATES:
        raw = fn()
        cand.audio, info = s.master(raw, cand.target_lufs, loop=cand.loop, **MASTER[cand.category])
        cand.stats = info | {"duration_s": round(len(cand.audio) / SR, 3)}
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
