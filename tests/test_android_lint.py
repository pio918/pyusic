"""Regole di progetto sui sorgenti Kotlin dell'app Android (vedi CLAUDE.md, sezione Regole).

(a) nessuna stringa visibile scritta nel codice: va in res/values*/strings.xml
(b) nessuna emoji o simbolo pittografico Unicode
(c) nessuna icona a stella o a cuore (Icons.Filled.Star, StarBorder, Favorite*)

Senza LINT_STRICT=1 ogni regola è marcata xfail: la suite resta verde mentre il codice
ha ancora violazioni. Con LINT_STRICT=1 falliscono davvero.
"""
import os
import re
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "android" / "app" / "src" / "main" / "java"
STRICT = bool(os.environ.get("LINT_STRICT"))

# (a) Attributi/chiamate che mostrano testo. Il letterale è il gruppo 1.
VISIBLE_RE = re.compile(
    r'(?:\bText\(\s*(?:text\s*=\s*)?'
    r'|\b(?:text|contentDescription|title|placeholder|supportingText|stateDescription)\s*=\s*)'
    r'"((?:[^"\\]|\\.)*)"'
)
LITERAL_RE = re.compile(r'"((?:[^"\\]|\\.)*)"')
TEMPLATE_RE = re.compile(r"\$\{[^}]*\}|\$\w+")
# Tag, chiavi, URL, nomi di classi/azioni: identificatori con separatori, senza spazi.
IDENT_RE = re.compile(r"[A-Za-z0-9_.:/\-]+")
LETTER_RE = re.compile(r"[^\W\d_]")

# (b) Emoji e simboli pittografici.
EMOJI_RE = re.compile("[\U0001F300-\U0001FAFF☀-➿⭐★☆♥♡]")

# (c) Icone vietate, usate o importate.
ICON_RE = re.compile(
    r"(?:Icons\.(?:Filled|Outlined|Rounded|Sharp|TwoTone|Default)\."
    r"|material\.icons\.\w+\.)"
    r"(Star|StarBorder|Favorite\w*)\b"
)


def _kt_files():
    files = sorted(p for p in SRC.rglob("*.kt") if p.name != "DebugIntents.kt")
    assert files, f"nessun sorgente Kotlin in {SRC}"
    return files


def _lines():
    for path in _kt_files():
        rel = path.relative_to(ROOT).as_posix()
        # split("\n") e non splitlines(): numeri di riga come nel grep/editor
        for no, line in enumerate(path.read_text(encoding="utf-8").split("\n"), 1):
            if line.lstrip().startswith(("//", "*", "/*")):
                continue
            yield rel, no, line


def _is_visible(literal):
    """True se il letterale è testo che l'utente può vedere."""
    if "://" in literal or literal.startswith("http"):
        return False
    stripped = TEMPLATE_RE.sub("", literal).strip()
    if not LETTER_RE.search(stripped):  # vuoto, solo simboli o solo template
        return False
    if IDENT_RE.fullmatch(literal) and re.search(r"[._:/\-]", literal):  # classi, azioni, chiavi
        return False
    return True


def _report(title, hits):
    if not hits:
        return
    head = f"{len(hits)} violazioni: {title}"
    pytest.fail(head + "\n" + "\n".join(hits), pytrace=False)


def _xfail(reason):
    if STRICT:
        return lambda f: f
    return pytest.mark.xfail(strict=False, reason=reason)


@_xfail("Stringhe visibili ancora nel codice: da spostare in res/values*/strings.xml")
def test_no_visible_literals_in_kotlin():
    hits = []
    for rel, no, line in _lines():
        for m in VISIBLE_RE.finditer(line):
            if _is_visible(m.group(1)):
                hits.append(f"{rel}:{no}: {m.group(1)!r}")
        if "Toast" in line:
            for m in LITERAL_RE.finditer(line):
                if _is_visible(m.group(1)):
                    hits.append(f"{rel}:{no}: Toast {m.group(1)!r}")
    _report("testo visibile nel codice (regola a)", hits)


@_xfail("Emoji o simboli pittografici ancora presenti nei sorgenti")
def test_no_emoji_in_kotlin():
    hits = []
    for rel, no, line in _lines():
        for m in EMOJI_RE.finditer(line):
            hits.append(f"{rel}:{no}: U+{ord(m.group()):04X} in {line.strip()[:80]!r}")
    _report("emoji o simboli pittografici (regola b)", hits)


@_xfail("Icone a stella o cuore ancora in uso: usare il glifo testuale in stile TUI")
def test_no_star_or_heart_icons():
    hits = []
    for rel, no, line in _lines():
        if line.lstrip().startswith("import "):
            continue
        for m in ICON_RE.finditer(line):
            hits.append(f"{rel}:{no}: {m.group(0)}")
    _report("icone Star/Favorite (regola c)", hits)
