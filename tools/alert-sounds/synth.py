"""
Sonae 警報音 DSP ライブラリ（決定的・numpy / scipy / numba）

「サイン波を足しただけの音」から脱するため、制作用シンセサイザーと同じ部品を持つ:
- 帯域制限オシレーター（PolyBLEP のノコギリ波・パルス波、デチューンしたユニゾン）
- 時変レゾナントフィルター（TPT 型ステートバリアブルフィルター）
- 2 オペレーター FM（ベル・エレピ・金属的なアタック）
- バス処理: 2 倍オーバーサンプリングのサチュレーション、コンプレッサー、合成インパルス応答のリバーブ
- マスタリング: ラウドネス（ITU-R BS.1770）、真のピーク、先読みリミッター

ループする音は、セルを 3 周つないだ状態で処理して中央の 1 周を切り出す（リバーブの残響・
コンプレッサーの状態が「ループ再生中」と同じになり、継ぎ目が出ない）。
"""

from __future__ import annotations

import numpy as np
from numba import njit
from scipy import signal

SR = 48_000


# =========================================================================== 基本


def n_of(dur: float) -> int:
    return int(round(dur * SR))


def t_axis(dur: float) -> np.ndarray:
    return np.arange(n_of(dur)) / SR


def silence(dur: float) -> np.ndarray:
    return np.zeros(n_of(dur))


def note_hz(name: str) -> float:
    """'A5' や 'F#6' を周波数に変換（A4 = 440 Hz、平均律）。"""
    names = {"C": -9, "D": -7, "E": -5, "F": -4, "G": -2, "A": 0, "B": 2}
    letter, rest = name[0], name[1:]
    shift = 0
    while rest and rest[0] in "#b":
        shift += 1 if rest[0] == "#" else -1
        rest = rest[1:]
    return 440.0 * 2 ** ((names[letter] + shift + (int(rest) - 4) * 12) / 12)


def cents(c) -> np.ndarray | float:
    return 2 ** (np.asarray(c) / 1200)


def place(track: np.ndarray, clip: np.ndarray, at: float) -> np.ndarray:
    """track の at 秒の位置に clip を加算する（必要なら track を延長）。"""
    start = n_of(at)
    end = start + len(clip)
    if end > len(track):
        track = np.concatenate([track, np.zeros(end - len(track))])
    track[start:end] += clip
    return track


def db(x: float) -> float:
    return 20 * np.log10(max(x, 1e-12))


def from_db(d: float) -> float:
    return 10 ** (d / 20)


def arr(x, n: int) -> np.ndarray:
    return np.broadcast_to(np.asarray(x, dtype=float), (n,)).copy()


# =========================================================================== エンベロープ


def adsr(n: int, attack: float, decay: float, sustain: float, release: float) -> np.ndarray:
    """
    アタックはレイズドコサイン、ディケイは時定数 decay の指数カーブ、リリースは末尾 release 秒。
    指数ディケイにすることで、電子音らしい直線的な減衰ではなく、楽器のような自然な減衰になる。
    """
    t = np.arange(n) / SR
    env = sustain + (1 - sustain) * np.exp(-np.maximum(t - attack, 0) / max(decay, 1e-4))
    a = min(n_of(attack), n)
    if a > 0:
        env[:a] *= 0.5 - 0.5 * np.cos(np.pi * np.arange(a) / a)
    r = min(n_of(release), n - a)
    if r > 0:
        env[n - r:] *= 0.5 + 0.5 * np.cos(np.pi * np.arange(r) / r)
    return env


def fade(n: int, attack: float, release: float) -> np.ndarray:
    return adsr(n, attack, 1.0, 1.0, release)


def swell_env(n: int, rise: float, fall: float, floor: float = 0.06, power: float = 1.8) -> np.ndarray:
    """ゆっくりふくらんで最後に引く（津波の「うねり」）。"""
    env = np.ones(n)
    r, f = min(n_of(rise), n), min(n_of(fall), n)
    env[:r] = floor + (1 - floor) * np.linspace(0, 1, r) ** power
    env[n - f:] *= np.linspace(1, 0, f) ** 1.4
    k = min(n_of(0.01), n)
    env[:k] *= np.linspace(0, 1, k)
    return env


# =========================================================================== オシレーター


@njit(cache=True)
def _blep(t, dt):
    if t < dt:
        t /= dt
        return t + t - t * t - 1.0
    if t > 1.0 - dt:
        t = (t - 1.0) / dt
        return t * t + t + t + 1.0
    return 0.0


