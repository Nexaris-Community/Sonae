"""
Sonae 警報音の楽器（音色）。

どの楽器も「1 本のオシレーター」ではなく、役割の違うレイヤーを重ねて作る:
  トランジェント（最初の 5〜20 ms の輪郭）／ボディ（音程と音色の本体）／
  キャラクター（金属感・息・母音などの質感）／動き（フィルターやピッチの時間変化）
"""

from __future__ import annotations

import numpy as np

import synth as s

SR = s.SR


# =========================================================================== 打撃・スタブ系


def tick(n: int, level: float, lo: float = 2_500, hi: float = 6_500, dur: float = 0.006, seed: int = 0) -> np.ndarray:
    """アタックの「カッ」という輪郭。帯域ノイズの短いバースト。"""
    m = min(n, s.n_of(dur * 4))
    out = np.zeros(n)
    x = s.bandpass(s.noise(m, seed), np.sqrt(lo * hi), q=np.sqrt(lo * hi) / (hi - lo))
    x *= np.exp(-np.arange(m) / (dur * SR))
    out[:m] = x / (np.max(np.abs(x)) + 1e-12) * level
    return out


def stab(f0, dur: float, *, vel: float = 1.0, bright: float = 1.0, metal: float = 0.3, decay: float = 0.12,
         sustain: float = 0.7, release: float = 0.035, pitch=None, detune: float = 11.0, seed: int = 0) -> np.ndarray:
    """
    シンセスタブ。ユニゾンのノコギリ波＋細いパルス波を、打鍵ごとに開いて閉じるレゾナントローパスに通す。
    ベロシティが大きいほどフィルターが開く（強く鳴らすほど明るい＝実楽器と同じ）。
    金属的な FM（比 1.414 = 非調和）をアタックにだけ重ね、緊急度に必要な「濁り」を出す。
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    f = s.arr(f0, n) if pitch is None else s.arr(f0, n) * pitch
    body = s.supersaw(f, n, voices=5, detune_cents=detune, seed=seed) + 0.45 * s.pulse(f, n, width=0.28, phase=0.3)
    cutoff = f * (2.2 + 10.0 * bright * vel * np.exp(-t / 0.06) + 1.5 * bright)
    body = s.lowpass(body, cutoff, q=1.3)
    met = s.fm(f * 2.0, n, ratio=1.414, index=2.8 * np.exp(-t / 0.025), seed=seed + 1) * np.exp(-t / 0.05)
    amp = s.adsr(n, 0.003, decay, sustain, release)
    x = (body / (np.max(np.abs(body)) + 1e-12) + metal * met) * amp
    x += tick(n, 0.35 * vel, seed=seed + 2)
    return s.saturate(x, 5.0, mix=0.5) * vel


def reed(f0, dur: float, *, vel: float = 1.0, scoop_cents: float = 0.0, seed: int = 0) -> np.ndarray:
    """
    リード（木管）風の短いパルス音。矩形に近いパルス波（奇数倍音が中心の「中空」な響き）を、
    打鍵ごとに少し開くローパスと 2 kHz 付近の帯域（リードの共鳴）に通す。
    調和的な FM（比 2）をアタックにだけ重ねて輪郭を付ける。金属的な濁り・うなり・強い歪みは入れない。
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    f = s.arr(f0, n) * s.cents(scoop_cents * np.exp(-t / 0.025))
    # パルス幅も時間とともに 0.42→0.3 へ動かし、倍音の並びそのものを変化させる
    body = s.pulse(f, n, width=0.42 - 0.12 * np.clip(t / 0.08, 0, 1)) + 0.3 * s.supersaw(f, n, voices=3, detune_cents=3, seed=seed)
    body = s.lowpass(body, f * (1.6 + 8.0 * vel * np.exp(-t / 0.03)), q=1.4)
    body = body / (np.max(np.abs(body)) + 1e-12)
    body = body + 0.35 * s.bandpass(body, 2_100, q=1.6)
    edge = s.fm(f, n, ratio=2.0, index=1.6 * np.exp(-t / 0.02), seed=seed + 1) * np.exp(-t / 0.035)
    x = (body + 0.25 * edge) * s.adsr(n, 0.004, 0.05, 0.75, 0.02)
    x += tick(n, 0.18 * vel, lo=1_500, hi=4_500, dur=0.004, seed=seed + 2)
    return s.saturate(x, 2.0, mix=0.3) * vel


