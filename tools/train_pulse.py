"""Train the watch's pulse classifier on Sleep-Accel v1.0.0. See PULSE.md for attribution."""
import io
import os
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory

for name in ("OPENBLAS_NUM_THREADS", "VECLIB_MAXIMUM_THREADS", "MKL_NUM_THREADS", "OMP_NUM_THREADS"):
    os.environ[name] = "1"

import numpy as np


def softmax(z):
    p = np.exp(z - z.max(axis=1, keepdims=True))
    return p / p.sum(axis=1, keepdims=True)


def fit(x, y):
    """Small tanh network, Adam, fixed training budget. Scale using training participants only."""
    rng = np.random.default_rng(42)
    mean, scale = x.mean(0), np.maximum(x.std(0), 1e-6)
    x = np.clip((x - mean) / scale, -4, 4)
    target = np.eye(4)[y]
    weight = (len(y) / (4 * np.bincount(y))) ** .35
    width = 24
    a = rng.normal(size=(x.shape[1], width)) / np.sqrt(x.shape[1])
    b = np.zeros(width)
    c = rng.normal(size=(width, 4)) / np.sqrt(width)
    d = np.zeros(4)
    params = [a, b, c, d]
    m = [np.zeros_like(p) for p in params]
    v = [np.zeros_like(p) for p in params]
    step = 0
    for _ in range(18):
        order = rng.permutation(len(y))
        for start in range(0, len(y), 256):
            i = order[start:start + 256]
            h = np.tanh(x[i] @ a + b)
            error = (softmax(h @ c + d) - target[i]) * weight[y[i], None] / len(i)
            hidden = (error @ c.T) * (1 - h * h)
            grads = [x[i].T @ hidden, hidden.sum(0), h.T @ error, error.sum(0)]
            step += 1
            for k, (p, grad) in enumerate(zip(params, grads)):
                m[k] = .9 * m[k] + .1 * grad
                v[k] = .999 * v[k] + .001 * grad ** 2
                p -= .003 * (m[k] / (1 - .9 ** step)) / (np.sqrt(v[k] / (1 - .999 ** step)) + 1e-8)
    return mean, scale, a, b, c, d


def predict(model, x, subject):
    mean, scale, a, b, c, d = model
    h = np.tanh(np.clip((x - mean) / scale, -4, 4) @ a + b)
    scores = softmax(h @ c + d)
    for i in range(1, len(scores)):
        if subject[i] == subject[i - 1] and np.isfinite(scores[i - 1, 0]):
            scores[i] = .55 * scores[i] + .45 * scores[i - 1]
    return scores


def metrics(name, y, pred):
    matrix = np.zeros((4, 4), dtype=int)
    np.add.at(matrix, (y, pred), 1)
    tp = matrix.diagonal()
    precision = tp / np.maximum(matrix.sum(0), 1)
    recall = tp / matrix.sum(1)
    f1 = 2 * tp / (matrix.sum(0) + matrix.sum(1))
    print(f"{name}: accuracy {tp.sum()/len(y):.2%}, balanced {recall.mean():.2%}, macro F1 {f1.mean():.3f}")
    if name == "Pulse":
        print("Actual rows, predicted columns: awake, light, deep, REM")
        print(matrix)
        print("Precision", precision.round(3), "Recall", recall.round(3))


