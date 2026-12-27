import argparse
import io
import math
import re
import struct
import sys
from collections import defaultdict
from itertools import chain
from pathlib import Path

import numpy as np
import soundfile as sf
from ai_edge_litert.interpreter import Interpreter
from scipy.signal import resample_poly

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "dynamics"))

import kit
from fusion import features

ROOT = Path(__file__).resolve().parents[2]
N = 15600
# GM program numbers are zero-based.
presets = {
    "shamisen": (106, 48, 82),
    "koto": (107, 43, 82),
    "shakuhachi": (77, 60, 86),
    "taiko": (116, 45, 67),
    "bagpipe": (109, 57, 82),
    "panflute": (75, 55, 86),
    "accordion": (21, 41, 81),
    "sitar": (104, 48, 81),
    "banjo": (105, 48, 81),
    "steelpan": (114, 48, 81),
    "harmonica": (22, 49, 82),
    "kalimba": (108, 50, 81),
    "ocarina": (79, 58, 86),
}


def sources(root):
    for folder in sorted(root.iterdir()):
        if not folder.is_dir():
            continue
        name = folder.name
        for path in sorted(folder.iterdir()):
            key = path.stem
            if name == "dizi":
                b = path.read_bytes()
                table = b.index(b"shdr") + 8
                audio = b.index(b"smpl") + 8
                for j in range(8):
                    start, end = struct.unpack_from("<II", b, table + j * 46 + 20)
                    yield name, str(j), io.BytesIO(b[audio + start : audio + end])
                continue
            if name == "guzheng":
                key = key.split("-")[1]
            elif name == "erhu":
                key = key.split("_")[1]
            elif name == "pipa":
                key = key.split("_tan_")[0]
            elif name == "dantranh":
                key = key.split("_")[0]
            elif name == "harmonica":
                key = key.split("_")[-1]
            elif name in ["balafon", "kalimba", "ocarina"]:
                key = re.search(r"(?:^|_)([A-G]#?\d)(?:_|$)", key)[1]
            yield name, key, path


def read(path):
    a, hz = sf.read(path, dtype="float32", always_2d=True)
    x = resample_poly(
        a.mean(axis=1), 16000 // math.gcd(hz, 16000), hz // math.gcd(hz, 16000)
    )
    x = x - np.mean(x)
    peak = np.max(abs(x))
    if peak < 1e-4:
        raise ValueError(path)
    start = np.argmax(abs(x) > peak * 0.13)
    return x[max(0, start - 650) :][: N * 4] / peak


def library(root):
    out = defaultdict(list)
    groups = defaultdict(list)
    for name, key, path in sources(root):
        groups[name].append((key, read(path)))
    for name, items in groups.items():
        keys = sorted(set(k for k, x in items))
        test = set(np.random.default_rng(77).permutation(keys)[1::4])
        for k, x in items:
            out[name, int(k in test)].append(x)
    return out


def gm(program, note, velocity):
    kit.off(kit.synth, 0)
    kit.off(kit.synth, 9)
    if kit.select(kit.synth, 0, kit.bank, 0, program) != 0:
        raise ValueError(program)
    kit.note(kit.synth, 0, int(note), int(velocity))
    left = np.zeros(32000, np.float32)
    right = left.copy()
    kit.render(kit.synth, len(left), left.ctypes.data, 0, 1, right.ctypes.data, 0, 1)
    x = left + right
    return x / max(1e-6, np.max(abs(x)))


def render(x, r, aug):
    if not aug:
        return np.pad(x[:N], (0, max(0, N - len(x))))
    rate = r.uniform(0.90, 1.12)
    shift = r.integers(-3400 if len(x) > N and r.random() < 0.35 else -250, 4600)
    a = np.interp(np.arange(N) * rate - shift, np.arange(len(x)), x, left=0, right=0)
    if r.random() < 0.45:
        offset = r.integers(3500, 12800)
        a[offset:] += r.uniform(0.25, 0.8) * a[:-offset]
    return a


def pcm(x, r, aug=True):
    if aug:
        for t in range(r.integers(4)):
            lag = r.integers(65, 1800)
            x[lag:] += r.uniform(-0.24, 0.32) * x[:-lag]
        x[1:] += r.uniform(-0.58, 0.64) * x[:-1]
        x += r.normal(size=N) * np.std(x) * 10 ** r.uniform(-3.8, -1.0)
    scale = 31000 * (10 ** (r.uniform(-37, -1) / 20) if aug else 0.63)
    return np.rint(x * scale / max(1e-8, np.max(abs(x)))).astype(np.int16)