@njit(cache=True)
def _saw(freq, phase0):
    n = len(freq)
    out = np.empty(n)
    ph = phase0
    for i in range(n):
        dt = freq[i] / SR
        out[i] = 2.0 * ph - 1.0 - _blep(ph, dt)
        ph += dt
        if ph >= 1.0:
            ph -= 1.0
    return out


@njit(cache=True)
def _pulse(freq, width, phase0):
    n = len(freq)
    out = np.empty(n)
    ph = phase0
    for i in range(n):
        dt = freq[i] / SR
        w = width[i]
        p2 = ph + w
        if p2 >= 1.0:
            p2 -= 1.0
        a = 2.0 * ph - 1.0 - _blep(ph, dt)
        b = 2.0 * p2 - 1.0 - _blep(p2, dt)
        out[i] = 0.5 * (a - b)
        ph += dt
        if ph >= 1.0:
            ph -= 1.0
    return out


def saw(f, n: int, phase: float = 0.0) -> np.ndarray:
    return _saw(arr(f, n), phase)


def pulse(f, n: int, width=0.5, phase: float = 0.0) -> np.ndarray:
    return _pulse(arr(f, n), arr(width, n), phase)


def supersaw(f, n: int, voices: int = 5, detune_cents: float = 12.0, seed: int = 0) -> np.ndarray:
    """
    デチューンしたノコギリ波のユニゾン。中央の声部を強く、外側を弱くして、厚みと「揺れ」を出す。
    デチューン幅は数 Hz のうなり（30 Hz 未満＝ラフネス帯域の外）に収める。
    """
    rng = np.random.default_rng(seed)
    f = arr(f, n)
    out = np.zeros(n)
    spread = np.linspace(-1, 1, voices) if voices > 1 else np.zeros(1)
    for s in spread:
        gain = 1.0 - 0.45 * abs(s)
        out += gain * saw(f * cents(s * detune_cents), n, rng.uniform())
    return out / np.sqrt(voices)


@njit(cache=True)
def _fm2(fc, ratio, index, feedback, phase_c, phase_m):
    n = len(fc)
    out = np.empty(n)
    pc = phase_c
    pm = phase_m
    prev = 0.0
    two_pi = 2.0 * np.pi
    for i in range(n):
        m = np.sin(pm + feedback * prev)
        prev = m
        out[i] = np.sin(pc + index[i] * m)
        pc += two_pi * fc[i] / SR
        pm += two_pi * fc[i] * ratio / SR
        if pc > two_pi:
            pc -= two_pi
        if pm > two_pi:
            pm -= two_pi
    return out


def fm(fc, n: int, ratio: float, index, feedback: float = 0.0, seed: int = 0) -> np.ndarray:
    """2 オペレーター FM。index は配列にして時間変化させる（打鍵直後だけ倍音が多い＝楽器らしい）。"""
    rng = np.random.default_rng(seed)
    return _fm2(arr(fc, n), ratio, arr(index, n), feedback, rng.uniform(0, 6.28), rng.uniform(0, 6.28))


def pink(n: int, seed: int = 0) -> np.ndarray:
    rng = np.random.default_rng(seed)
    spec = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    f[0] = f[1]
    x = np.fft.irfft(spec / np.sqrt(f), n)
    return x / (np.std(x) + 1e-12)


def noise(n: int, seed: int = 0) -> np.ndarray:
    return np.random.default_rng(seed).standard_normal(n)


# =========================================================================== フィルター


@njit(cache=True)
def _svf(x, cutoff, q, mode):
    n = len(x)
    y = np.empty(n)
    ic1 = 0.0
    ic2 = 0.0
    k = 1.0 / q
    for i in range(n):
        fc = cutoff[i]
        if fc > 0.45 * SR:
            fc = 0.45 * SR
        if fc < 10.0:
            fc = 10.0
        g = np.tan(np.pi * fc / SR)
        a1 = 1.0 / (1.0 + g * (g + k))
        a2 = g * a1
        a3 = g * a2
        v3 = x[i] - ic2
        v1 = a1 * ic1 + a2 * v3
        v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2.0 * v1 - ic1
        ic2 = 2.0 * v2 - ic2
        if mode == 0:
            y[i] = v2
        elif mode == 1:
            y[i] = k * v1
        else:
            y[i] = x[i] - k * v1 - v2
    return y


