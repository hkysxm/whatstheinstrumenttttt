"""Transient and semantic features for independent multi-instrument predictions."""

import numpy as np

window = np.hanning(1024)
groups = np.floor(20 * np.log2(1 + np.arange(1, 512) / 20)).astype(np.int32)
starts = np.r_[0, 1 + np.nonzero(np.diff(groups))[0]][::3]


def acoustics(x):
    frames = np.lib.stride_tricks.sliding_window_view(x, 1024)[::512]
    power = np.abs(np.fft.rfft(frames * window, axis=-1)[:, 1:512]) ** 2
    a = np.sqrt(np.add.reduceat(power, starts, axis=1))
    a = np.log1p(400 * a / (1e-10 + np.max(a)))
    d = np.diff(a, axis=0)
    return np.r_[
        a.mean(axis=0),
        a.std(axis=0),
        a.max(axis=0),
        d.max(axis=0),
        -d.min(axis=0),
        np.abs(d).mean(axis=0),
    ]


def features(pcm, scores):
    return np.r_[acoustics(pcm), np.sqrt(scores[132:195])]