def dataset(root, fonts):
    r = np.random.default_rng(350)
    groups = library(root)
    # evaluation positives are untouched notes of held-out pitches, or separate drum takes.
    for (name, test), xs in sorted(groups.items()):
        for x in xs:
            yield (
                name,
                ("test" if test else "train"),
                pcm(render(x, r, False), r, False),
            )
        if not test:
            for _ in range(380):
                yield name, "train", pcm(render(xs[r.integers(len(xs))], r, True), r)
    for idx, font in enumerate(fonts):
        kit.setup(font, 444)
        for name, (prog, lo, hi) in presets.items():
            for key in range(lo, hi):
                for velocity in [72, 110]:
                    x = gm(prog, key, velocity)
                    keytype = "extra" if idx == 2 else "gm" if key % 4 == 2 else "train"
                    yield name, keytype, pcm(render(x, r, False), r, False)
                    if keytype == "train":
                        for k in range(5):
                            yield name, "train", pcm(render(x, r, True), r)
        if idx == 2:
            continue
        negative = [i for i in range(120) if i not in (p[0] for p in presets.values())]
        for _ in range(3000):
            x = gm(int(r.choice(negative)), r.integers(37, 86), r.integers(52, 126))
            yield "other", "train", pcm(render(x, r, True), r)
        allids = list(kit.MELODIC) + list(kit.DRUMS)
        for _ in range(2600):
            labels = kit.sample(allids, int(r.integers(1, 5)))
            x = sum(kit.render_voice(label, True) for label in labels)
            yield "other", "train", pcm(x, r)
    for seed in [141, 967]:
        kit.setup(fonts[-1], seed)
        for _, labels, quiet in kit.cases():
            yield "other", "old", kit.mixture(labels, quiet=quiet)


def extract(modelpath):
    model = Interpreter(model_path=str(modelpath), num_threads=1)
    model.allocate_tensors()
    inp = model.get_input_details()[0]["index"]
    ids = [v["index"] for v in model.get_output_details()]

    def vector(x):
        v = x.astype("f")
        rms = np.sqrt(np.mean(v * v))
        gain = max(
            1,
            min(
                1 + 31 * np.clip((rms - 3) / 13, 0, 1),
                2600 / max(1, rms),
                29000 / max(1, np.max(abs(v))),
            ),
        )
        model.set_tensor(inp, v * np.float32(gain / 32768))
        model.invoke()
        y = model.get_tensor(ids[0]).reshape(-1)
        return features(x, y).astype("f")

    return vector


def extras(folder):
    r = np.random.default_rng(409)
    for name, (prog, lo, hi) in presets.items():
        kit.setup(next((folder / "general").glob(f"bank000-prog{prog:03}.*sf3")), 444)
        for key in range(lo, hi):
            for velocity in (72, 110):
                x = gm(prog, key, velocity)
                tag = "gen" if key % 4 == 2 else "train"
                yield name, tag, pcm(render(x, r, False), r, False)
                if tag == "train":
                    for k in range(5):
                        yield name, tag, pcm(render(x, r, True), r)
    for path in sorted((folder / "controls").glob("*.wav")):
        yield (
            "other",
            "train" if training_pitch(path) else "orchestra",
            pcm(render(read(path), r, False), r, False),
        )


def training_controls(folder):
    r = np.random.default_rng(4097)
    for path in sorted((folder / "controls").glob("*.wav")):
        if not training_pitch(path):
            continue
        x = read(path)
        for i in range(12):
            yield "other", "train", pcm(render(x, r, True), r)
    for path in sorted((folder / "bamboo").glob("*.mp3")):
        yield "dizi", "bamboo", pcm(render(read(path), r, False), r, False)


def training_pitch(path):
    m = re.search(r"(?:^|_)([A-G]#?\d)(?:_|$)", path.stem)
    return m and m[1][0] not in "BEG"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(
        description="Extract 249 model inputs per isolated note, strike or randomized control."
    )
    for name in ("fluid", "muse", "timgm"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    feats = extract(ROOT / "app/src/main/assets/yamnet.tflite")
    names = []
    tags = []
    vectors = []
    test = []
    verify = Path("verify/samples")
    data = dataset(Path("samples"), (args.fluid, args.muse, args.timgm))
    for i, (name, tag, x) in enumerate(
        chain(data, extras(verify), training_controls(verify))
    ):
        if i % 1000 == 0:
            print(i, name, flush=True)
        names.append(name)
        tags.append(tag)
        vectors.append(feats(x))
        if tag != "train":
            test.append(x)
    np.savez("features.npz", X=vectors, names=names, tags=tags)
    np.savez("evaluation.npz", x=test)
