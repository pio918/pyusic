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

## Fase 3b — Feedback del primo uso (2026-12-05)

Feedback dell'utente dopo le prime prove sul telefono, con la causa trovata nel codice e la correzione prevista.
Ordine = priorità. Le voci con (decisione) aspettano una scelta dell'utente prima di partire.

| # | Feedback | Causa verificata | Correzione prevista |
|---|---|---|---|
| 1 | Chiudendo l'app dal task manager la musica continua (deve fermarsi, come Spotify) | `PlaybackService` non ha `onTaskRemoved`: un servizio foreground sopravvive alla rimozione del task | `onTaskRemoved`: salva la ripresa (`saveResume`), ferma il player, `stopSelf()`. Opzione: se è in pausa si ferma comunque. Verifica: swipe dal task manager con `adb` e `dumpsys media_session` |
| 2 | Toccando la notifica/widget di riproduzione non si apre l'app | Nessun `setSessionActivity` sulla `MediaSession`: la notifica non ha un `PendingIntent` verso `MainActivity` | `MediaSession.Builder.setSessionActivity(PendingIntent → MainActivity, FLAG_IMMUTABLE)`; l'activity apre direttamente Now Playing (extra nell'intent, anche con app già aperta: `onNewIntent`) |
| 3 | Lingua mista italiano/inglese | Stringhe scritte nel codice Kotlin, nessun `strings.xml` | Tutte le stringhe in `res/values/strings.xml` (inglese, predefinito) + `res/values-it/strings.xml`. Impostazione "Language" (English / Italiano) con `AppCompatDelegate.setApplicationLocales` (per-app language, minSdk 26 con `androidx.appcompat`); predefinito inglese, indipendente dalla lingua del telefono. Anche i messaggi che arrivano dal core Python (errori, ragioni) vanno resi per codice, non per testo |
| 4 | Creare una playlist dall'app, senza importare da YouTube | Il modello del core ha solo playlist remote `{name, url}`: non esistono playlist locali | Estendere il formato (retrocompatibile, `schema_version` resta 1 perché si aggiunge solo un tipo): playlist locale `{name, tracks:[{id,title,channel,duration,topic}]}` senza `url`. API core: `create_playlist`, `rename_playlist`, `add_to_playlist`, `remove_from_playlist`, `move_in_playlist`. UI: "Nuova playlist", "Aggiungi a playlist…" dal menu del brano e dal player. Vale anche per la TUI (test sul core, nessun cambiamento visivo obbligatorio) |
| 5 | "Brani suggeriti" per scoprire musica nuova non legata alla playlist | Esiste solo `radio` (mix YouTube di un brano scelto a mano) | Scheda/sezione "Discover" in Libreria: semi = ultimi ascolti + preferiti + brano in riproduzione, `radio()` su 2-3 semi a rotazione, si scartano i brani già in libreria e i morti, si mescola. Aggiornamento a richiesta (pull) e cache su disco. Nessun account Google. (decisione: i semi) |
| 6 | Niente emoji/icone "da emoticon" (es. la stella dei preferiti) | Icone Material piene (`Icons.Filled.Star`…) e colori da app consumer | Nuovo linguaggio visivo TUI (vedi sotto): glifi testuali in monospazio (`[*]`, `[ ]`, `>`, `#`), niente icone Material né emoji |
| 7 | UI in stile informatico/TUI, con temi, come sul PC ma adatta al tocco | Tema attuale: Material 3 tondeggiante, verde acqua | Riprogettare il tema con l'agente front end: font monospazio, bordi 1 dp ad angolo vivo, titoli di pannello `┌ Library ┐`, barra di avanzamento `━━━●───`, righe a 56-64 dp (bersaglio 48 dp minimo). Temi: palette come in `pyusic/tui/app.py` (`DEFAULT_PALETTE`, chiavi Omarchy `colors.toml`) con 4-6 temi inclusi (Catppuccin Mocha di base, Tokyo Night, Gruvbox, Nord, Rosé Pine, chiaro) e scelta in Impostazioni. Impossibile leggere il tema Omarchy dal telefono: si sceglie a mano (decisione: elenco dei temi) |
| 8 | Copertine di bassa qualità | `Models.coverUrl` usa `hqdefault.jpg` (480x360) ingrandito 4/3 → circa 270 px stirati. La TUI era stata corretta con `maxresdefault` (1280x720) e ripiego su `hqdefault` senza bande nere | Come la TUI: provare `maxresdefault.jpg`, se 404 ripiegare su `hqdefault.jpg` con il ritaglio attuale (il ritaglio cambia: maxres è 16:9 senza bande, quindi niente zoom 4/3). Coil: `fallback`/errore a catena, dimensione richiesta pari a quella mostrata, cache disco di Coil. Per i brani "Topic" l'immagine album resta quadrata al centro |
| 9 | yt-dlp si deve aggiornare da solo (YouTube cambia spesso) | yt-dlp è fissato nell'APK da Chaquopy (`pip install("yt-dlp")`): aggiornarlo oggi vuol dire ricompilare. `api.update_hint` restituisce solo la versione | Aggiornamento a runtime: si scarica il file `yt-dlp` (zipapp Python puro) dall'ultima release GitHub, con verifica SHA-256 da `SHA2-256SUMS` della stessa release, in `filesDir/ytdlp/<versione>/`; all'avvio del core si mette in testa a `sys.path` (la copia dell'APK resta come ripiego). Controllo al massimo una volta al giorno, solo su Wi-Fi (impostabile), e subito dopo un errore di estrazione. Prima di attivarlo si prova con un'estrazione di prova; se fallisce si tiene la versione precedente (rollback). Si applica al prossimo avvio del processo (niente ricarica a caldo dei moduli). Impostazioni: versione attuale, "Update now", "Auto-update on/off". Da verificare con una prova: import da zip sotto Chaquopy e sostituzione di `yt_dlp` già caricato |
| 10 | Scaricare una canzone o una playlist per ascoltarla offline | Non esiste su Android. Nella TUI c'è già (`youtube.py`: m4a con metadati in cartella, indice `offline_index_for`), ma usa l'eseguibile `yt-dlp` e `ffmpeg`, assenti sul telefono | Download dal core con `yt_dlp` come libreria, formato audio m4a nativo (`bestaudio[ext=m4a]`, nessuna conversione, quindi senza ffmpeg) in `filesDir/offline/<id>.m4a`; metadati e copertina nel `library.json`/cache (senza ffmpeg non si incorporano). `ResolvingDataSource` usa il file locale se esiste, altrimenti lo stream. Coda di download con `WorkManager` + servizio in primo piano (tipo `dataSync`), notifica con avanzamento, ripresa dopo un errore, 3 download in parallelo come nella TUI. UI: pulsante download su brano e su playlist (stato: non scaricato / in corso / scaricato), "Remove download", spazio occupato, opzione "Download only on Wi-Fi". Le playlist locali e remote si scaricano allo stesso modo; un brano scaricato non è mai segnato "morto". **Rischio da verificare prima**: gli URL diretti con parametro `spc` davano 403 in mpv (vedi `PLAN-403.md`); si prova se il downloader di yt-dlp (con i suoi header e download a pezzi) li supera, altrimenti si scarica l'HLS e si salva in `.m4a`/`.ts` riproducibile da ExoPlayer |

