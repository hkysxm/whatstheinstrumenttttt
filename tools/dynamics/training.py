import sys
from pathlib import Path

import numpy as np
from ai_edge_litert.interpreter import Interpreter

import kit
from fusion import features

model = Interpreter(
    model_path=str(
        Path(__file__).resolve().parents[2] / "app/src/main/assets/yamnet.tflite"
    ),
    num_threads=1,
)
model.allocate_tensors()
inp = model.get_input_details()[0]
out = model.get_output_details()[0]


def yamnet(pcm):
    x = pcm.astype(np.float32)
    rms = np.sqrt(np.mean(x * x))
    gain = max(
        1,
        min(
            1 + 31 * np.clip((rms - 3) / 13, 0, 1),
            2600 / max(1, rms),
            29000 / max(1, np.max(abs(x))),
        ),
    )
    model.set_tensor(inp["index"], (x * gain / 32768).astype("f"))
    model.invoke()
    return model.get_tensor(out["index"])[0]


kit.setup(sys.argv[1], int(sys.argv[2]))
rng = kit.rng
ids = list(kit.MELODIC.keys()) + list(kit.DRUMS.keys())
X = []
Y = []
for i in range(int(sys.argv[3])):
    mode = rng.random()
    if mode < 0.04:
        labels = []
    elif mode < 0.14:
        labels = kit.sample(list(kit.DRUMS), int(rng.integers(1, 4)))
    elif mode < 0.35:
        labels = kit.sample(kit.ROCK, int(rng.integers(1, 4))) + kit.sample(
            list(kit.DRUMS), int(rng.integers(1, 4))
        )
    elif mode < 0.52:
        labels = kit.sample(kit.ROCK, int(rng.choice([1, 1, 1, 2, 2, 3])))
    elif mode < 0.67:
        labels = kit.sample(kit.CLASSIC, int(rng.integers(1, 4)))
    else:
        labels = kit.sample(list(kit.MELODIC), int(rng.choice([1, 1, 2, 2, 3])))
        if rng.random() < 0.15:
            labels += kit.sample(list(kit.DRUMS), 1)
    x = kit.mixture(labels, True, rng.random() < 0.16)
    X.append(features(x, yamnet(x)))
    Y.append([int(label in labels) for label in ids])
    if i % 1000 == 0:
        print(i, flush=True)
np.savez(
    "fusion" + sys.argv[2] + ".npz", X=np.array(X, "f"), Y=np.array(Y, "f"), ids=ids
)
