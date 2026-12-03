"""Python copy of app/.../file/Leveler.kt, for A/B on the PC.

    python leveler.py in.wav out_new.wav out_old.wav

Both outputs are processed in windows of 29.5 s like the app does: out_new with the
Leveler, out_old with the previous gain from the peak (towards -3 dBFS, at most 10x).
Input: 16 kHz mono PCM16 wav.
"""
import sys
import wave

import numpy as np

RATE = 16000
FRAME = RATE // 10
HIGHPASS_HZ = 100.0
TARGET_RMS = 0.1
MAX_GAIN = 10.0
FLOOR_RMS = 0.00316
SMOOTH = 15
LIMIT = 0.9
WINDOW = int(29.5 * RATE)


def highpass(x):
    w = 2 * np.pi * HIGHPASS_HZ / RATE
    alpha = np.sin(w) / (2 * np.sqrt(0.5))
    c = np.cos(w)
    a0 = 1 + alpha
    b0 = (1 + c) / 2 / a0
    b1 = -(1 + c) / a0
    b2 = b0
    a1 = -2 * c / a0
    a2 = (1 - alpha) / a0
    y = np.zeros_like(x)
    x1 = x2 = y1 = y2 = 0.0
    for i, x0 in enumerate(x):
        y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2, x1, y2, y1 = x1, x0, y1, y0
        y[i] = y0
    return y


def level(pcm):
    if len(pcm) == 0:
        return pcm
    x = highpass(pcm.astype(np.float64) / 32768.0)
    frames = (len(x) + FRAME - 1) // FRAME
    g = np.empty(frames)
    for f in range(frames):
        seg = x[f * FRAME:(f + 1) * FRAME]
        rms = np.sqrt(np.mean(seg * seg))
        g[f] = np.nan if rms < FLOOR_RMS else np.clip(TARGET_RMS / rms, 1.0, MAX_GAIN)
    if np.all(np.isnan(g)):
        return to_short(x)
    last = np.nan
    for i in range(frames):
        if np.isnan(g[i]):
            g[i] = last
        else:
            last = g[i]
    last = np.nan
    for i in reversed(range(frames)):
        if np.isnan(g[i]):
            g[i] = last
        else:
            last = g[i]
    g[np.isnan(g)] = 1.0
    mn = np.array([g[max(0, i - SMOOTH):i + SMOOTH + 1].min() for i in range(frames)])
    sm = np.array([mn[max(0, i - SMOOTH):i + SMOOTH + 1].mean() for i in range(frames)])
    pos = (np.arange(len(x)) - FRAME // 2) / FRAME
    f = np.clip(pos.astype(int), 0, frames - 1)
    t = np.clip(pos - f, 0.0, 1.0)
    nxt = np.minimum(f + 1, frames - 1)
    gain = np.where(f + 1 < frames, sm[f] * (1 - t) + sm[nxt] * t, sm[f])
    y = x * gain
    a = np.abs(y)
    y = np.where(a <= LIMIT, y, np.sign(y) * (LIMIT + (1 - LIMIT) * np.tanh((a - LIMIT) / (1 - LIMIT))))
    return to_short(y)


def old(pcm):
    peak = max(1, int(np.max(np.abs(pcm.astype(np.int32)))))
    gain = min(0.7 * 32767 / peak, 10.0)
    if gain <= 1.05:
        return pcm
    return np.clip(pcm.astype(np.float64) * gain, -32768, 32767).astype(np.int16)


def to_short(y):
    return np.clip(y * 32767, -32768, 32767).astype(np.int16)


def by_windows(pcm, fn):
    return np.concatenate([fn(pcm[i:i + WINDOW]) for i in range(0, len(pcm), WINDOW)])


def main():
    src, new_path, old_path = sys.argv[1:4]
    with wave.open(src) as w:
        assert w.getframerate() == RATE and w.getnchannels() == 1 and w.getsampwidth() == 2
        pcm = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16)
    for path, fn in ((new_path, level), (old_path, old)):
        out = by_windows(pcm, fn)
        with wave.open(path, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(out.tobytes())


if __name__ == "__main__":
    main()