def lowpass(x, cutoff, q: float = 0.707) -> np.ndarray:
    """時変カットオフのレゾナントローパス（TPT SVF、Zavalishin）。"""
    return _svf(x, arr(cutoff, len(x)), q, 0)


def bandpass(x, center, q: float = 1.0) -> np.ndarray:
    """ピーク利得 1 に正規化したバンドパス。"""
    return _svf(x, arr(center, len(x)), q, 1)


def highpass(x, cutoff, q: float = 0.707) -> np.ndarray:
    return _svf(x, arr(cutoff, len(x)), q, 2)


def biquad_peak(x: np.ndarray, f0: float, gain_db: float, q: float) -> np.ndarray:
    A = 10 ** (gain_db / 40)
    w0 = 2 * np.pi * f0 / SR
    alpha = np.sin(w0) / (2 * q)
    b = np.array([1 + alpha * A, -2 * np.cos(w0), 1 - alpha * A])
    a = np.array([1 + alpha / A, -2 * np.cos(w0), 1 - alpha / A])
    return signal.lfilter(b / a[0], a / a[0], x)


def shelf(x: np.ndarray, f0: float, gain_db: float, high: bool = True) -> np.ndarray:
    """1 次のシェルフ（高域または低域を gain_db だけ持ち上げる／下げる）。"""
    sos = signal.butter(1, f0, "highpass" if high else "lowpass", fs=SR, output="sos")
    band = signal.sosfilt(sos, x)
    return x + (from_db(gain_db) - 1) * band


# 母音のフォルマント（中心周波数 Hz, 相対利得, 帯域幅 Hz）
VOWELS = {
    "a": [(800, 1.0, 90), (1150, 0.55, 100), (2900, 0.3, 130), (3900, 0.12, 150)],
    "e": [(500, 1.0, 70), (1750, 0.5, 100), (2600, 0.35, 120), (3600, 0.12, 150)],
    "o": [(450, 1.0, 70), (800, 0.6, 80), (2830, 0.15, 120), (3800, 0.08, 150)],
    "u": [(325, 1.0, 50), (700, 0.35, 60), (2530, 0.1, 120), (3500, 0.05, 150)],
}


def formant(x: np.ndarray, vowel: str, shift: float = 1.0) -> np.ndarray:
    """並列バンドパスで母音の共鳴を付ける。shift で声道長を変える（>1 で若い・高い声）。"""
    out = np.zeros_like(x)
    for fc, g, bw in VOWELS[vowel]:
        out += g * bandpass(x, fc * shift, q=fc * shift / bw)
    return out


# =========================================================================== エフェクト


def saturate(x: np.ndarray, drive_db: float = 6.0, mix: float = 1.0, asym: float = 0.0) -> np.ndarray:
    """
    2 倍オーバーサンプリングの tanh サチュレーション。倍音を足して音を「密」にし、
    ピークを丸めて同じ音量でも大きく聞こえるようにする。asym で偶数次倍音を足す（真空管風）。
    """
    peak = np.max(np.abs(x)) + 1e-12
    up = signal.resample_poly(x / peak, 2, 1)
    g = from_db(drive_db)
    y = np.tanh(g * (up + asym)) - np.tanh(g * asym)
    y /= np.tanh(g)
    y = signal.resample_poly(y, 1, 2)[: len(x)] * peak
    return (1 - mix) * x + mix * y


@njit(cache=True)
def _compress(x, thr_db, ratio, att, rel, knee_db):
    n = len(x)
    out = np.empty(n)
    a = np.exp(-1.0 / (att * SR))
    r = np.exp(-1.0 / (rel * SR))
    env = 0.0
    for i in range(n):
        lvl = abs(x[i])
        if lvl > env:
            env = a * env + (1.0 - a) * lvl
        else:
            env = r * env + (1.0 - r) * lvl
        ldb = 20.0 * np.log10(env + 1e-9)
        over = ldb - thr_db
        if over <= -knee_db / 2:
            gr = 0.0
        elif over >= knee_db / 2:
            gr = over * (1.0 - 1.0 / ratio)
        else:
            z = over + knee_db / 2
            gr = (1.0 - 1.0 / ratio) * z * z / (2.0 * knee_db)
        out[i] = x[i] * 10.0 ** (-gr / 20.0)
    return out


