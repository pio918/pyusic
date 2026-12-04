# Piano allineato — core condiviso e app Android

Branch: `feature/core-android-prep` (da `main` @ `d93825c`). Data: 2026-12-04.
Stato: Fase 1 **conclusa, cancello superato**. Fase 2 **fatta** (vedi "Esito Fase 2"). Fase 3 **MVP fatto e provato su telefono** (vedi "Esito Fase 3"). Scelte di Fase 0 prese dall'utente: Kotlin nativo, `android/` nella stessa repo, JSON dietro `Store`, **nessuna distribuzione: solo uso personale e test**.

Questo documento unisce l'analisi fatta sul codice reale con il report di un altro modello (brainstorming senza accesso
alla repo). Dove i due divergono vale il codice.

## Regole di ingaggio

1. **Linux non si tocca nel comportamento.** Cancello di regressione: i 128 test attuali restano verdi a ogni commit,
   più una prova a mano della TUI prima di ogni merge.
2. **Estrarre, non riscrivere.** La logica che funziona si sposta in moduli indipendenti dalla UI, un passo per commit.
3. **Il core non conosce UI né sistema operativo.** Tutto ciò che è di piattaforma sta dietro un'interfaccia (porta).
4. **Nessun servizio proprietario obbligatorio**, tutto locale sul dispositivo.
5. **Si misura prima di decidere.** Le ipotesi su Android (yt-dlp, JavaScript, ExoPlayer, 403) si verificano con una prova
   a tempo, non si assumono.

## Fatti verificati sul codice (base del piano)

| Parte | Righe | Stato |
|---|---|---|
| `playqueue.py`, `sleep.py`, `history.py` (cronologia delle **ricerche**) | 221 | indipendenti, testati |
| `youtube.py` | 577 | quasi indipendente: dipende dal binario `yt-dlp`, dai percorsi XDG fissi (costanti di modulo) e da PIL per le copertine |
| `player.py` (mpv via socket Unix), `viz.py` (PipeWire, solo visualizzatore), `control.py` (socket Unix) | 799 | legati a Linux |
| `app.py`, classe `Pyusic` | ~1000 | 85 metodi, 51 (~680 righe) mescolano logica e chiamate Textual: è il "cervello" |
| `library.json` | — | **senza versione di schema, senza timestamp, senza id dispositivo** |

Dipendenze davvero necessarie al core: libreria standard e yt-dlp. Numpy serve solo a `viz.py`, Pillow solo alle copertine
(il core può restituire URL), Textual/Rich solo alla TUI.

FFmpeg serve soltanto a: download (m4a, tag, copertina), copertina incorporata dei file locali, `ffprobe` per i tag dei file
locali. La riproduzione non lo richiede.

## Fase 0 — Decisioni aperte (all'utente)

| Decisione | Mia raccomandazione |
|---|---|
| UI Android: Kotlin nativo o Flutter | Kotlin: con Flutter il percorso è Dart → canale piattaforma → Kotlin → Python, due ponti per posizione e stato che cambiano ogni secondo, e Media3 vive comunque in Kotlin. Flutter resta possibile (il core è indipendente dalla UI); se lo si sceglie, la prova di fattibilità deve misurare quel costo. |
| Dove sta il codice Android | stesso repository, cartella `android/`, core come package Python consumato da Chaquopy |
| Persistenza Android | JSON dietro un'interfaccia `Store`, non un database: i volumi sono piccoli. Si rivaluta solo se serve davvero. |
| Distribuzione | da verificare prima di investire: le norme di Google Play sui contenuti YouTube e sul download sono restrittive; possibile distribuzione fuori dallo store |

## Fase 1 — Prova di fattibilità su Android (tempo massimo: mezza giornata, codice usa-e-getta fuori da `pyusic/`)

Obiettivo: sapere se l'idea regge **prima** di rifattorizzare. Serve Android SDK/ADB e il telefono collegato.

