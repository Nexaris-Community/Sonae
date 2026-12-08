"""
Sonae 警報音 合成ライブラリ（決定的・依存は numpy / scipy のみ）

設計上の共通制約（詳細は docs/alert-sounds/README.md）
- 48 kHz / mono。スマートフォンのスピーカーは 500 Hz 未満をほとんど再生できないため、
  基本周波数は 520〜1600 Hz、倍音は 5 kHz 程度までに置く（加齢性難聴で落ちる 4 kHz 超に頼らない）。
- 1 音に 4 つ以上の倍音成分を持たせ、周囲の騒音に一部の帯域がマスクされても聞き取れるようにする
  （Patterson の聴覚警報ガイドライン）。
- 立ち上がり・立ち下がりにはレイズドコサインのランプを付け、驚愕反応やクリックノイズを避ける。
"""

from __future__ import annotations

import numpy as np
from scipy import signal
from scipy.ndimage import minimum_filter1d

SR = 48_000


# --------------------------------------------------------------------------- 基本


def t_axis(dur: float) -> np.ndarray:
    return np.arange(int(round(dur * SR))) / SR


def silence(dur: float) -> np.ndarray:
    return np.zeros(int(round(dur * SR)))


def note_hz(name: str) -> float:
    """'A5' や 'F#6' を周波数に変換（A4 = 440 Hz、平均律）。"""
    names = {"C": -9, "D": -7, "E": -5, "F": -4, "G": -2, "A": 0, "B": 2}
    letter, rest = name[0], name[1:]
    shift = 0
    while rest and rest[0] in "#b":
        shift += 1 if rest[0] == "#" else -1
        rest = rest[1:]
    octave = int(rest)
    semis = names[letter] + shift + (octave - 4) * 12
    return 440.0 * 2 ** (semis / 12)


