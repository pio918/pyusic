"""Controlli sulle traduzioni Android: res/values/ (inglese) contro res/values-it/ (italiano).

Per ogni strings_*.xml in values/:
- esiste il file corrispondente in values-it/;
- stesso insieme di chiavi (<string> e <plurals>), senza chiavi in più o in meno;
- stessi segnaposto (%N$s / %N$d) per ogni chiave, con lo stesso numero e ordine;
- XML ben formato.
"""
import re
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

import pytest

RES = Path(__file__).resolve().parent.parent / "android" / "app" / "src" / "main" / "res"
EN_DIR = RES / "values"
IT_DIR = RES / "values-it"

PLACEHOLDER_RE = re.compile(r"%(\d+\$)?[sd]")

EN_FILES = sorted(EN_DIR.glob("strings_*.xml"))


def _parse(path):
    """Ritorna {nome: (tipo, [testi])} per ogni <string> e <plurals> del file."""
    root = ET.parse(path).getroot()
    out = {}
    for el in root:
        name = el.get("name")
        if name is None:
            continue
        if el.tag == "string":
            out[name] = ("string", [el.text or ""])
        elif el.tag == "plurals":
            out[name] = ("plurals", [(item.get("quantity"), item.text or "") for item in el])
    return out


def _texts(entry):
    kind, data = entry
    if kind == "string":
        return data
    return [text for _, text in data]


def _placeholders(entry):
    """Multiset dei segnaposto di una chiave (tutti i testi, per i plurali tutti gli item)."""
    tokens = []
    for text in _texts(entry):
        tokens.extend(m.group(0) for m in PLACEHOLDER_RE.finditer(text))
    return Counter(tokens)


def test_en_files_present():
    assert EN_FILES, f"nessun strings_*.xml in {EN_DIR}"


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_it_file_exists(en_path):
    assert (IT_DIR / en_path.name).is_file(), f"manca {IT_DIR / en_path.name}"


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_xml_well_formed(en_path):
    it_path = IT_DIR / en_path.name
    if not it_path.is_file():
        pytest.skip("file italiano mancante (coperto da test_it_file_exists)")
    for path in (en_path, it_path):
        try:
            ET.parse(path)
        except ET.ParseError as exc:
            pytest.fail(f"XML non valido in {path}: {exc}")


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_same_keys(en_path):
    it_path = IT_DIR / en_path.name
    if not it_path.is_file():
        pytest.skip("file italiano mancante (coperto da test_it_file_exists)")
    en_keys = set(_parse(en_path))
    it_keys = set(_parse(it_path))
    missing = sorted(en_keys - it_keys)
    extra = sorted(it_keys - en_keys)
    assert not missing and not extra, f"chiavi mancanti: {missing}; chiavi in più: {extra}"


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_same_types(en_path):
    it_path = IT_DIR / en_path.name
    if not it_path.is_file():
        pytest.skip("file italiano mancante (coperto da test_it_file_exists)")
    en = _parse(en_path)
    it = _parse(it_path)
    diff = [k for k in en if k in it and en[k][0] != it[k][0]]
    assert not diff, f"tipo diverso (string/plurals) per: {diff}"


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_same_placeholders(en_path):
    it_path = IT_DIR / en_path.name
    if not it_path.is_file():
        pytest.skip("file italiano mancante (coperto da test_it_file_exists)")
    en = _parse(en_path)
    it = _parse(it_path)
    bad = {}
    for key in en:
        if key not in it:
            continue
        en_ph = _placeholders(en[key])
        it_ph = _placeholders(it[key])
        if en_ph != it_ph:
            bad[key] = (dict(en_ph), dict(it_ph))
    assert not bad, f"segnaposto diversi: {bad}"


@pytest.mark.parametrize("en_path", EN_FILES, ids=lambda p: p.name)
def test_plurals_have_one_and_other(en_path):
    it_path = IT_DIR / en_path.name
    if not it_path.is_file():
        pytest.skip("file italiano mancante (coperto da test_it_file_exists)")
    it = _parse(it_path)
    bad = {}
    for key, entry in it.items():
        if entry[0] != "plurals":
            continue
        quantities = {q for q, _ in entry[1]}
        if not {"one", "other"} <= quantities:
            bad[key] = sorted(quantities)
    assert not bad, f"plurali senza one/other: {bad}"