def mallet(f0: float, dur: float = 1.2, *, hardness: float = 0.5, tube: float = 0.35, seed: int = 0) -> np.ndarray:
    """
    マリンバ風の物理モデル寄りの打鍵音。
    - 鍵盤の振動モード（1:4:10 に調律。重ねてもうなりが出ない）。各モードを 0.2 Hz だけずらした対で鳴らし、
      ゆっくりした「生きた」揺れを付ける（ラフネス帯域よりはるかに遅い）
    - 共鳴管（基音だけが長く残る）
    - マレットが当たる瞬間の木の「コツ」（ハードネスで明るさが変わる）
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    rng = np.random.default_rng(seed)
    modes = [(1.0, 0.45, 1.0), (4.0, 0.12, 0.35 * (0.4 + hardness)), (10.0, 0.035, 0.12 * hardness)]
    x = np.zeros(n)
    for ratio, tau, amp in modes:
        f = f0 * ratio
        if f > 9_000:
            continue
        for det in (-0.1, 0.1):
            x += 0.5 * amp * np.exp(-t / tau) * np.sin(2 * np.pi * (f + det) * t + rng.uniform(0, 6.28))
    x += tube * np.exp(-t / 0.9) * np.sin(2 * np.pi * f0 * t) * (1 - np.exp(-t / 0.02))
    # マレットの接触時間（硬いほど短い）でアタックを丸める
    contact = 0.0025 - 0.0015 * hardness
    x *= 1 - np.exp(-t / contact)
    knock = s.bandpass(s.noise(n, seed + 5), 1_800 + 1_500 * hardness, q=1.2) * np.exp(-t / 0.008)
    x = x / (np.max(np.abs(x)) + 1e-12) + 0.18 * knock / (np.max(np.abs(knock)) + 1e-12)
    return x * s.fade(n, 0.0005, 0.05)


def bell(f0: float, dur: float = 2.0, *, index: float = 2.2, seed: int = 0) -> np.ndarray:
    """FM ベル（比 3.5 の非調和な倍音が打鍵直後だけ鳴り、すぐ澄んだ音に落ち着く）。"""
    n = s.n_of(dur)
    t = np.arange(n) / SR
    a = s.fm(f0, n, ratio=3.5, index=index * np.exp(-t / 0.18), seed=seed) * np.exp(-t / 0.9)
    b = s.fm(f0 * 2.0, n, ratio=1.0, index=0.6 * np.exp(-t / 0.3), seed=seed + 1) * np.exp(-t / 0.5) * 0.3
    return (a + b) * s.fade(n, 0.001, 0.1)


def epiano(f0: float, dur: float = 1.8, *, vel: float = 0.8, seed: int = 0) -> np.ndarray:
    """
    FM エレクトリックピアノ。比 1:1 の FM（打鍵直後に明るく、だんだん丸くなる）＋
    高い比の「ティン」という金属片の成分。柔らかいが輪郭のある、情報系の音の芯。
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    body = s.fm(f0, n, ratio=1.0, index=(0.4 + 1.6 * vel) * np.exp(-t / 0.35) + 0.25, feedback=0.15, seed=seed)
    tine = s.fm(f0 * 7.0, n, ratio=1.0, index=0.8, seed=seed + 1) * np.exp(-t / 0.012) * 0.12 * vel
    amp = np.exp(-t / 1.1) * (1 - np.exp(-t / 0.002))
    return (body * amp + tine) * s.fade(n, 0.0005, 0.08) * vel


# =========================================================================== 持続系