### Playlist di prova
La libreria reale del PC è `~/.config/pyusic/library.json`: una sola playlist remota "Pyus Balatrus" (URL YouTube),
12 impostazioni, nessun preferito. Per i test sul telefono si copia quel file nella cartella dati dell'app debug
(`adb run-as`), così si usa la stessa playlist del PC. Il file originale non si modifica.

Piano di esecuzione dettagliato (onde, agenti, parallelismo, criteri di accettazione): `docs/PLAN-FASE-3B.md`.

### Ordine di lavoro (aggiornato 2026-12-05: prove di fattibilità prima)
0. **Prove di fattibilità, FATTE** (esito qui sotto: entrambe riuscite, si può costruire):
   - P1 Download: il downloader di yt-dlp (libreria) scarica m4a senza 403 con gli URL `spc`? Prima sul PC, poi dentro Chaquopy sul telefono. Ripiego: HLS.
   - P2 Aggiornamento: yt-dlp caricato da un file scaricato (zipapp in `filesDir`) sotto Chaquopy, con verifica SHA-256, e sostituzione di quello dell'APK.
1. Comportamento di sistema: voci 1 e 2 (piccole, indipendenti, verificabili con `adb`).
2. Qualità copertine: voce 8.
3. Aggiornamento automatico di yt-dlp (voce 9) e download offline (voce 10) secondo l'esito delle prove.
4. Internazionalizzazione: voce 3. PRIMA della riprogettazione grafica, così il design nasce con le stringhe in risorse.
5. Core: playlist locali (voce 4) con test Python, poi "Discover" (voce 5) con test sul filtro dei duplicati.
6. Riprogettazione TUI-touch (voci 6, 7): design con l'agente front end in `docs/DESIGN-ANDROID.md`, poi implementazione per schermata.
7. Solo dopo: test Kotlin, rifiniture rimaste (trascinamento coda, timer "fine brano", cronologia ricerche, titolo del singolo video, TalkBack, transizione mini → Now Playing).