- **S1 — yt-dlp sotto Chaquopy.** Estrarre `avsrEtGEZ5g` (URL con `spc`) e `UwwNcjxzXi0` (senza). Verificare quale runtime
  JavaScript è disponibile: nel log di yt-dlp i provider sono bun, deno, node (usato qui), quickjs; il pacchetto Python con gli
  script del solver c'è, manca l'esecutore. **Esito che cambia il piano:** se nessun runtime funziona, l'estrazione passa a
  un altro adattatore (es. NewPipeExtractor in Kotlin) dietro la stessa interfaccia `Catalog`.
- **S2 — ExoPlayer con URL e user-agent risolti.** Provare Opus diretto e HLS, con e senza `spc`. Non sappiamo se il 403 si
  presenta anche su ExoPlayer: su Linux è deterministico per mpv (7 su 7 con `spc`) ma la causa non è spiegata (nemmeno curl con
  gli header di yt-dlp passava). Misurare anche la ripresa dopo interruzione e la riproduzione in background.
- **S3 — Chiamata Python → Kotlin minima** e dimensione dell'APK con yt-dlp dentro.
- **Cancello:** se S1 o S2 falliscono senza rimedio, si ferma e si ridecide prima di toccare la TUI.

### Esito Fase 1 (2026-12-04, POCO F5, Android 15, arm64)

Progetto usa-e-getta in `~/Work/pyusic-spike/` (fuori dalla repo): Chaquopy 17.2.0 con **Python 3.14**, AGP 8.13.2, Gradle 8.13,
Kotlin 2.2.21, Media3 1.11.1 (richiede `compileSdk` 36).

| Prova | Esito |
|---|---|
| S1 yt-dlp 2026.11.23 sotto Chaquopy | **Funziona**, 1,7-2,5 s per estrazione, senza nessun runtime JavaScript. Restituisce HLS (233/234) e diretti (139/140/249/250/251). Avviso di yt-dlp: l'estrazione senza JS è "deprecata". |
| S2 ExoPlayer, 9 video | **9 su 9** suonano, sia HLS sia Opus diretto **anche con `spc`** (in mpv su Linux davano 403). Pronto in 0,5-1,7 s. Il 403 quindi è specifico di mpv/ffmpeg, non di YouTube in sé. |
| S2 background | Servizio in primo piano `mediaPlayback`, notifica `transport` con 3 azioni, MediaSession con titolo e stato, tasti multimediali (pausa/play/successivo) a schermo spento, **passaggio automatico al brano successivo a schermo spento**, estrazioni Python in background durante la riproduzione. |
| S3 Python → Kotlin | Chiamata `getModule().callAttr()` con risultato JSON: banale. APK debug solo arm64: **30 MB**. |