def envelope(n: int, attack: float, release: float, curve: str = "cos") -> np.ndarray:
    """持続部 1.0 のエンベロープ。attack/release は秒。"""
    env = np.ones(n)
    a = min(int(attack * SR), n // 2)
    r = min(int(release * SR), n - a)
    if a > 0:
        ramp = np.linspace(0, 1, a, endpoint=False)
        env[:a] = 0.5 - 0.5 * np.cos(np.pi * ramp) if curve == "cos" else ramp
    if r > 0:
        ramp = np.linspace(1, 0, r)
        env[n - r:] = 0.5 - 0.5 * np.cos(np.pi * ramp) if curve == "cos" else ramp
    return env


def place(track: np.ndarray, clip: np.ndarray, at: float) -> np.ndarray:
    """track の at 秒の位置に clip を加算する（必要なら track を延長）。"""
    start = int(round(at * SR))
    end = start + len(clip)
    if end > len(track):
        track = np.concatenate([track, np.zeros(end - len(track))])
    track[start:end] += clip
    return track


def db(x: float) -> float:
    return 20 * np.log10(max(x, 1e-12))


def from_db(d: float) -> float:
    return 10 ** (d / 20)


# --------------------------------------------------------------------------- 音源


def schroeder_phases(amps) -> np.ndarray:
    """
    Schroeder (1970) の位相。倍音の振幅比を保ったまま波形のピーク（クレストファクター）を下げる。
    同じピーク上限でより大きなラウドネスが得られ、リミッターで音を潰さずに済む。
    """
    p = np.asarray(amps, dtype=float) ** 2
    p = p / p.sum()
    k = np.arange(1, len(p) + 1)
    return np.array([-2 * np.pi * np.sum((kk - k[:kk - 1]) * p[:kk - 1]) for kk in k])


def complex_tone(
    f0,
    dur: float,
    n_partials: int = 6,
    rolloff: float = 1.0,
    jitter: float = 0.0,
    seed: int = 0,
    odd_boost: float = 0.0,
    max_hz: float = 6_500,
) -> np.ndarray:
    """
    倍音を加算した複合音。f0 は定数または周波数軌跡（配列）。
    jitter > 0 で倍音周波数を不規則にずらす（Edworthy 1991: 不規則な倍音は緊急度を上げる）。
    """
    n = int(round(dur * SR))
    f0 = np.broadcast_to(np.asarray(f0, dtype=float), (n,)).copy()
    rng = np.random.default_rng(seed)
    parts = []
    for k in range(1, n_partials + 1):
        ratio = k * (1 + (rng.uniform(-jitter, jitter) if k > 1 else 0.0))
        if f0.max() * ratio > max_hz:
            break
        parts.append((ratio, k ** -rolloff * (1 + odd_boost if k % 2 == 1 else 1.0)))
    phases = schroeder_phases([a for _, a in parts])
    out = np.zeros(n)
    for (ratio, amp), ph in zip(parts, phases):
        out += amp * np.sin(2 * np.pi * np.cumsum(f0 * ratio) / SR + ph)
    return out / np.max(np.abs(out) + 1e-12)


def modal(f0: float, dur: float, ratios, decays, amps, seed: int = 0) -> np.ndarray:
    """打撃系（ベル・鍵盤）の減衰モード合成。decays は各モードの減衰時定数（秒）。"""
    t = t_axis(dur)
    rng = np.random.default_rng(seed)
    out = np.zeros_like(t)
    for r, d, a in zip(ratios, decays, amps):
        f = f0 * r
        if f > 9_000:
            continue
        out += a * np.exp(-t / d) * np.sin(2 * np.pi * f * t + rng.uniform(0, 2 * np.pi))
    # 打鍵の瞬間のクリックを避ける 2 ms のランプ
    out *= envelope(len(t), 0.002, 0.01)
    return out / np.max(np.abs(out) + 1e-12)


# 鉄琴・グロッケン系（自由端の棒の振動モード比）
BAR_RATIOS = [1.0, 2.756, 5.404, 8.933]
# マリンバ系（下面を削って倍音を 4 倍・10 倍に調律した棒）。
# 調律を整数比にしておくと、和音やオクターブを重ねたときにうなり（ラフネス）が出ない。
MARIMBA_RATIOS = [1.0, 4.0, 10.0]


def brass(f0, dur: float, brightness_env: np.ndarray | None = None, n_partials: int = 10, seed: int = 0, rolloff: float = 0.9) -> np.ndarray:
    """
    金管風の音。倍音豊富なパルス列を、音量に連動して開くローパスで整形する
    （金管は強く吹くほど高次倍音が増える）。brightness_env は 0..1。
    """
    n = int(round(dur * SR))
    f0 = np.broadcast_to(np.asarray(f0, dtype=float), (n,)).copy()
    if brightness_env is None:
        brightness_env = np.ones(n)
    ks = [k for k in range(1, n_partials + 1) if f0.max() * k <= 7_000]
    # seed は声部ごとの時間ずらし（波形の形＝クレストファクターは保つ）
    phases = schroeder_phases([k ** -rolloff for k in ks]) + np.array(ks) * seed * 0.7
    out = np.zeros(n)
    for k, ph in zip(ks, phases):
        # 明るさに応じて高次倍音の重みを変える（簡易な動的ローパス）
        cutoff_k = 2.0 + 5.0 * brightness_env
        weight = 1.0 / (1.0 + np.exp((k - cutoff_k) * 1.6))
        out += weight * k ** -rolloff * np.sin(2 * np.pi * np.cumsum(f0 * k) / SR + ph)
    return out / np.max(np.abs(out) + 1e-12)


def noise_burst(dur: float, lo: float, hi: float, seed: int = 0) -> np.ndarray:
    """アタックの輪郭を付ける帯域ノイズ。"""
    rng = np.random.default_rng(seed)
    x = rng.standard_normal(int(round(dur * SR)))
    sos = signal.butter(4, [lo, hi], btype="bandpass", fs=SR, output="sos")
    x = signal.sosfilt(sos, x)
    x *= np.exp(-np.linspace(0, 6, len(x)))
    return x / np.max(np.abs(x) + 1e-12)


def glide(f_from: float, f_to: float, dur: float, shape: str = "exp") -> np.ndarray:
    n = int(round(dur * SR))
    if shape == "exp":
        return f_from * (f_to / f_from) ** np.linspace(0, 1, n)
    return np.linspace(f_from, f_to, n)


def vibrato(f: np.ndarray | float, dur: float, rate: float, cents: float) -> np.ndarray:
    t = t_axis(dur)
    return np.asarray(f) * 2 ** (cents / 1200 * np.sin(2 * np.pi * rate * t))


def amplitude_mod(x: np.ndarray, rate: float, depth: float) -> np.ndarray:
    """
    振幅変調。30〜150 Hz の変調は「ラフネス（粗さ）」として知覚され、
    悲鳴やアラームに共通する聴覚上の特徴（Arnal et al., 2015, Current Biology）。
    """
    t = np.arange(len(x)) / SR
    return x * (1 - depth * (0.5 - 0.5 * np.cos(2 * np.pi * rate * t)))


# --------------------------------------------------------------------------- マスタリング


def highpass(x: np.ndarray, hz: float = 280.0, order: int = 2) -> np.ndarray:
    sos = signal.butter(order, hz, btype="highpass", fs=SR, output="sos")
    return signal.sosfiltfilt(sos, x)


def true_peak(x: np.ndarray) -> float:
    """4 倍オーバーサンプリングによる真のピーク（ITU-R BS.1770 の考え方）。"""
    return float(np.max(np.abs(signal.resample_poly(x, 4, 1))))


def limit(x: np.ndarray, ceiling_db: float = -1.0, lookahead_ms: float = 3.0, release_ms: float = 80.0) -> np.ndarray:
    """先読み型のピークリミッター（オフライン処理なので遅延なし）。"""
    ceiling = from_db(ceiling_db)
    os_ = np.abs(signal.resample_poly(x, 4, 1))
    peak = os_[: len(x) * 4].reshape(-1, 4).max(axis=1)
    g_req = np.minimum(1.0, ceiling / np.maximum(peak, 1e-12))
    look = max(1, int(lookahead_ms * SR / 1000))
    # 未来 look サンプルの最小値（ピークの手前からゲインを下げ始める）
    h = minimum_filter1d(g_req, size=look + 1, origin=-(look // 2), mode="nearest")
    k = 1 - np.exp(-1 / (release_ms * SR / 1000))
    r = np.empty_like(h)
    acc = 1.0
    for i, v in enumerate(h):
        acc = min(v, acc + (1 - acc) * k)
        r[i] = acc
    kernel = np.ones(look) / look
    g = np.convolve(r, kernel, mode="full")[: len(r)]
    g = np.minimum(g, h)
    return x * g


def master(x: np.ndarray, target_lufs: float, ceiling_db: float = -1.0, max_gr_db: float = 6.0) -> tuple[np.ndarray, dict]:
    """
    ラウドネスを目標値に合わせ、真のピークを ceiling_db 以下に抑える。
    リミッターの最大ゲインリダクションを max_gr_db に制限し、パルスのアタックを潰しすぎない。
    """
    import pyloudnorm as pyln

    meter = pyln.Meter(SR)
    x = highpass(x)
    x = x / (np.max(np.abs(x)) + 1e-12) * 0.5
    # リミッターを通した後のラウドネスがゲインに対して単調増加することを使い、二分法でゲインを決める。
    # ゲインの上限は「リミッター前の真のピークが ceiling + max_gr_db」になる値。
    base = target_lufs - meter.integrated_loudness(x)
    hi_cap = ceiling_db + max_gr_db - db(true_peak(x))
    lo, hi = base - 6.0, min(base + 12.0, hi_cap)

    def render(g):
        return limit(x * from_db(g), ceiling_db)

    y = render(hi)
    if meter.integrated_loudness(y) > target_lufs:
        for _ in range(18):
            mid = (lo + hi) / 2
            if meter.integrated_loudness(render(mid)) > target_lufs:
                hi = mid
            else:
                lo = mid
        y = render((lo + hi) / 2)
    # 念のためのセーフティ（リミッターで取り切れない微小なオーバー）
    tp = true_peak(y)
    if tp > from_db(ceiling_db):
        y *= from_db(ceiling_db) / tp
    # 書き出し時の先頭・末尾クリック防止
    y *= envelope(len(y), 0.001, 0.02)
    info = {
        "lufs": round(float(meter.integrated_loudness(y)), 2),
        "true_peak_dbtp": round(db(true_peak(y)), 2),
        "target_lufs": target_lufs,
    }
    return y, info
