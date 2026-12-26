"""Features shared with the Android Timbre classifier."""

import numpy as np

n = 1024
window = np.hanning(n)
bins = np.arange(1, n // 2)
index = np.floor(20 * np.log2(1 + bins / 20)).astype(np.int32)
starts = np.r_[0, 1 + np.nonzero(np.diff(index))[0]]


def features(x):
    frames = np.lib.stride_tricks.sliding_window_view(x, n)[::512]
    p = np.abs(np.fft.rfft(frames * window, axis=-1)[:, 1 : n // 2]) ** 2
    a = np.sqrt(np.add.reduceat(p, starts, axis=1))
    a = np.log1p(400 * a / (1e-10 + np.max(a)))
    return np.r_[
        a.mean(axis=0),
        a.std(axis=0),
        a.max(axis=0),
        a[:6].mean(axis=0) - a[-6:].mean(axis=0),
    ]