### Esito delle prove (2026-12-05, POCO F5, app spike in `~/Work/pyusic-spike`, `probe.py`)
- **P1 Download: riuscita.** `yt_dlp` come libreria, `bestaudio[ext=m4a]`, brano di prova della playlist reale ("Pyus Balatrus"):
  itag 140, 4,1 MB, 2,7 s, nessun 403 pur con URL `spc` (stesso esito sul PC). Il file scaricato sul telefono è un m4a valido
  (`ffprobe`: 254,06 s, uguale a quello del PC). Il ripiego HLS non serve. Provato con yt-dlp 2026.08.19 (volutamente vecchio).
- **P2 Aggiornamento: riuscita.** Dentro Chaquopy: scaricato lo zipapp `yt-dlp` dall'ultima release GitHub, SHA-256 uguale a quello
  di `SHA2-256SUMS`, salvato in `filesDir`, messo in testa a `sys.path` e sostituito `yt_dlp` già caricato nello stesso processo:
  la versione è passata da 2026.08.19 a 2026.11.23 e l'estrazione ha funzionato con entrambe. Quindi si può attivare anche
  senza riavviare, ma per sicurezza si applica al prossimo avvio.
- **Limiti noti.** (1) La verifica SHA-256 protegge da file corrotti, non da una release compromessa: `SHA2-256SUMS.sig` si potrebbe
  verificare con la chiave pubblica di yt-dlp incorporata nell'app (da decidere, uso personale). (2) Con il vecchio yt-dlp l'estrazione
  funzionava ancora: l'aggiornamento serve contro i cambi futuri di YouTube, non c'era un'urgenza oggi. (3) Non ho provato il
  download di una playlist intera né lo spazio su disco: si vede in implementazione. (4) Lo zipapp non include `yt-dlp-ejs`: oggi
  non serve, ma va ricontrollato se YouTube richiede il runtime JavaScript.

### Altri punti emersi, aggiunti al backlog
- Icona dell'app: fatta (adattiva, da immagine Gemini, `android/icon-master.png`).
- Con gli id stabili e i dispositivi di Fase 4, le playlist locali dovranno sincronizzarsi: il formato va pensato da subito con `modified` per playlist (si aggiunge in 4).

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

## Video: prototipo (2026-12-08, branch `feature/video-prototype`)

Piano della sezione in `ROADMAP-MOBILE.md` ("Sezione Video").

