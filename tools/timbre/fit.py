"""Fit a multilabel MLP and export the big-endian weights for Android."""

import numpy as np
import sys
import struct
from sklearn.neural_network import MLPClassifier
from sklearn.preprocessing import StandardScaler


train = [np.load("train" + v + ".npz") for v in sys.argv[1:]]
ids = train[0]["ids"].astype(int)
X = np.concatenate([a["X"] for a in train])
Y = np.concatenate([a["Y"] for a in train])
sc = StandardScaler()
X = sc.fit_transform(X)
print(X.shape, ids, flush=True)
net = MLPClassifier(
    hidden_layer_sizes=(192, 96),
    random_state=918,
    max_iter=45,
    batch_size=128,
    alpha=0.08,
    early_stopping=True,
    n_iter_no_change=5,
    verbose=True,
)
net.fit(X, Y)
with open("timbre.bin", "wb") as f:
    f.write(struct.pack(">4i", len(sc.mean_), 192, 96, len(ids)))
    f.write(ids.astype(">i4").tobytes())
    f.write(sc.mean_.astype(">f4").tobytes())
    f.write(sc.scale_.astype(">f4").tobytes())
    for W, b in zip(net.coefs_, net.intercepts_):
        f.write(W.T.astype(">f4").tobytes())
        f.write(b.astype(">f4").tobytes())