def brass(f0, dur: float, amp_env: np.ndarray, *, seed: int = 0, scoop_cents: float = -35.0, glide=None) -> np.ndarray:
    """
    シンセブラス 1 声部。
    - 吹き始めにピッチが下からしゃくり上がる（金管奏者の自然な癖）
    - 0.25 秒遅れて深まるビブラート
    - 明るさ（フィルターのカットオフ）が音量に連動し、強く吹くほど倍音が開く
    - 吹き始めの息のノイズ
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    rng = np.random.default_rng(seed)
    vib_depth = 9 * np.clip((t - 0.25) / 0.4, 0, 1)
    pitch = s.cents(scoop_cents * np.exp(-t / 0.05) + vib_depth * np.sin(2 * np.pi * (5.1 + rng.uniform(0, 0.4)) * t))
    f = s.arr(f0, n) * pitch * (1 if glide is None else glide)
    osc = s.supersaw(f, n, voices=3, detune_cents=7, seed=seed) + 0.35 * s.pulse(f, n, width=0.42)
    cutoff = f * (1.2 + 5.5 * amp_env**1.4)
    x = s.lowpass(osc, cutoff, q=0.9)
    breath = s.bandpass(s.noise(n, seed + 3), f * 3, q=2.0) * np.exp(-t / 0.08) * 0.25
    x = x / (np.max(np.abs(x)) + 1e-12) + breath
    return x * amp_env


def brass_section(chord, dur: float, amp_env: np.ndarray, *, seed: int = 0, glide=None, stagger: float = 0.014,
                  formant_db: float = 4.0) -> np.ndarray:
    """複数声部を数 ms ずつずらして吹かせ、アンサンブルの厚みを出す。"""
    n = len(amp_env)
    out = np.zeros(n)
    for i, f in enumerate(chord):
        d = s.n_of(stagger * i)
        env = np.concatenate([np.zeros(d), amp_env[: n - d]])
        g = None if glide is None else glide
        out += brass(f, dur, env, seed=seed + 10 * i, glide=g) * (1.0 if i == len(chord) - 1 else 0.8)
    # 金管のベル（朝顔）が作る 1.5〜2 kHz 付近の共鳴（フォルマント）。エネルギーが 1 つの帯域に集まり、
    # 騒音の中でも抜ける
    out = s.biquad_peak(out, 1_800, formant_db, 1.1)
    return s.saturate(out, 4.0, mix=0.5)


def wash(dur: float, env: np.ndarray, *, lo: float = 700, hi: float = 2_400, seed: int = 0) -> np.ndarray:
    """波が寄せて返す「ザーッ」という層。ピンクノイズのバンドパスを、うねりに合わせて上下させる。"""
    n = s.n_of(dur)
    center = lo * (hi / lo) ** np.clip(env, 0, 1)
    x = s.bandpass(s.pink(n, seed), center, q=1.4)
    x = x / (np.max(np.abs(x)) + 1e-12)
    return x * env


def vocal(f0, dur: float, vowel: str, *, breath: float = 0.12, seed: int = 0) -> np.ndarray:
    """
    母音のフォルマントを持つ、声のような柔らかい持続音（人の声の録音は使わない）。
    ノコギリ波＋息のノイズを、母音のフォルマントに通す。予報の「オ」のような丸い母音に使う。
    """
    n = s.n_of(dur)
    f = s.arr(f0, n)
    src = s.supersaw(f, n, voices=3, detune_cents=9, seed=seed) + breath * s.noise(n, seed + 1)
    x = s.formant(src, vowel, shift=1.25)
    return x / (np.max(np.abs(x)) + 1e-12)


def pad(chord, dur: float, *, attack: float = 0.25, release: float = 0.5, cutoff_mult: float = 3.0, seed: int = 0) -> np.ndarray:
    """
    柔らかいパッド（予報・解除の下敷き）。ゆっくり開くローパスのユニゾン。
    デチューンは ±5 cent に抑え、倍音どうしのうなりが 30 Hz（ラフネス帯域）に入らないようにする。
    """
    n = s.n_of(dur)
    t = np.arange(n) / SR
    out = np.zeros(n)
    for i, f in enumerate(chord):
        osc = s.supersaw(f, n, voices=3, detune_cents=5, seed=seed + i)
        out += s.lowpass(osc, f * (1.2 + cutoff_mult * (1 - np.exp(-t / 0.4))), q=0.7)
    return out / (np.max(np.abs(out)) + 1e-12) * s.adsr(n, attack, 1.0, 1.0, release)
