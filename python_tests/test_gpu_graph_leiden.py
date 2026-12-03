"""gpu_graph_leiden.py helpers that run without a GPU: neighbor checks, the
out-of-memory classifier and the independent modularity check."""

import importlib
import sys

import numpy as np
import pytest
from scipy import sparse as sp

from conftest import SCRIPTS_DIR

sys.path.insert(0, str(SCRIPTS_DIR))
ggl = importlib.import_module("gpu_graph_leiden")
sys.path.remove(str(SCRIPTS_DIR))


def _knn(n=20, k=4):
    idx = np.array([[i] + [(i + j) % n for j in range(1, k)] for i in range(n)])
    dist = np.tile(np.arange(k, dtype=np.float32), (n, 1))
    return idx, dist


def _set(a, where, value):
    a = a.copy()
    a[where] = value
    return a


def test_a_valid_neighbor_result_passes():
    idx, dist = _knn()
    ggl.check_knn(idx, dist, 20, 4, self_first=True)


@pytest.mark.parametrize(
    "spoil, message",
    [
        (lambda i, d: (i[:, :3], d[:, :3]), r"expected \(20, 4\)"),
        (lambda i, d: (np.roll(i, 1, axis=1), d), "its own first neighbor"),
        (lambda i, d: (_set(i, (3, 2), 20), d), "outside"),
        (lambda i, d: (i, np.where(d == 2, np.nan, d)), "non-finite"),
    ],
)
def test_a_broken_neighbor_result_is_refused(spoil, message):
    idx, dist = spoil(*_knn())
    with pytest.raises(ValueError, match=message):
        ggl.check_knn(idx, dist, 20, 4, self_first=True)


def test_brute_force_need_not_put_self_first():
    idx, dist = _knn()
    ggl.check_knn(np.roll(idx, 1, axis=1), dist, 20, 4, self_first=False)


@pytest.mark.parametrize(
    "text",
    [
        "cupy.cuda.memory.OutOfMemoryError: Out of memory allocating 1,024 bytes",
        "MemoryError: std::bad_alloc: out_of_memory: CUDA error at: rmm/mr/device",
        "RuntimeError: RAFT failure: cudaErrorMemoryAllocation",
    ],
)
def test_cuda_out_of_memory_texts_are_recognized(text):
    assert ggl.is_cuda_oom(text)


@pytest.mark.parametrize(
    "text",
    [
        "ValueError: cuGraph holds 9 vertices for a 10-cell graph",
        "numpy.core._exceptions._ArrayMemoryError: Unable to allocate 3 GiB",
        "",
        None,
    ],
)
def test_other_failures_are_not_out_of_memory(text):
    assert not ggl.is_cuda_oom(text)


def test_modularity_matches_igraph():
    ig = pytest.importorskip("igraph")
    rng = np.random.RandomState(1)
    n = 300
    dense = sp.random(n, n, density=0.03, random_state=rng, dtype=np.float32)
    upper = sp.triu(dense, k=1).tocsr()
    sym = (upper + upper.T).tocsr()
    labels = rng.randint(0, 5, size=n)
    coo = upper.tocoo()
    g = ig.Graph(n=n, edges=list(zip(coo.row.tolist(), coo.col.tolist())))
    for res in (0.5, 1.0):
        want = g.modularity(labels.tolist(), weights=coo.data.tolist(), resolution=res)
        assert ggl.modularity(sym, labels, res) == pytest.approx(want, abs=1e-6)


def test_a_negative_modularity_is_degenerate_even_when_cugraph_reports_positive(
    tmp_path, monkeypatch
):
    """cuGraph 26.10 sometimes returns only the inside-weight share (no resolution
    term), which is never negative; the degenerate check must use the recomputed
    modularity."""
    import json
    import types

    n = 10
    block = np.ones((5, 5), dtype=np.float32) - np.eye(5, dtype=np.float32)
    csr = sp.block_diag([block, block]).tocsr().astype(np.float32)
    labels = np.arange(n) % 2  # cuts across both cliques
    assert ggl.modularity(csr, labels, 1.0) < 0
    inside_share = 0.95  # what cuGraph reports in the faulty case

    fake_plc = types.SimpleNamespace(
        leiden=lambda *a: (np.arange(n), labels.astype(np.int32), inside_share)
    )
    fake_cp = types.SimpleNamespace(asnumpy=np.asarray)
    monkeypatch.setitem(sys.modules, "pylibcugraph", fake_plc)
    monkeypatch.setitem(sys.modules, "cupy", fake_cp)
    monkeypatch.setattr(ggl, "cugraph_graph", lambda c: (None, None))
    sp.save_npz(tmp_path / "connectivities.npz", csr)
    (tmp_path / "params.json").write_text(json.dumps({"seed": 1, "resolutions": [1.0]}))

    assert ggl.leiden_stage(str(tmp_path), "device") == 0
    row = json.loads((tmp_path / "leiden_meta.json").read_text())["resolutions"][0]
    assert row["modularity"] == pytest.approx(inside_share)
    assert row["modularity_check"] < 0
    assert row["degenerate"] is True
