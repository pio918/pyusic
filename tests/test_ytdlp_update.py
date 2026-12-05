import hashlib
import io
import json
import os
import sys
import zipfile

import pytest

import pyusic.core.ytdlp_update as yu


def make_zip(version="2026.03.17"):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        z.writestr("yt_dlp/version.py", f"__version__ = '{version}'\n")
        z.writestr("yt_dlp/__init__.py", "")
    return buf.getvalue()


class Net:
    def __init__(self, blob, sums=None, fail_on=None, truncate=False):
        self.blob = blob
        self.sums = sums if sums is not None else f"{hashlib.sha256(blob).hexdigest()}  yt-dlp\n"
        self.fail_on, self.truncate, self.calls = fail_on, truncate, []

    def __call__(self, url):
        self.calls.append(url)
        if self.fail_on and url.endswith(self.fail_on):
            raise ConnectionError("interrupted")
        if url.endswith("SHA2-256SUMS"):
            return self.sums.encode()
        return self.blob[: len(self.blob) // 2] if self.truncate else self.blob


def listing(base):
    return sorted(n for n in os.listdir(base) if n != "state.json")


def test_update_ok(tmp_path):
    probed = []
    r = yu.update(str(tmp_path), Net(make_zip()), probed.append, now=100)
    assert r == {"ok": True, "updated": True, "version": "2026.03.17", "error": None}
    p = tmp_path / "2026.03.17" / "yt-dlp"
    assert p.is_file() and probed == [str(p)]
    assert yu.status(str(tmp_path))["active"] == "2026.03.17"
    assert json.loads((tmp_path / "state.json").read_text())["checked_at"] == 100
    assert not list(tmp_path.rglob("*.tmp"))


def test_wrong_hash(tmp_path):
    n = Net(make_zip(), sums="0" * 64 + "  yt-dlp\n")
    r = yu.update(str(tmp_path), n, lambda p: True, now=5)
    assert not r["ok"] and "mismatch" in r["error"]
    assert listing(tmp_path) == [] and yu.current_version(str(tmp_path)) is None


def test_missing_line(tmp_path):
    n = Net(make_zip(), sums=f"{'a' * 64}  yt-dlp_linux\n")
    r = yu.update(str(tmp_path), n, lambda p: True, now=5)
    assert not r["ok"] and listing(tmp_path) == []
    assert yu.status(str(tmp_path))["last_error"]


@pytest.mark.parametrize("fail_on,truncate", [("yt-dlp", False), ("SHA2-256SUMS", False), (None, True)])
def test_interrupted_download(tmp_path, fail_on, truncate):
    n = Net(make_zip(), fail_on=fail_on, truncate=truncate)
    r = yu.update(str(tmp_path), n, lambda p: True, now=5)
    assert not r["ok"] and listing(tmp_path) == []


def test_probe_failure_rolls_back(tmp_path):
    base = str(tmp_path)
    assert yu.update(base, Net(make_zip("2026.03.17")), lambda p: True, now=1)["ok"]
    r = yu.update(base, Net(make_zip("2026.04.01")), lambda p: False, now=2)
    assert not r["ok"] and yu.current_version(base) == "2026.03.17"
    assert listing(tmp_path) == ["2026.03.17"]

    def boom(p):
        raise RuntimeError("extract failed")
    assert not yu.update(base, Net(make_zip("2026.04.02")), boom, now=3)["ok"]
    assert listing(tmp_path) == ["2026.03.17"] and yu.status(base)["active"] == "2026.03.17"


def test_daily_interval():
    assert yu.check_due({}, 1000)
    assert not yu.check_due({"checked_at": 1000}, 1000 + 86399)
    assert yu.check_due({"checked_at": 1000}, 1000 + 86400)
    assert yu.check_due({"checked_at": 1000}, 10)  # clock went back
    assert not yu.check_due({"checked_at": 0}, 100, interval=1000)


def test_max_two_versions(tmp_path):
    base = str(tmp_path)
    for i, v in enumerate(["2026.01.01", "2026.02.01", "2026.03.01"]):
        assert yu.update(base, Net(make_zip(v)), lambda p: True, now=i)["updated"]
    assert listing(tmp_path) == ["2026.02.01", "2026.03.01"]
    s = json.loads((tmp_path / "state.json").read_text())
    assert (s["active"], s["previous"]) == ("2026.03.01", "2026.02.01")


def test_same_version_noop_and_downgrade_refused(tmp_path):
    base = str(tmp_path)
    yu.update(base, Net(make_zip("2026.03.01")), lambda p: True, now=1)
    assert yu.update(base, Net(make_zip("2026.03.01")), lambda p: True, now=2)["updated"] is False
    r = yu.update(base, Net(make_zip("2025.01.01")), lambda p: True, now=3)
    assert not r["ok"] and yu.current_version(base) == "2026.03.01"


@pytest.mark.parametrize("bad", ["../../etc", "2026.3", "2026.03.17/../x", "latest", "2026.03.17-rc", ""])
def test_malformed_version_rejected(tmp_path, bad):
    base = tmp_path / "b"
    r = yu.update(str(base), Net(make_zip(bad)), lambda p: True, now=1)
    assert not r["ok"] and listing(base) == []
    assert not (tmp_path / "etc").exists()


def test_not_a_zip_rejected(tmp_path):
    r = yu.update(str(tmp_path), Net(b"#!/bin/sh\nrm -rf /\n"), lambda p: True, now=1)
    assert not r["ok"] and listing(tmp_path) == []


@pytest.fixture
def clean_path():
    saved, mods = list(sys.path), dict(sys.modules)
    yield
    sys.path[:] = saved
    for k in [k for k in sys.modules if k.startswith("yt_dlp") and k not in mods]:
        del sys.modules[k]
    sys.modules.update({k: v for k, v in mods.items() if k.startswith("yt_dlp")})
    yu._active_version = None


def test_activate_ok(tmp_path, clean_path):
    base = str(tmp_path)
    assert yu.activate(base) is None  # nothing downloaded: bundled yt-dlp stays
    yu.update(base, Net(make_zip()), lambda p: True, now=1)
    sys.modules["yt_dlp"] = object()
    p = yu.activate(base)
    assert p == str(tmp_path / "2026.03.17" / "yt-dlp") and sys.path[0] == p
    assert "yt_dlp" in sys.modules and yu.current_version() == "2026.03.17"
    yu.activate(base, reload=True)
    assert "yt_dlp" not in sys.modules and sys.path.count(p) == 1


def test_activate_corrupt_file(tmp_path, clean_path):
    base = str(tmp_path)
    yu.update(base, Net(make_zip()), lambda p: True, now=1)
    before = list(sys.path)
    f = tmp_path / "2026.03.17" / "yt-dlp"
    good = f.read_bytes()
    f.write_bytes(good[:50])
    assert yu.activate(base) is None and sys.path == before
    f.write_bytes(good + b"x")  # tampered: hash differs
    assert yu.activate(base) is None
    f.unlink()
    assert yu.activate(base) is None
    (tmp_path / "state.json").write_text("{not json")
    assert yu.activate(base) is None and yu.status(base)["active"] is None


def test_activate_rejects_tampered_state_version(tmp_path, clean_path):
    (tmp_path / "state.json").write_text(json.dumps({"active": "../../x"}))
    assert yu.activate(str(tmp_path)) is None


def test_status_reports_error(tmp_path):
    yu.update(str(tmp_path), Net(make_zip(), fail_on="yt-dlp"), None, now=42)
    s = yu.status(str(tmp_path))
    assert s["checked_at"] == 42 and "ConnectionError" in s["last_error"] and s["active"] is None
