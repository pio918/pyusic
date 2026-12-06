import errno
import threading
import time

from pyusic.core.download import Cancelled, Downloads, DISK_FULL
from pyusic.core.youtube import Track


def T(i):
    return Track(i, "Title " + i, "Chan", 100)


def fake(content=b"x" * 10, fail=None):
    calls = []

    def dl(vid, folder, cancelled=None):
        calls.append(vid)
        if fail and vid in fail:
            raise fail[vid]
        p = folder / (vid + ".m4a")
        p.write_bytes(content)
        return p
    dl.calls = calls
    return dl


def test_download_and_index(tmp_path):
    d = Downloads(tmp_path, fake())
    seen = []
    assert d.download([T("a"), T("b")], progress=lambda *a: seen.append(a)) == (2, 0)
    assert set(d.index()) == {"a", "b"} and d.path_for("a") == tmp_path / "a.m4a" and d.path_for("z") is None
    assert d.state("a") == "done" and d.state("z") == "absent"
    assert seen[-1] == (2, 0, 2)
    m = d.meta("a")
    assert m["title"] == "Title a" and m["size"] == 10 and m["duration"] == 100 and "added" in m
    # a new instance rebuilds the index from disk, also without index.json
    (tmp_path / "index.json").unlink()
    d2 = Downloads(tmp_path, fake())
    assert set(d2.index()) == {"a", "b"} and d2.meta("a")["size"] == 10
    (tmp_path / "c.opus").write_bytes(b"1")
    assert "c" in d2.index()


def test_parallel_max_three(tmp_path):
    lock, cur, peak = threading.Lock(), [0], [0]

    def dl(vid, folder, cancelled=None):
        with lock:
            cur[0] += 1
            peak[0] = max(peak[0], cur[0])
        time.sleep(0.05)
        with lock:
            cur[0] -= 1
        p = folder / (vid + ".m4a")
        p.write_bytes(b"x")
        return p
    d = Downloads(tmp_path, dl)
    assert d.download([T(str(i)) for i in range(9)]) == (9, 0)
    assert peak[0] == 3


def test_already_present_skipped(tmp_path):
    (tmp_path / "a.m4a").write_bytes(b"old")
    f = fake()
    d = Downloads(tmp_path, f)
    assert d.download([T("a"), T("b"), T("b")]) == (1, 0)
    assert f.calls == ["b"] and (tmp_path / "a.m4a").read_bytes() == b"old"


def test_error_then_resume(tmp_path):
    d = Downloads(tmp_path, fake(fail={"b": RuntimeError("ERROR: Video unavailable")}))
    assert d.download([T("a"), T("b"), T("c")]) == (2, 1)
    assert d.state("b") == "error" and d.error("b") == "video unavailable" and d.state("a") == "done"
    f = fake()
    d2 = Downloads(tmp_path, f)  # restart: only the missing one is fetched
    d2.download([T("a"), T("b"), T("c")])
    assert f.calls == ["b"] and d2.state("b") == "done" and d2.error("b") is None


def test_orphan_part_removed(tmp_path):
    (tmp_path / "a.m4a.part").write_bytes(b"half")
    (tmp_path / "b.m4a").write_bytes(b"ok")
    d = Downloads(tmp_path, fake())
    assert not (tmp_path / "a.m4a.part").exists()
    assert set(d.index()) == {"b"} and d.state("a") == "absent"


def test_part_renamed_only_on_success(tmp_path):
    def dl(vid, folder, cancelled=None):
        p = folder / (vid + ".m4a.part")
        p.write_bytes(b"data")
        if vid == "bad":
            raise RuntimeError("boom")
        return p
    d = Downloads(tmp_path, dl)
    assert d.download([T("ok"), T("bad")]) == (1, 1)
    assert (tmp_path / "ok.m4a").exists() and not list(tmp_path.glob("*.part")) and d.state("bad") == "error"


def test_cancel(tmp_path):
    started = threading.Event()

    def dl(vid, folder, cancelled=None):
        started.set()
        for _ in range(300):
            if cancelled():
                (folder / (vid + ".m4a.part")).write_bytes(b"h")
                raise Cancelled()
            time.sleep(0.01)
        raise AssertionError("not cancelled")
    d = Downloads(tmp_path, dl)
    res = []
    th = threading.Thread(target=lambda: res.append(d.download([T(str(i)) for i in range(6)])))
    th.start()
    assert started.wait(2)
    d.cancel()
    th.join(5)
    assert res == [(0, 0)] and not d.index() and not list(tmp_path.glob("*.part"))
    assert all(d.state(str(i)) == "absent" for i in range(6))


def test_remove_and_used_bytes(tmp_path):
    d = Downloads(tmp_path, fake(content=b"x" * 7))
    d.download([T("a"), T("b")])
    assert d.used_bytes() == 14
    assert d.remove("a") and not d.remove("a") and d.state("a") == "absent" and d.used_bytes() == 7
    assert "a" not in Downloads(tmp_path, fake())._meta
    assert d.remove_all() == 1 and d.index() == {} and d.used_bytes() == 0


def test_disk_full_only_fails_that_track(tmp_path):
    d = Downloads(tmp_path, fake(fail={"b": OSError(errno.ENOSPC, "No space left on device")}))
    assert d.download([T("a"), T("b"), T("c")]) == (2, 1)
    assert d.state("b") == "error" and d.error("b") == DISK_FULL
    assert d.state("a") == d.state("c") == "done"


def test_empty_file_is_an_error(tmp_path):
    d = Downloads(tmp_path, fake(content=b""))
    assert d.download([T("a")]) == (0, 1) and d.state("a") == "error"