def compress(x, thr_db: float = -18.0, ratio: float = 2.5, attack: float = 0.008, release: float = 0.12, knee_db: float = 6.0):
    """バスコンプレッサー（ピーク検出、ソフトニー）。レイヤーを 1 つの音に「接着」する。"""
    peak = np.max(np.abs(x)) + 1e-12
    return _compress(x / peak, thr_db, ratio, attack, release, knee_db) * peak


def reverb_ir(t60: float, predelay: float = 0.01, damping_hz: float = 4500.0, size: float = 1.0, seed: int = 7) -> np.ndarray:
    """
    合成インパルス応答: 初期反射（離散タップ）＋拡散した残響（高域ほど早く減衰）。
    既存の IR 素材を使わず、部屋の大きさ・残響時間・高域の吸音をパラメータで決める。
    """
    rng = np.random.default_rng(seed)
    n = n_of(predelay + t60 * 1.15)
    t = np.arange(n) / SR
    ir = np.zeros(n)
    # 初期反射: 部屋の大きさに比例した 10 本のタップ
    taps = np.sort(rng.uniform(0.004, 0.035, 10)) * size + predelay
    for k, tt in enumerate(taps):
        ir[n_of(tt)] += (0.7 ** k) * rng.choice([-1.0, 1.0])
    # 後期残響: 低域と高域で残響時間を変える
    nz = rng.standard_normal(n)
    sos = signal.butter(2, damping_hz, "lowpass", fs=SR, output="sos")
    lo = signal.sosfilt(sos, nz)
    hi = nz - lo
    tail = lo * np.exp(-6.91 * t / t60) + hi * np.exp(-6.91 * t / (t60 * 0.4))
    tail *= 1 - np.exp(-np.maximum(t - predelay, 0) / (0.015 * size))
    tail[t < predelay] = 0
    ir += tail * 0.12
    return ir / np.sqrt(np.sum(ir**2))


def reverb(x: np.ndarray, t60: float, send_db: float, *, loop: bool, predelay: float = 0.01, damping_hz: float = 4500.0, size: float = 1.0) -> np.ndarray:
    """
    リバーブを混ぜる。send_db は「残響の実効値が原音の実効値より何 dB 小さいか」。
    警報は −18 dB 前後（明瞭さ優先、わずかな空間だけ）、情報・解除は −10〜−13 dB（余韻で柔らかく）。残響には 450 Hz 以下・8 kHz 以上をかけない（濁りと耳障りを避ける）。
    loop=True のときは円状畳み込みで、セル末尾の残響をセル先頭に回り込ませる（ループの継ぎ目を消す）。
    loop=False のときは残響のぶん長さを延ばす。
    """
    ir = reverb_ir(t60, predelay, damping_hz, size)
    if loop:
        n = len(x)
        folded = np.zeros(n)
        for k in range(0, len(ir), n):
            chunk = ir[k:k + n]
            folded[: len(chunk)] += chunk
        w = np.fft.irfft(np.fft.rfft(x) * np.fft.rfft(folded), n)
    else:
        w = signal.fftconvolve(x, ir)
        x = np.concatenate([x, np.zeros(len(w) - len(x))])
    sos = signal.butter(2, [450, 8000], "bandpass", fs=SR, output="sos")
    w = signal.sosfiltfilt(sos, np.tile(w, 3))[len(w): 2 * len(w)] if loop else signal.sosfilt(sos, w)
    dry_rms = np.sqrt(np.mean(x**2)) + 1e-12
    w *= dry_rms / (np.sqrt(np.mean(w**2)) + 1e-12) * from_db(send_db)
    return x + w


def echo(x: np.ndarray, time: float, feedback: float = 0.3, mix: float = 0.2, lp_hz: float = 3_500, repeats: int = 4) -> np.ndarray:
    """
    テンポに合わせたエコー（ディレイ）。繰り返すたびに高域を削り、遠ざかるように聞かせる。
    長さを延ばして返す。
    """
    d = n_of(time)
    out = np.concatenate([x, np.zeros(d * repeats)])
    tap = x.copy()
    sos = signal.butter(1, lp_hz, "lowpass", fs=SR, output="sos")
    for k in range(1, repeats + 1):
        tap = signal.sosfilt(sos, tap) * feedback
        out[k * d: k * d + len(tap)] += mix / feedback * tap if k == 1 else tap * mix / feedback
    return out


