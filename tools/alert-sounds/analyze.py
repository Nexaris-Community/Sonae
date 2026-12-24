"""
警報音の候補を客観指標で比較する。

    python tools/alert-sounds/analyze.py <候補ディレクトリ> [--plots <PNG出力先>]

指標
- LUFS / 真のピーク / クレストファクター（ピーク − RMS）
- スペクトル重心、500〜4000 Hz（会話帯域＝スマートフォンのスピーカーと高齢者の聴力で残る帯域）のエネルギー比、
  400 Hz 未満のエネルギー比（スピーカーで再生されない無駄な成分）
- スマートフォンのスピーカー模擬（2 次 HPF 600 Hz ＋ 8 kHz LPF ＋ 1.5 kHz 付近の共振）を通したときのラウドネス変化（負なら小さく聞こえる）
- ラフネス指標: 30〜150 Hz の振幅変調の深さ（%、Arnal et al. 2015 の「ラフネス帯域」）
- 騒音下の検出性: 交通騒音を模した低域寄りのノイズを「同じラウドネス（SNR 0 LU）」で重ね、
  1/3 オクターブ帯（400〜6300 Hz）ごとの信号対雑音比を求める（Cooke 2006 の「グリンプス」の考え方）。
  音が鳴っている各瞬間で最も抜ける帯域の SNR の中央値と、同時に 10 dB 以上抜けている帯域数の中央値
  （多いほど一部の帯域が騒音や難聴でマスクされても残る）
- 音色の動き（スペクトルフラックス）: 鳴っている間にスペクトルがフレームごと（10.7 ms）にどれだけ変わるか（%）。
  サイン波を足しただけの静的な音はほぼ 0、フィルターの開閉・ピッチの揺れ・FM の変化があると大きくなる
- 響きの密度（スペクトル平坦度）: 500〜5000 Hz のスペクトルがどれだけ詰まっているか（%）。
  孤立した倍音だけの音は低く、ユニゾン・息・残響などのレイヤーがあると高くなる
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import pyloudnorm as pyln
from scipy import signal
from scipy.io import wavfile

SR = 48_000


def load(path: Path) -> np.ndarray:
    sr, x = wavfile.read(path)
    assert sr == SR, path
    if x.dtype == np.int32:
        x = x / 2**31
    elif x.dtype == np.int16:
        x = x / 2**15
    return x.astype(np.float64)


def oversampled(x: np.ndarray) -> np.ndarray:
    """真のピーク（サンプル間ピーク）を見るための 4 倍オーバーサンプリング。"""
    return signal.resample_poly(x, 4, 1)


def phone_speaker(x: np.ndarray) -> np.ndarray:
    """典型的なスマートフォン内蔵スピーカーの周波数特性を粗く模擬する。"""
    hp = signal.butter(2, 600, "highpass", fs=SR, output="sos")
    hp2 = signal.butter(2, 380, "highpass", fs=SR, output="sos")
    lp = signal.butter(2, 8_000, "lowpass", fs=SR, output="sos")
    y = signal.sosfilt(lp, signal.sosfilt(hp2, signal.sosfilt(hp, x)))
    # 1.5 kHz 付近の小型スピーカーの共振（+4 dB, Q=1.2）
    b, a = peaking(1_500, 4.0, 1.2)
    return signal.lfilter(b, a, y)


def peaking(f0, gain_db, q):
    A = 10 ** (gain_db / 40)
    w0 = 2 * np.pi * f0 / SR
    alpha = np.sin(w0) / (2 * q)
    b = [1 + alpha * A, -2 * np.cos(w0), 1 - alpha * A]
    a = [1 + alpha / A, -2 * np.cos(w0), 1 - alpha / A]
    return np.array(b) / a[0], np.array(a) / a[0]


def band_share(x, lo, hi):
    f, p = signal.welch(x, SR, nperseg=4096)
    return float(p[(f >= lo) & (f < hi)].sum() / p.sum())


def centroid(x):
    f, p = signal.welch(x, SR, nperseg=4096)
    return float((f * p).sum() / p.sum())


def envelope(x, cutoff=300.0):
    """全波整流＋ローパスによる振幅包絡（2 kHz にデシメート）。"""
    sos = signal.butter(4, cutoff, "lowpass", fs=SR, output="sos")
    env = signal.sosfiltfilt(sos, np.abs(x))
    return np.maximum(env[::24], 0), SR / 24


def roughness_index(x):
    """
    ラフネス帯域（30〜150 Hz）の振幅変調の深さ（%）。
    包絡を「ゆっくりした包絡（20 Hz 以下）」で割って正規化し、30〜150 Hz 成分の実効値を変調度に換算する。
    打鍵音の減衰やオンセットのような遅い変化は数えず、うなり・トレモロだけを拾う。
    """
    env, esr = envelope(x)
    slow = signal.sosfiltfilt(signal.butter(2, 20, "lowpass", fs=esr, output="sos"), env)
    fast = signal.sosfiltfilt(signal.butter(4, [30, 150], "bandpass", fs=esr, output="sos"), env)
    # 音の本体（ピークから −12 dB 以内）だけを見る。リバーブの尾は雑音に近く、包絡がランダムに揺れるため除外する
    active = slow > slow.max() * 0.25
    # オンセット直後 30 ms は立ち上がりの過渡成分なので除外する
    starts = np.flatnonzero(active[1:] & ~active[:-1]) + 1
    for st in starts:
        active[st:st + int(0.03 * esr)] = False
    if active.sum() < 100:
        return 0.0
    ratio = fast[active] / slow[active]
    return float(np.sqrt(2) * np.sqrt(np.mean(ratio**2)))


def traffic_noise(n, seed=7):
    """ピンクノイズを 1 kHz 以下でさらに持ち上げた、道路・車内騒音に近いスペクトルのノイズ。"""
    rng = np.random.default_rng(seed)
    spec = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    f[0] = f[1]
    shape = 1 / np.sqrt(f) * np.where(f < 1_000, np.sqrt(1_000 / f), 1.0)
    return np.fft.irfft(spec * shape, n)


THIRD_OCTAVES = [400 * 2 ** (i / 3) for i in range(13)]  # 400 Hz〜6.3 kHz


def masking(x):
    meter = pyln.Meter(SR)
    nz = traffic_noise(len(x))
    nz *= 10 ** ((meter.integrated_loudness(x) - meter.integrated_loudness(nz)) / 20)
    f, t, S = signal.stft(x, SR, nperseg=4096)
    _, _, N = signal.stft(nz, SR, nperseg=4096)
    S, N = np.abs(S) ** 2, np.abs(N) ** 2
    frame_e = S.sum(0)
    active = frame_e > frame_e.max() * 0.01
    snr = []
    for fc in THIRD_OCTAVES:
        band = (f >= fc / 2 ** (1 / 6)) & (f < fc * 2 ** (1 / 6))
        snr.append(10 * np.log10(S[band][:, active].sum(0) / N[band][:, active].sum(0)))
    snr = np.array(snr)  # (帯域, フレーム)
    return int(np.median((snr >= 10).sum(0))), round(float(np.median(snr.max(0))), 1)


def texture(x):
    f, t, Z = signal.stft(x, SR, nperseg=1024, noverlap=512)
    mag = np.abs(Z)
    energy = (mag**2).sum(0)
    active = energy > energy.max() * 0.01
    diff = np.sqrt(((mag[:, 1:] - mag[:, :-1]) ** 2).sum(0)) / np.sqrt(energy[1:] + 1e-12)
    flux = float(np.median(diff[active[1:] & active[:-1]])) * 100
    band = (f >= 500) & (f < 5_000)
    p = mag[band][:, active] ** 2 + 1e-12
    flat = np.exp(np.mean(np.log(p), axis=0)) / np.mean(p, axis=0)
    return round(flux, 1), round(float(np.median(flat)) * 100, 2)


def analyze(x):
    meter = pyln.Meter(SR)
    lufs = meter.integrated_loudness(x)
    tp = np.max(np.abs(oversampled(x)))
    active = x[np.abs(x) > 1e-4]
    rms = np.sqrt(np.mean(active**2)) if len(active) else 1e-9
    ph = phone_speaker(x)
    dur = len(x) / SR
    robust_bands, best_snr = masking(x)
    flux, flat = texture(x)
    return {
        "duration_s": round(dur, 2),
        "lufs": round(lufs, 1),
        "true_peak_dbtp": round(20 * np.log10(tp), 1),
        "crest_db": round(20 * np.log10(tp / rms), 1),
        "centroid_hz": round(centroid(x)),
        "speech_band_pct": round(100 * band_share(x, 500, 4_000), 1),
        "below_400_pct": round(100 * band_share(x, 20, 400), 2),
        "phone_delta_lu": round(meter.integrated_loudness(ph) - lufs, 1),
        "roughness_pct": round(100 * roughness_index(x), 1),
        "glimpse_bands": robust_bands,
        "glimpse_snr_db": best_snr,
        "flux_pct": flux,
        "density_pct": flat,
    }


def plot(x, title, path: Path, loops: int):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    plt.rcParams["font.family"] = ["IPAGothic", "DejaVu Sans"]
    y = np.tile(x, loops)
    t = np.arange(len(y)) / SR
    fig, (ax1, ax2) = plt.subplots(2, 1, figsize=(9, 4.2), sharex=True, gridspec_kw={"height_ratios": [1, 2.4]})
    ax1.plot(t, y, lw=0.4, color="#37474f")
    ax1.set_ylim(-1, 1)
    ax1.set_yticks([])
    ax1.set_title(title, loc="left", fontsize=11)
    f, tt, S = signal.spectrogram(y, SR, nperseg=2048, noverlap=1792, window="hann")
    S = 10 * np.log10(S + 1e-12)
    ax2.pcolormesh(tt, f, S, vmin=S.max() - 70, vmax=S.max(), cmap="magma", shading="auto")
    ax2.set_ylim(0, 8_000)
    ax2.axhline(500, color="#80deea", lw=0.6, ls="--")
    ax2.axhline(4_000, color="#80deea", lw=0.6, ls="--")
    ax2.set_ylabel("Hz")
    ax2.set_xlabel("秒" + (f"（{loops} 回ループ）" if loops > 1 else ""))
    fig.tight_layout()
    fig.savefig(path, dpi=110)
    plt.close(fig)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("--plots")
    args = ap.parse_args()
    d = Path(args.dir)
    manifest = json.loads((d / "manifest.json").read_text())
    rows = []
    for m in manifest:
        x = load(d / f"{m['id']}.wav")
        r = analyze(x)
        rows.append({"id": m["id"], **r})
        if args.plots:
            out = Path(args.plots)
            out.mkdir(parents=True, exist_ok=True)
            plot(x, m["title"], out / f"{m['id']}.png", 1)
    keys = list(rows[0].keys())
    print("| " + " | ".join(keys) + " |")
    print("|" + "---|" * len(keys))
    for r in rows:
        print("| " + " | ".join(str(r[k]) for k in keys) + " |")
    (d / "metrics.json").write_text(json.dumps(rows, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
