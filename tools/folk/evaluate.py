"""Run every held-out window through the installed Java pipeline and original YAMNet."""

import argparse
import struct
import sys
from collections import Counter
from pathlib import Path

import numpy as np
from ai_edge_litert.interpreter import Interpreter
from train import ids, labels

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "dynamics"))
import benchmark as app

targets = dict(zip(labels, ids, strict=True))
groups = ("test", "gm", "gen", "extra", "bamboo", "old", "orchestra")


def evaluate(path):
    data = np.load("features.npz")
    indices = np.flatnonzero(data["tags"] != "train")
    names, tags = data["names"][indices], data["tags"][indices]
    samples = np.load("evaluation.npz")["x"]
    model = Interpreter(
        model_path=str(app.root / "assets/yamnet.tflite"), num_threads=1
    )
    model.allocate_tensors()
    counts = Counter()
    hits = Counter()
    false = Counter()
    baseline = Counter()
    # Keep one successful example per label as a wiring test, never as a benchmark.
    examples = {}
    controls = []
    with app.pipeline() as process:
        for i, x, y, t in zip(indices, samples, names, tags, strict=True):
            got = app.identify(process, model, x)
            counts[y, t] += 1
            target = targets[y]
            if target in got:
                hits[y, t] += 1
                if t in ("test", "gm"):
                    examples.setdefault(target, i)
            if t in ("old", "orchestra") and len(controls) < 8:
                controls.append(i)
            for candidate in got - {target}:
                if candidate >= 1001:
                    false[t, labels[ids.index(candidate)]] += 1
                else:
                    baseline[t] += 1
    print("label", *groups)
    for y in labels:
        print(
            y,
            *(f"{hits[y, t]}/{counts[y, t]}" if counts[y, t] else "-" for t in groups),
        )
    print("Wrong new labels by group", dict(false))
    print(
        "Other existing candidates per group (includes correct instruments on controls)",
        dict(baseline),
    )
    if path:
        # Use data.py's raw features, before any network normalizes them.
        inputs = data["X"]
        assert set(examples) == set(ids) - {-1} and len(controls) == 8
        with path.open("wb") as stream:
            for target, i in sorted(examples.items()) + [(-1, i) for i in controls]:
                stream.write(struct.pack(">i", target))
                stream.write(inputs[i].astype(">f4").tobytes())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--fixtures", type=Path, help="Write a small set of CI test inputs."
    )
    evaluate(parser.parse_args().fixtures)