def trim_tail(x: np.ndarray, floor_db: float = -60.0, pad: float = 0.05) -> np.ndarray:
    """末尾の聞こえない残響を切る（ピークから floor_db 未満）。"""
    thr = np.max(np.abs(x)) * from_db(floor_db)
    idx = np.flatnonzero(np.abs(x) > thr)
    end = min(len(x), (idx[-1] if len(idx) else 0) + n_of(pad))
    y = x[:end].copy()
    k = min(n_of(pad), len(y))
    y[len(y) - k:] *= np.linspace(1, 0, k) ** 2
    return y


# =========================================================================== マスタリング


def true_peak(x: np.ndarray) -> float:
    """4 倍オーバーサンプリングによる真のピーク（ITU-R BS.1770 の考え方）。"""
    return float(np.max(np.abs(signal.resample_poly(x, 4, 1))))


@njit(cache=True)
def _smooth_gain(h, k):
    r = np.empty_like(h)
    acc = 1.0
    for i in range(len(h)):
        v = h[i]
        acc = v if v < acc else acc + (1.0 - acc) * k
        r[i] = acc
    return r


def limit(x: np.ndarray, ceiling_db: float = -1.0, lookahead_ms: float = 3.0, release_ms: float = 80.0) -> np.ndarray:
    """先読み型のピークリミッター（オフライン処理なので遅延なし）。"""
    from scipy.ndimage import minimum_filter1d

    ceiling = from_db(ceiling_db)
    os_ = np.abs(signal.resample_poly(x, 4, 1))
    peak = os_[: len(x) * 4].reshape(-1, 4).max(axis=1)
    g_req = np.minimum(1.0, ceiling / np.maximum(peak, 1e-12))
    look = max(1, int(lookahead_ms * SR / 1000))
    h = minimum_filter1d(g_req, size=look + 1, origin=-(look // 2), mode="nearest")
    r = _smooth_gain(h, 1 - np.exp(-1 / (release_ms * SR / 1000)))
    g = np.convolve(r, np.ones(look) / look, mode="full")[: len(r)]
    return x * np.minimum(g, h)


def master(x: np.ndarray, target_lufs: float, *, loop: bool, ceiling_db: float = -1.0, max_gr_db: float = 6.0,
           comp=(-16.0, 2.0), drive_db: float = 3.0, presence_db: float = 1.5) -> tuple[np.ndarray, dict]:
    """
    マスタリングチェーン: ローカット（端末が再生できない 280 Hz 未満）→ プレゼンス（2.5 kHz）→
    バスコンプ → サチュレーション → ラウドネス合わせ（二分法）→ 真のピーク・リミッター。
    ループする音は 3 周つないで処理し、中央の 1 周を使う。
    """
    import pyloudnorm as pyln

    meter = pyln.Meter(SR)
    n = len(x)
    y = np.tile(x, 3) if loop else x.copy()
    y = signal.sosfiltfilt(signal.butter(2, 280, "highpass", fs=SR, output="sos"), y)
    y = biquad_peak(y, 2500, presence_db, 0.8)
    y = compress(y, comp[0], comp[1], attack=0.006, release=0.15)
    y = saturate(y, drive_db, mix=0.6)
    y = y / (np.max(np.abs(y)) + 1e-12) * 0.5

    def cut(z):
        return z[n: 2 * n] if loop else z

    base = target_lufs - meter.integrated_loudness(cut(y))
    hi_cap = ceiling_db + max_gr_db - db(true_peak(cut(y)))
    lo, hi = base - 6.0, min(base + 12.0, hi_cap)

    def render(g):
        return cut(limit(y * from_db(g), ceiling_db))

    out = render(hi)
    if meter.integrated_loudness(out) > target_lufs:
        for _ in range(16):
            mid = (lo + hi) / 2
            if meter.integrated_loudness(render(mid)) > target_lufs:
                hi = mid
            else:
                lo = mid
        out = render((lo + hi) / 2)
    tp = true_peak(out)
    if tp > from_db(ceiling_db):
        out *= from_db(ceiling_db) / tp
    if loop:
        # 最初の再生開始時のクリック防止（ループ中は 1.5 ms だけ、残響の尾がわずかに沈むだけで聞こえない）
        k = n_of(0.0015)
        out[:k] *= np.linspace(0, 1, k)
    else:
        out *= fade(len(out), 0.001, 0.03)
    info = {
        "lufs": round(float(meter.integrated_loudness(out)), 2),
        "true_peak_dbtp": round(db(true_peak(out)), 2),
        "target_lufs": target_lufs,
    }
    return out, info
