"""Create independent synthetic instrument mixtures. Only feature arrays are saved."""

import ctypes as C
import numpy as np
import sys
from fbank import features

f = C.CDLL("libfluidsynth.so.3")


def bind(name, result, *args):
    func = getattr(f, name)
    func.restype = result
    func.argtypes = args
    return func


ptr = C.c_void_p
integer = C.c_int
settings = bind("new_fluid_settings", ptr)()
bind("fluid_settings_setnum", integer, ptr, C.c_char_p, C.c_double)(
    settings, b"synth.sample-rate", 16000.0
)
synth = bind("new_fluid_synth", ptr, ptr)(settings)
bind("fluid_synth_set_reverb_on", None, ptr, integer)(synth, 0)
bind("fluid_synth_set_chorus_on", None, ptr, integer)(synth, 0)
select = bind(
    "fluid_synth_program_select", integer, ptr, integer, integer, integer, integer
)
note = bind("fluid_synth_noteon", integer, ptr, integer, integer, integer)
off = bind("fluid_synth_all_sounds_off", integer, ptr, integer)
render = bind(
    "fluid_synth_write_float",
    integer,
    ptr,
    integer,
    ptr,
    integer,
    integer,
    ptr,
    integer,
    integer,
)
# AudioSet class, MIDI program choices, pitch range (upper bound exclusive).
presets = [
    (148, (0, 1, 2), 40, 86),
    (138, (24, 25), 42, 77),
    (186, (40,), 55, 91),
    (188, (42,), 36, 71),
    (182, (56,), 54, 80),
    (183, (57,), 39, 70),
    (193, (71,), 50, 88),
    (191, (73,), 60, 92),
    (192, (65, 66), 45, 78),
    (137, (33, 34), 29, 57),
    (181, (60,), 41, 75),
    (189, (43,), 28, 57),
    (194, (46,), 41, 82),
    (136, (26, 27, 29), 42, 76),
    (150, (16, 19), 40, 78),
    (149, (4, 5), 44, 81),
    (175, (12, 13), 45, 89),
    (164, (47,), 38, 58),
]
# Distractors help prevent forced instrument assignments.
other = [
    (80, 82, 88, 89, 91, 94),
    (48, 49, 52, 53, 54),
    (7, 11, 14, 15, 21, 22),
    (41, 58, 68, 69, 70, 72, 75, 76),
    (105, 107, 109, 110, 111),
]
font = sys.argv[1]
bank = bind("fluid_synth_sfload", integer, ptr, C.c_char_p, integer)(
    synth, font.encode(), 1
)
if bank < 0:
    raise RuntimeError("Could not load the specified soundfont")
rng = np.random.default_rng(int(sys.argv[2]))


def voice(pr, lo, hi):
    off(synth, 0)
    select(synth, 0, bank, 0, int(rng.choice(pr)))
    v = int(rng.integers(54, 126))
    pitch = int(rng.integers(lo, hi))
    note(synth, 0, pitch, v)
    if rng.random() < 0.22:
        note(synth, 0, pitch + int(rng.choice([3, 4, 5, 7, 12])), v - 14)
    signal = np.zeros(18100, np.float32)
    right = signal.copy()
    render(synth, len(signal), signal.ctypes.data, 0, 1, right.ctypes.data, 0, 1)
    signal += right
    offset = rng.integers(-2600, 2000)
    # Sub-semitone detuning and randomized onset/crop.
    x = np.interp(
        np.arange(15600) * rng.uniform(0.973, 1.027) - offset,
        np.arange(len(signal)),
        signal,
        left=0,
        right=0,
    )
    return x / max(0.00002, np.std(x))


X = []
Y = []
for i in range(int(sys.argv[3])):
    n = rng.choice([0, 1, 2, 3], p=[0.06, 0.43, 0.37, 0.14])
    y = np.zeros(len(presets), "f")
    sig = np.zeros(15600)
    for ix in rng.choice(len(presets), n, replace=False):
        label, program, low, high = presets[ix]
        y[ix] = 1
        sig += voice(program, low, high) * rng.uniform(0.55, 1.0)
    if n == 0 or rng.random() < 0.14:
        sig += voice(other[rng.integers(len(other))], 41, 80) * rng.uniform(0.4, 0.9)
    for _ in range(rng.integers(0, 4)):
        k = rng.integers(180, 1650)
        sig[k:] += rng.uniform(-0.29, 0.29) * sig[:-k]
    sig[1:] += rng.uniform(-0.45, 0.62) * sig[:-1]
    sig += rng.standard_normal(len(sig)) * 10 ** rng.uniform(-4, -1.38)
    X.append(features(sig))
    Y.append(y)
    if i % 2000 == 0:
        print("completed", i, flush=True)
np.savez(
    "train" + sys.argv[2], X=np.array(X, dtype="f"), Y=Y, ids=[a[0] for a in presets]
)
