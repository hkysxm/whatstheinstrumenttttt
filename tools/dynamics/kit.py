"""Render independent randomized test chords, transient hits and mixtures, never songs."""

import ctypes as C

import numpy as np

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
synth = None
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
MELODIC = {
    148: ((0, 1, 2), 41, 84),
    138: ((24, 25), 43, 77),
    136: ((26, 27, 28, 29, 30), 43, 77),
    137: ((33, 34, 35), 28, 54),
    149: ((4, 5), 42, 82),
    150: ((16, 17, 19), 47, 80),
    153: ((80, 81, 82, 88, 89), 40, 82),
    186: ((40,), 55, 89),
    188: ((42,), 36, 67),
    182: ((56,), 55, 80),
    183: ((57,), 41, 68),
    193: ((71,), 53, 86),
    191: ((73,), 60, 89),
    192: ((65, 66), 49, 78),
    181: ((60,), 43, 70),
    189: ((43,), 30, 54),
    194: ((46,), 43, 86),
    175: ((12, 13), 47, 84),
    164: ((47,), 38, 57),
}
DRUMS = {163: (35, 36), 160: (38, 40), 167: (42, 44, 46), 166: (49, 51, 57)}
OTHER = (
    (
        48,
        49,
        52,
        53,
        54,
        7,
        11,
        14,
        15,
        21,
        22,
        41,
        58,
        68,
        69,
        70,
        72,
        75,
        76,
        105,
        107,
    ),
    41,
    80,
)
ROCK = [148, 138, 136, 137, 149, 150, 153]
CLASSIC = [186, 188, 182, 183, 193, 191, 181, 189, 194, 148]


def setup(font, seed):
    global bank, rng, synth
    if synth is not None:
        bind("delete_fluid_synth", None, ptr)(synth)
    synth = bind("new_fluid_synth", ptr, ptr)(settings)
    bind("fluid_synth_set_reverb_on", None, ptr, integer)(synth, 0)
    bind("fluid_synth_set_chorus_on", None, ptr, integer)(synth, 0)
    bank = bind("fluid_synth_sfload", integer, ptr, C.c_char_p, integer)(
        synth, str(font).encode(), 1
    )
    if bank < 0:
        raise RuntimeError("could not load instrument library")
    rng = np.random.default_rng(seed)


def render_voice(label, training=False):
    drums = label in DRUMS
    chan = 9 if drums else 0
    off(synth, 0)
    off(synth, 9)
    if drums:
        choose = select(synth, chan, bank, 128, 0)
        pitch = int(rng.choice(DRUMS[label]))
    else:
        programs, lo, hi = MELODIC.get(label, OTHER)
        choose = select(synth, chan, bank, 0, int(rng.choice(programs)))
        pitch = int(rng.integers(lo, hi))
    if choose != 0:
        raise RuntimeError("program not available")
    v = int(rng.integers(59, 123))
    note(synth, chan, pitch, v)
    if (
        not drums
        and label in [148, 138, 136, 149, 150, 153, 194]
        and rng.random() < 0.52
    ):
        note(synth, chan, pitch + int(rng.choice([3, 4, 5, 7])), v - 8)
        if rng.random() < 0.65:
            note(synth, chan, pitch + int(rng.choice([10, 12])), v - 12)
    left = np.zeros(19400, np.float32)
    right = left.copy()
    render(synth, len(left), left.ctypes.data, 0, 1, right.ctypes.data, 0, 1)
    x = left + right
    if drums:
        pos = int(rng.integers(0, 10400))
        hit = np.zeros(15600)
        hit[pos:] = x[: 15600 - pos]
        if rng.random() < 0.45:
            pos = int(rng.integers(0, 15000))
            hit[pos:] += x[: 15600 - pos] * rng.uniform(0.4, 0.9)
        x = hit
    else:
        shift = int(rng.integers(-3300 if training else -1300, 3200))
        x = np.interp(
            np.arange(15600) * rng.uniform(0.975, 1.025) - shift,
            np.arange(len(x)),
            x,
            left=0,
            right=0,
        )
    return x / max(1e-5, np.std(x))


def mixture(targets, training=False, quiet=False):
    x = np.zeros(15600)
    for label in targets:
        x += rng.uniform(0.40, 1.0) * render_voice(label, training)
    if training and (not targets or rng.random() < 0.11):
        x += render_voice(0, True) * rng.uniform(0.5, 1.0)
    for j in range(rng.integers(0, 4 if training else 2)):
        lag = rng.integers(120, 1650)
        x[lag:] += rng.uniform(-0.22, 0.27) * x[:-lag]
    x[1:] += rng.uniform(-0.45, 0.60) * x[:-1]
    x += rng.standard_normal(len(x)) * 10 ** rng.uniform(-4, -1.4 if training else -2)
    x *= (
        32767
        * 10 ** (rng.uniform(-48, -35) / 20 if quiet else rng.uniform(-29, -2) / 20)
        / max(1e-8, np.max(np.abs(x)))
    )
    return np.rint(x).astype("<i2")


def sample(a, n):
    return list(map(int, rng.choice(a, n, replace=False)))


def cases():
    for name, groups in [
        ("solo", [[label] for label in ROCK] * 14),
        ("band", [sample(ROCK, 2 + i % 2) for i in range(74)]),
        (
            "beat",
            [
                sample(ROCK, 1 + i % 2) + sample(list(DRUMS), 1 + i % 3)
                for i in range(84)
            ],
        ),
        ("drums", [sample(list(DRUMS), 1 + i % 3) for i in range(48)]),
        ("ensemble", [sample(CLASSIC, 2 + i % 2) for i in range(108)]),
    ]:
        for i, labels in enumerate(groups):
            yield name, labels, i % 4 == 0
