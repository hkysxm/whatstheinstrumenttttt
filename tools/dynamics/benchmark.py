"""Score independent, held-out windows using the app's offline recognition path."""

import argparse
import struct
from collections import defaultdict
from contextlib import contextmanager
from pathlib import Path
from subprocess import PIPE, Popen, run
from tempfile import TemporaryDirectory

import numpy as np
from ai_edge_litert.interpreter import Interpreter

import kit

root = Path(__file__).resolve().parents[2] / "app/src/main"
source = root / "java/org/shiyin/notebook"
classes = "Wave QuietGain Stems Registers VoiceTracker Polyphony Instruments Timbre LabelNetwork Dynamics Folk".split()


def identify(process, model, pcm):
    # A positive count requests YAMNet scores. A nonpositive count ends the window.
    process.stdin.write(struct.pack(">i", len(pcm)) + pcm.astype(">i2").tobytes())
    process.stdin.flush()
    while True:
        (size,) = struct.unpack(">i", process.stdout.read(4))
        if size <= 0:
            return set(struct.unpack(f">{-size}i", process.stdout.read(-4 * size)))
        samples = np.frombuffer(process.stdout.read(4 * size), dtype=">f4")
        model.set_tensor(model.get_input_details()[0]["index"], samples.astype("f"))
        model.invoke()
        scores = model.get_tensor(model.get_output_details()[0]["index"])
        process.stdin.write(scores.astype(">f4").tobytes())
        process.stdin.flush()


def benchmark(process, font, seeds):
    model = Interpreter(model_path=str(root / "assets/yamnet.tflite"), num_threads=1)
    model.allocate_tensors()
    totals = defaultdict(lambda: np.zeros(5, dtype=int))
    for seed in seeds:
        kit.setup(font, seed)
        for name, labels, quiet in kit.cases():
            truth = set(labels)
            guess = identify(process, model, kit.mixture(labels, quiet=quiet))
            hits = len(truth & guess)
            counts = [1, hits, len(guess - truth), len(truth - guess), int(hits >= 2)]
            for category in [name, "all"]:
                totals[category] += counts
            if name != "ensemble":
                totals["ordinary"] += counts
            if quiet:
                totals["quiet"] += counts
    print("category    clips   TP   FP   FN  >=2  precision  recall     F1")
    for name, (n, tp, fp, fn, multi) in totals.items():
        p = tp / max(1, tp + fp)
        r = tp / (tp + fn)
        f1 = 2 * tp / (2 * tp + fp + fn)
        print(
            f"{name:11} {n:5} {tp:4} {fp:4} {fn:4} {multi:4} {p:10.1%} {r:7.1%} {f1:6.1%}"
        )


@contextmanager
def pipeline():
    with TemporaryDirectory() as tmp:
        run(
            [
                "java",
                "com.sun.tools.javac.Main",
                "-d",
                tmp,
                Path(__file__).with_name("Benchmark.java"),
                *[source / f"{c}.java" for c in classes],
            ],
            check=True,
        )
        with Popen(
            ["java", "-cp", tmp, "org.shiyin.notebook.Benchmark"],
            cwd=root / "assets",
            stdin=PIPE,
            stdout=PIPE,
        ) as process:
            try:
                yield process
            finally:
                process.stdin.write(struct.pack(">i", 0))
                process.stdin.flush()
            if process.wait():
                raise RuntimeError("Benchmark failed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("font", type=Path)
    parser.add_argument("seeds", type=int, nargs="*", default=[141, 967])
    args = parser.parse_args()
    with pipeline() as process:
        benchmark(process, args.font, args.seeds)