def evaluate(x, y, subject, sparse, models, java, archive):
    available = (y >= 0) & np.isfinite(x[:, 0])
    valid = available & ~sparse
    labelled = ((y >= 0) & ~sparse).sum()
    print(f"Coverage {valid.sum()}/{labelled} ({valid.sum()/labelled:.2%})")
    metrics("Always light", y[valid], np.ones(valid.sum(), dtype=int))
    # Assign whole participants to folds. Unknown labels never train the model or interrupt history.
    fold = np.random.default_rng(17).permutation(len(np.unique(subject)))[subject] % 5
    for name, features in (("Elapsed time only", x[:, :2]), ("Pulse", x)):
        scores = np.full((len(y), 4), np.nan)
        for f in range(5):
            test = (fold == f) & ~sparse
            train = (available if name == "Pulse" else valid) & (fold != f)
            model = fit(features[train], y[train])
            if name == "Pulse":
                (models / f"{f}.txt").write_text(serialize(model))
            scores[test] = predict(model, features[test], subject[test])
        metrics(name, y[valid], scores[valid].argmax(1))
    # Run the actual watch SessionLog and LightDetector against each held-out night.
    test_folds = fold[np.unique(subject, return_index=True)[1]]
    output = subprocess.check_output([*java, archive, models, *map(str, test_folds)])
    replay = np.loadtxt(io.BytesIO(output), dtype=int).reshape(len(test_folds), 2, 3)
    # Expected fraction of light at a uniformly sampled eligible time on the same nights.
    last = [y[(subject == person) & ~sparse][-59:] for person in np.unique(subject)]
    light_rate = np.array([(tail[tail >= 0] == 1).mean() for tail in last])
    for name, sessions in zip(("Original timestamps", "Change only + 30s delay"), replay.transpose(1, 0, 2)):
        outcomes, scored, correct = sessions.T
        print(f"{name}: coverage {scored.sum()/labelled:.2%}, accuracy {correct.sum()/scored.sum():.2%}")
        print(f"Random time on nights with scorable picks: {light_rate[outcomes >= 0].mean():.2%} light")
        print("Silent pick counts", dict(zip(["none", "unknown", "awake", "light", "deep", "REM"],
                                              np.bincount(outcomes + 2, minlength=6).tolist())))
    assert replay[:, 0, 1].sum() == valid.sum()
    assert replay[:, 0, 2].sum() == (y[valid] == scores[valid].argmax(1)).sum()


def serialize(model):
    mean, scale, a, b, c, d = model
    rows = [mean, scale, *np.column_stack((a.T, b)), *np.column_stack((c.T, d))]
    return "".join(" ".join(f"{value:.12g}" for value in row) + "\n" for row in rows)


def export(model, x, subject, java):
    weights = serialize(model)
    candidate = Path("build/offline/pulse-candidate.txt")
    candidate.write_text(weights)
    # Replay every window in the Kotlin runtime before replacing the bundled weights.
    buf = io.StringIO()
    for i, row in enumerate(x):
        if i and subject[i] != subject[i - 1]:
            buf.write("-\n")
        buf.write((" ".join(map(str, row)) if np.isfinite(row[0]) else "-") + "\n")
    result = subprocess.run([*java, "verify", candidate], input=buf.getvalue(), text=True,
                            check=True, capture_output=True)
    actual = np.array([[float(v) for v in row.split()] for row in result.stdout.splitlines() if row != "-"])
    expected = predict(model, x, subject)[np.isfinite(x[:, 0])]
    np.testing.assert_allclose(actual, expected, atol=1e-8, rtol=0)
    Path("wear/src/main/assets/pulse-v1.txt").write_text(weights)
    print(f"Kotlin inference parity passed for {len(actual)} windows. Exported pulse-v1.txt")


if __name__ == "__main__":
    archive, classpath = sys.argv[1:]
    java = ["java", "-cp", classpath, "PulseStudyKt"]
    data = np.loadtxt(io.BytesIO(subprocess.check_output([*java, archive])))
    subject, y, x = data[:, 0].astype(int), data[:, 2].astype(int), data[:, 3:]
    sparse = data[:, 1].astype(bool)
    with TemporaryDirectory(dir="build/offline") as tmp:
        evaluate(x, y, subject, sparse, Path(tmp), java, archive)
    train = (y >= 0) & np.isfinite(x[:, 0])
    export(fit(x[train], y[train]), x, 2 * subject + sparse, java)