Vincoli scoperti (da progettare nell'app vera):
- **Android 15 nega il focus audio a un'app non in primo piano** (`HardeningEnforcer: Focus request DENIED`): la prima riproduzione deve partire con l'app visibile; le riprese dopo interruzioni vanno gestite con cura.
- Un servizio avviato con `startForegroundService` che non riesce a diventare foreground viene ucciso dopo ~30 s (`ForegroundServiceDidNotStartInTimeException`): chiamare sempre `startForeground` o usare Media3 con una sessione già legata.
- Su Linux, senza runtime JS yt-dlp dà comunque HLS suonabile: il JS è un di più, non un blocco. Resta il rischio che yt-dlp tolga quel percorso: va tenuto aggiornabile (yt-dlp è un pacchetto pip dentro l'APK).
- Python di build e Python Android devono avere la stessa versione (qui 3.14, come sul PC).

**Cancello: superato.** Le scelte aperte della Fase 0 restano all'utente. La Fase 2 non è iniziata.

## Fase 2 — Core senza UI (si può fare in parallelo alla Fase 1, benefica anche per Linux)

Interfacce (porte) da definire:

| Porta | Cosa nasconde | Linux | Android |
|---|---|---|---|
| `Player` | riproduzione: `play(stream, user_agent, start, title)`, pausa, seek, volume; eventi di posizione, durata, fine, errore | mpv | Media3/ExoPlayer |
| `Catalog` | ricerca, radio, risoluzione Opus/HLS, `Track` | yt-dlp | yt-dlp (o altro estrattore, vedi S1) |
| `Paths` | config, cache, runtime | XDG | cartelle dell'app |
| `Store` | playlist, impostazioni, preferiti, brani morti, ripresa | JSON | JSON |
| Eventi del core | brano cambiato, posizione, notifica, coda cambiata, libreria cambiata | TUI | UI Android |

Passi, uno per commit, test verdi a ogni passo:

1. Percorsi iniettati: via le costanti di modulo `CONFIG_DIR`/`CACHE_DIR`/`MUSIC_ROOT`.
2. Copertine fuori dal core: il core restituisce URL, PIL resta nella TUI.
3. Classe `Session` (stato + comandi + eventi), migrata a fette: coda e avanzamento, scelta e fallback dello stream,
   prefetch, sleep, ripresa, preferiti e brani morti, ricerca e radio.
4. La TUI si iscrive agli eventi e diventa una vista sottile.
5. I test di logica passano da `test_ui.py` a test del core con un `Player` finto; restano pochi test della TUI.
6. `library.json` con `schema_version`, id dispositivo e timestamp di modifica, retrocompatibile (prerequisito del sync).
7. Divisione in package: `pyusic_core`, `pyusic_linux`, `pyusic_tui`.

Punto di partenza già esistente: `remote_command` e `publish_status` sono un abbozzo di interfaccia comandi/stato.

### Esito Fase 2 (2026-12-04, branch `feature/core-android-prep`)

| Passo | Stato |
|---|---|
| 1 Percorsi iniettati | fatto: `Store(config_dir, cache_dir)`; restano le costanti XDG come valori di default |
| 2 Copertine fuori dal core | fatto: PIL solo in `covers.py`; `youtube.thumb_bytes` restituisce byte |
| 3 `Session` | **fatto per motore di riproduzione, trasporto, sleep, preferiti, coda** (`session.py`). Restano nella TUI: apertura e filtro delle liste, ricerca, radio, aggiunta/rimozione playlist, ripresa, download |
| 4 TUI come vista sottile | parziale: `Pyusic(Session, App)` implementa gli hook `ui_*`, `say`, `spawn` |
| 5 Test del core con Player finto | avviato: `tests/test_session.py` (7 test senza UI) |
| 6 `library.json` versionato | fatto: `schema_version`, `device_id`, `modified`; chiavi sconosciute preservate |
| 7 Divisione in package | **fatta**: `pyusic/core` (logica, api.py, estrattore yt-dlp come libreria), `pyusic/linux` (mpv, PipeWire, socket), `pyusic/tui` (Textual). `tests/test_core_isolation.py` garantisce che il core si importi senza numpy/PIL/rich/textual |

Moduli del core: `session`, `youtube`, `playqueue`, `sleep`, `history`, `reasons`. Solo Linux/TUI: `app`, `player` (mpv), `viz`,
`control`, `covers`, `helptext`.
Test: 139 verdi a ogni commit.

## Fase 3 — MVP Android (dopo il cancello della Fase 1)

Riproduzione in background con servizio in primo piano, MediaSession e controlli dalla schermata di blocco, audio focus,
ricerca, coda, preferiti, ripresa. Download semplificato: m4a nativo (formato 140) senza post-elaborazione, finché FFmpeg
non è valutato (dimensioni, licenze).

### Architettura della Fase 3 (decisa durante l'implementazione)

- **Chi suona:** Kotlin. ExoPlayer vive in un `MediaSessionService` (`playback/PlaybackService.kt`) e possiede la coda,
  lo shuffle e il repeat. Il `Session` Python (pensato per mpv) non è usato su Android: sarebbe un secondo motore di
  riproduzione dietro il ponte. Il core Python serve **catalogo e libreria** tramite `pyusic/core/api.py`.
- **Risoluzione pigra:** la coda contiene URI segnaposto `pyusic://t/<id>?m=hls|opus`. Un `ResolvingDataSource` chiama
  `api.resolve()` solo quando ExoPlayer apre il brano; il successivo viene risolto in anticipo. Così una coda di 300
  brani non fa 300 chiamate a yt-dlp.
- **HLS di default:** su ExoPlayer anche Opus diretto con `spc` suona (provato), ma l'HLS (AAC ~133 kbps) ha qualità
  praticamente uguale e non dipende dall'euristica `spc`. La modalità `opus` resta scelta dall'utente. Se un video non ha
  il tipo richiesto, il servizio lo riproduce nell'altro (`WrongKind`).
- **Errori:** un tentativo di nuova risoluzione, poi `api.report_error`: i motivi permanenti marcano il brano come morto
  (stessa logica della TUI), gli altri saltano; tre di fila fermano la riproduzione.
- **Ripresa:** il servizio salva coda e posizione in `settings["resume"]`; il controller li ripristina in pausa al primo avvio.
- **Timer di spegnimento:** nel servizio (comando di sessione `pyusic.sleep`), dissolvenza di 10 s.
- **Test da riga di comando:** `adb shell "am start -n com.pyusic.app/.MainActivity --es search 'query' --ei play 0"` (solo build debug).
- **Versioni:** AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10.01, Media3 1.11.1, Coil 3.3.0, compileSdk 36. Le versioni più
  recenti di Compose/Coil richiedono AGP 9 e SDK 37.

### Esito Fase 3 (2026-12-04)

App in `android/` (Kotlin, Compose, Media3, Chaquopy con il core Python). Design in `docs/DESIGN-ANDROID.md`, UI scritta da un
agente dedicato e verificata a schermo su POCO F5 (Android 15).

Provato sul telefono: ricerca, playlist da URL, riproduzione, mini player e Now Playing, coda (aggiungi, rimuovi, annulla, sposta),
preferiti, radio, timer di spegnimento, scelta stream, ripresa dell'ultima coda dopo arresto forzato, riproduzione a schermo
spento con tasti multimediali (successivo, pausa).

Non fatto o non verificato: trascinamento per riordinare la coda (si usa il menu), coda come finestra modale, timer "fine brano",
cronologia di ricerca persistente, animazione di transizione mini → Now Playing, TalkBack, titolo del singolo video aggiunto da
URL (segnaposto), sincronizzazione (Fase 4), aggiornamento di yt-dlp senza nuova build, test automatici lato Kotlin.

## Fase 4 — Sincronizzazione (progetto separato, dopo l'MVP)

Principi accolti dal report: mai sincronizzare un database aperto da più dispositivi; id stabili dei brani YouTube,
id dispositivo, timestamp di modifica, schema versionato, risoluzione dei conflitti, import/export, nessun server obbligatorio
(LAN o scambio di file). Si progetta sopra il formato già versionato al passo 6 della Fase 2.

## Cosa del report esterno è stato assorbito e cosa no

| Assorbito | Cambiato o scartato |
|---|---|
| Vincoli 1-10 | "PipeWire per l'audio": è solo il visualizzatore (TUI) |
| Ordine: verificare la fattibilità prima di costruire | "Cronologia": è quella delle ricerche, non di ascolto |
| Principi di sync e di schema | "Database locale su Android": JSON dietro `Store`, per ora |
| Inventario di FFmpeg | Flutter + Python + Kotlin: tenuto come opzione, non come premessa |
| Stato del progetto (con riserva) | Stato git superato: il lavoro è già in `main` |

## Fuori ambito per ora

Visualizzatore su Android, equalizzatore, crossfade, testi sincronizzati, scrobbling, widget e notifiche Linux (servizi esterni
o non necessari alla prima versione).

## Rischi

- **JavaScript su Android** (S1): potrebbe imporre un altro estrattore.
- **403 su ExoPlayer** (S2): causa non spiegata, comportamento non prevedibile da qui.
- **Norme di distribuzione** e condizioni di YouTube.
- **Dimensioni dell'APK** con runtime Python e yt-dlp.
- **Refactoring**: la parte più delicata è `app.py`; mitigata da test verdi a ogni passo e da un passo per commit.