- Gli indirizzi video diretti hanno `spc` (YouTube li rifiuta, come per l'audio). Si usa l'HLS: il manifest principale ha tutte le
  qualità come varianti e l'audio come traccia separata, quindi non serve unire flussi (`pyusic/core/video.py`).
- PC (`tools/video-proto.py`, mpv senza finestra): videoclip a 720p e podcast di 56 min a 480p dal minuto 30, video e audio
  decodificati; risoluzione ~3,5 s. Serve `--demuxer-lavf-o=http_persistent=0`, se no un avviso a ogni segmento.
- Android: app di prova separata `com.pyusic.app.videoproto` (`./gradlew assembleVideoproto`), non tocca Pyusic.
- **Provato su Mi 9T (Android 11), Wi-Fi: passo 1 superato.** Ricerca del flusso 2,8–3,9 s, poi 1,5–2,8 s per partire; video
  720p fluido a giudizio dell'utente; limite 360p rispettato; "Solo audio" a metà video ferma i segmenti video; un podcast
  avviato in solo audio scarica 0 byte di video (audio ~131 kbps, circa 60 MB l'ora). Log: tag `PYUSICVIDEO`.
- **Da riportare nell'app:** ExoPlayer di suo sceglie l'audio basso (HE-AAC, itag 233): serve forzare l'AAC-LC (234), come
  fa `preferBestAudio` nella prova. Per il video sceglie VP9 (itag 605–609).
- **Selettore qualità (provato su Mi 9T):** Auto o qualità fissa fino a 1080p. Fissa = la variante più leggera di quell'altezza
  (360p itag 605, 720p 609, 1080p 614). In Auto su Wi-Fi ExoPlayer sale al 1080p ad alto bitrate (616, circa il doppio dei dati):
  nel player vero limitare anche Auto alle varianti leggere (override con più tracce) e a 720p sui dati mobili.
- **Non ancora provato:** schermo spento e uscita dall'app (servono il servizio multimediale), schermo intero, salti nel video,
  rete mobile, sessioni lunghe, dirette, video doppiati in più lingue, altri telefoni.
- Mi 9T: `adb install` e i tocchi simulati sono bloccati da MIUI: l'APK va copiato in Download e installato a mano.

## Video: sezione nell'app (2026-12-08, branch `feature/video-prototype`)

- `pyusic/core/videolib.py` (`video.json`, separato dalla musica), `android/.../video/` (motore e `VideoService`, sessione e notifica
  propri), `android/.../ui/video/`. La build `videoproto` è l'app completa col nome "Pyusic Video" e id separato.
- **Provato su Mi 9T:** riproduzione, ripresa della posizione, qualità e menu, "Solo audio", uscita dall'app (immagine spenta, audio
  e notifica attivi), schermo intero, una sola cosa che suona (musica/video nei due sensi), stili Pure, Soft e Classico.
- **Comandi di prova (solo build debug):** `--es mode video`, `--es video <id>`, `--es vsearch testo` (parole singole o tra apici),
  `--ei vquality`, `--ez vaudio`, `--ez vfull`, `--ez vexpand`, `--es vsheet quality|speed|none`. I gesti vanno provati a mano.
- **Non ancora provato:** schermo spento a lungo, rete mobile, dirette, video verticali, video doppiati, testi in italiano, 320 dp.
- Prossimi passi in `ROADMAP-MOBILE.md`.

### Ricerca video, canali e preferiti (2026-12-08)

- Core: `video.py` (elenchi con data approssimata, canale nei risultati, pagina canale, feed dei preferiti con date esatte dal feed
  RSS), `videolib.py` (preferiti, cache del feed 30 min, risultati per pagina). Un canale restituito dalla ricerca non finisce più tra
  i brani; la cache della ricerca ora distingue il numero di risultati.
- Provato dal PC con YouTube vero: ricerca con canale in cima e seconda pagina (le pagine si sovrappongono: l'app scarta i doppi),
  pagina canale 20+20, feed di due canali, "carica altri" delle canzoni (30 → 50 candidati).
- **Da provare sul telefono:** schede di ricerca, schermata canale, preferiti e Home, numero per pagina, "Carica altri" delle canzoni,
  nei tre stili.
- Prova sul Mi 9T (2026-12-08): la prima ricerca video restava in caricamento per sempre (aspettava `scrollToItem` su una lista non
  ancora in schermo); corretto con `requestScrollToItem`. Dopo la correzione la ricerca mostra scheda canale, miniature, viste e data
  (stile Pure, interfaccia inglese). Canale, preferiti, Home, impostazioni, "Carica altri" e altri stili ancora da provare.
- Titoli: gli elenchi si leggono in inglese (date e visualizzazioni giuste) e un secondo elenco con `youtube:lang=it` dà i titoli,
  unito per id (`TITLE_LANG` in `video.py`). In ricerca qualche titolo può restare tradotto in inglese; nella scheda canale nessuno.
- Verificato sul Mi 9T (2026-12-09): ricerca, canale, preferiti, Home e feed; stili Pure, Soft e Classico; interfaccia italiana;
  titoli in italiano; nessun crash. **Da provare a mano:** "Carica altri" (ricerca video, canale, canzoni), "Risultati per pagina",
  link al canale dal player.
