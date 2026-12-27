import struct
import sys

import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier

X = []
Y = []
for file in sys.argv[1:]:
    data = np.load(file)
    X.append(data["X"])
    Y.append(data["Y"])
ids = data["ids"]
x = np.concatenate(X)
y = np.concatenate(Y)
with open("trees.bin", "wb") as f:
    f.write(struct.pack(">2i", x.shape[1], len(ids)))
    for j, id in enumerate(ids):
        model = HistGradientBoostingClassifier(
            learning_rate=0.085,
            max_iter=95,
            max_leaf_nodes=18,
            min_samples_leaf=18,
            l2_regularization=1,
            early_stopping=True,
            validation_fraction=0.1,
            random_state=111,
        )
        model.fit(x, y[:, j])
        print(id, model.n_iter_, flush=True)
        f.write(
            struct.pack(">ifi", id, model._baseline_prediction[0, 0], model.n_iter_)
        )
        for tr in model._predictors:
            nodes = tr[0].nodes
            f.write(struct.pack(">i", len(nodes)))
            for n in nodes:
                f.write(
                    struct.pack(
                        ">ifii",
                        -1 if n["is_leaf"] else n["feature_idx"],
                        n["value"] if n["is_leaf"] else n["num_threshold"],
                        n["left"],
                        n["right"],
                    )
                )
