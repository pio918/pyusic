# Pyusic

Lettore musicale YouTube personale: TUI Linux (Textual + mpv) e app Android (Kotlin/Compose + Chaquopy), con un core Python
condiviso. Uso personale e test, nessuna distribuzione. Lingua dell'utente: italiano (risposte e documenti in italiano;
codice, identificatori e commit in inglese; l'interfaccia dell'app è in inglese con traduzione italiana).

## Struttura
- `pyusic/core/` — logica senza UI (session, youtube, playqueue, sleep, history, reasons, api, ytdlp_api). Condiviso da TUI e Android.
- `pyusic/linux/` — mpv, visualizzatore PipeWire, controllo. `pyusic/tui/` — app Textual, copertine, aiuto.
- `android/` — app Kotlin/Compose. `stagePython` copia `pyusic/core` nell'APK in fase di build (non duplicare il codice).
- `tests/` — pytest (145 test). `docs/` — piani e design: `PLAN-ANDROID.md` (fonte di verità del lavoro mobile, vedi "Fase 3b"),
  `PLAN-FASE-3B.md` (piano di esecuzione con onde e agenti), `ROADMAP-MOBILE.md` (feedback UI e idee future: statistiche, backup, home), `DESIGN-ANDROID.md` (UI), `PLAN.md` e `PLAN-403.md` (storico TUI).

## Regole
- Il repo è la fonte di verità: verifica i rischi tecnici con una prova prima di costruire, e aggiorna `docs/PLAN-ANDROID.md`
  con l'esito (decisioni, cosa resta).
- `pyusic/core` non importa mai numpy/PIL/rich/textual/mpv (lo controlla `tests/test_core_isolation.py`). Ogni funzione nuova
  del core ha un test; la TUI deve restare funzionante.
- `library.json` ha `schema_version`, `device_id`, `modified`; le chiavi sconosciute si preservano. Le modifiche al formato sono
  retrocompatibili.
- Android: nessuna stringa visibile scritta nel codice (vanno in `res/values*/strings.xml`); nessuna emoji né icone Material (eccezione voluta: lo stile "Classico", terzo stile opzionale con font di sistema e schede arrotondate; Pure e Soft restano TUI)
  "da emoticon": stile TUI (monospazio, glifi testuali, bordi sottili). Dimensione minima del bersaglio tocco 48 dp.
- Mai `git push`, merge o rebase senza richiesta esplicita. Commit piccoli, uno per passo. Branch attuale: `feature/core-android-prep`.
- Non toccare `~/.config/pyusic/library.json` (libreria reale del PC): per i test sul telefono si copia, non si modifica.
- Sul telefono: non inviare tasti media o intent che possano disturbare altre app; prima controlla chi è la sessione media attiva
  (`adb shell dumpsys media_session`). Android 15 nega il focus audio se l'app non è in primo piano e sbloccata.

## Comandi
- Test core: `.venv/bin/python -m pytest -q` (dalla radice).
- Prova reale yt-dlp: `PYTHONPATH=.:$(which yt-dlp) python3 ...` (yt-dlp di sistema è uno zipapp).
- Build Android: `cd android && ./gradlew assembleDebug` (per i test: debuggable, `run-as` e intent di debug). Release pubblica: `./gradlew assembleRelease`
  (non debuggable, senza intent di debug, firmata con la STESSA chiave di debug in `~/.config/.android/debug.keystore`: con un'altra chiave gli aggiornamenti
  non si installano e i dati andrebbero persi). Una debug si installa sopra una release con `adb install -r` (stessa firma). Aumentare `versionCode` a ogni release.
- Sicurezza (verificata 2026-12-06): il servizio di riproduzione accetta solo l'app e i controller fidati di sistema; la release non è debuggable.
- `adb`: `~/Android/Sdk/platform-tools/adb` (non è nel PATH). Log dell'app: tag `PYUSIC`. Intent di debug: `DebugIntents.kt` (solo build debug).
- Pacchetto app: `com.pyusic.app`. Versioni bloccate: AGP 8.13.2, Gradle 8.13, Kotlin 2.2.21, Compose BOM 2025.10.01, Media3 1.11.1,
  Chaquopy 17.2.0 (Python 3.14). Non aggiornarle senza motivo.

## Agenti (`.claude/agents/`) e skill (`.claude/skills/`)
- `android-ui` — progetto e implementazione della UI Compose in stile TUI-touch; legge `DESIGN-ANDROID.md`.
- `core-python` — modifiche al core condiviso con test, senza rompere la TUI né l'isolamento.
- `android-verify` — verifica sul telefono via adb (installazione, log, schermate, dumpsys), senza modificare il codice.
- Skill: `/android-install` (build + installa + avvia), `/android-verify` (checklist su dispositivo), `/core-tests` (test e controllo isolamento).
