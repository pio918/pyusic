"""The core (session, youtube, playqueue...) must import with no UI or imaging library: Android has none of them."""
import subprocess
import sys

CORE = ["pyusic.core.session", "pyusic.core.youtube", "pyusic.core.playqueue", "pyusic.core.sleep", "pyusic.core.history", "pyusic.core.reasons", "pyusic.core.api"]


def test_core_modules_import_without_ui_libraries():
    code = (
        "import sys\n"
        "for m in ('numpy','PIL','rich','textual','textual_image'): sys.modules[m] = None\n"
        + "".join(f"import {m}\n" for m in CORE)
    )
    r = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True)
    assert r.returncode == 0, r.stderr[-600:]
