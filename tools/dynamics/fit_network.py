import struct
import sys

import numpy as np
from sklearn.neural_network import MLPClassifier
from sklearn.preprocessing import StandardScaler

samples = [np.load(a) for a in sys.argv[1:]]
ids = samples[0]["ids"]
x = np.concatenate([s["X"] for s in samples])
y = np.concatenate([s["Y"] for s in samples])
sc = StandardScaler()
x = sc.fit_transform(x)
x = np.clip(x, -6, 6)
net = MLPClassifier(
    hidden_layer_sizes=(160, 80),
    alpha=0.25,
    batch_size=128,
    learning_rate_init=0.0015,
    early_stopping=True,
    random_state=702,
    max_iter=45,
    validation_fraction=0.1,
    n_iter_no_change=6,
    verbose=True,
)
net.fit(x, y)
with open("fusion.bin", "wb") as f:
    f.write(struct.pack(">4i", x.shape[1], 160, 80, len(ids)))
    f.write(ids.astype(">i4").tobytes())
    f.write(sc.mean_.astype(">f4").tobytes())
    f.write(sc.scale_.astype(">f4").tobytes())
    for W, b in zip(net.coefs_, net.intercepts_):
        f.write(W.T.astype(">f4").tobytes())
        f.write(b.astype(">f4").tobytes())
