import struct

import numpy as np
from sklearn.neural_network import MLPClassifier
from sklearn.preprocessing import StandardScaler

labels = "accordion bagpipe balafon banjo bongos cajon conga dantranh darbuka didgeridoo dizi erhu guzheng harmonica kalimba koto ocarina other panflute pipa shakuhachi shamisen sitar steelpan taiko".split()
# 142 and 143 are existing AudioSet IDs. All other instrument IDs are stable app IDs.
ids = [
    1001,
    1002,
    1003,
    142,
    1004,
    1005,
    1006,
    1007,
    1008,
    1009,
    1010,
    1011,
    1012,
    1013,
    1014,
    1015,
    1016,
    -1,
    1017,
    1018,
    1019,
    1020,
    143,
    1021,
    1022,
]


def export(nets, stream):
    stream.write(struct.pack(">2i", 0x53594631, len(nets)))
    for net in nets:
        assert list(net["labels"]) == labels
        stream.write(struct.pack(">4i", 249, 144, 72, 25))
        stream.write(np.asarray(ids, dtype=">i4").tobytes())
        for k in ["mean", "scale", "w0", "b0", "w1", "b1", "w2", "b2"]:
            stream.write(net[k].T.astype(">f4").tobytes())


def train(data):
    y = data["names"]
    z = data["tags"] == "train"
    assert list(np.unique(y[z])) == labels
    X = data["X"]
    scaler = StandardScaler().fit(X[z])
    x = np.clip(scaler.transform(X), -5, 5)
    for seed in (8724, 3801, 2251):
        m = MLPClassifier(
            hidden_layer_sizes=(144, 72),
            random_state=seed,
            learning_rate_init=0.0016,
            early_stopping=True,
            validation_fraction=0.09,
            n_iter_no_change=5,
            max_iter=32,
            batch_size=128,
            alpha=0.18,
        )
        m.fit(x[z], np.searchsorted(labels, y[z]))
        print(seed, m.n_iter_, flush=True)
        kw = {
            k + str(i): a
            for k, b in [("w", m.coefs_), ("b", m.intercepts_)]
            for i, a in enumerate(b)
        }
        yield dict(labels=labels, mean=scaler.mean_, scale=scaler.scale_, **kw)


if __name__ == "__main__":
    nets = list(train(np.load("features.npz")))
    with open("folk.bin", "wb") as f:
        export(nets, f)
