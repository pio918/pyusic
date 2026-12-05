---
name: core-tests
description: Esegue i test Python del core e il controllo di isolamento (nessuna dipendenza di UI nel core).
---
Dalla radice del repo: `.venv/bin/python -m pytest -q`. Riporta il numero di test e gli eventuali fallimenti con il messaggio reale.
Se `tests/test_core_isolation.py` fallisce, il core ha importato una libreria di UI/audio: correggi l'import, non il test.
