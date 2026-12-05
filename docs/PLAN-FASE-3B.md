# Piano di esecuzione — Fase 3b (mobile)

Data: 2026-12-05. Branch: `feature/core-android-prep`. Contesto e cause dei problemi: tabella "Fase 3b" in `PLAN-ANDROID.md`
(voci 1-10); prove di fattibilità P1/P2 già fatte e riuscite (stessa pagina). Questo documento dice **in che ordine, con chi e in
parallelo a cosa**. Fonte di verità del lavoro resta il repo: a fine di ogni onda si aggiorna questo file (spunta + esito).

## 1. Obiettivi (tutto ciò che è stato chiesto)

| Voce | Obiettivo | Dove si lavora |
|---|---|---|
| 1 | La musica si ferma quando si chiude l'app dal task manager | `PlaybackService.kt` |
| 2 | Toccando la notifica/widget di riproduzione si apre l'app (Now Playing) | `PlaybackService.kt`, `MainActivity.kt` |
| 3 | Tutta l'app in inglese (predefinito) + impostazione lingua inglese/italiano | tutta la UI, `res/values*`, core (messaggi per codice) |
| 4 | Creare playlist dall'app, senza importare da YouTube | core (`api.py`, store), UI |
| 5 | "Brani suggeriti" (Discover) per scoprire musica nuova | core, UI |
| 6 | Niente emoji/icone da emoticon (stella dei preferiti) | UI |
| 7 | UI in stile TUI adattata al tocco, con temi come sul PC | `ui/theme`, tutte le schermate |
| 8 | Copertine nitide (`maxresdefault` con ripiego `hqdefault`) | `Models.kt`, `CoverImage.kt` |
| 9 | Aggiornamento automatico di yt-dlp | core (nuovo modulo), `PyusicApp.kt`, Impostazioni |
| 10 | Download offline di brano e playlist | core (nuovo modulo), servizio/WorkManager, UI |
| — | Rimasti: test Kotlin, trascinamento coda, timer "fine brano", cronologia ricerche, titolo del singolo video, TalkBack, transizione mini → Now Playing | dopo |
| — | Test con la playlist reale del PC ("Pyus Balatrus") | copia di `library.json` sul telefono |

Impostazioni nuove (una sola schermata): Language, Theme, Stream mode (già c'è), yt-dlp (versione, Update now, Auto-update),
Downloads (solo Wi-Fi, spazio usato, svuota).

## 2. Regole per lavorare in parallelo

1. **Un solo build Gradle alla volta.** Già successo un errore di cache con due build concorrenti. Gli agenti non lanciano
   `./gradlew`: compila solo l'agente principale, in coda. (Gli agenti Python possono lanciare pytest.)
2. **Un solo telefono = una sola verifica alla volta.** `android-verify` gira da solo, mai due insieme, mai mentre si installa.
3. **Proprietà dei file.** Ogni agente tocca solo i file assegnati (colonna "Possiede"). Chi ha bisogno di un file altrui lo chiede.
   File condivisi (`api.py`, `AndroidManifest.xml`, `build.gradle.kts`, `PyusicApp.kt`, `AppGraph.kt`): li modifica solo l'agente
   principale durante l'integrazione.
4. **Isolamento.** Gli agenti che scrivono codice lavorano in un worktree git (`isolation: worktree`); l'agente principale rivede il
   diff e lo integra con commit separati (nessun merge automatico, nessun push).
5. **Stringhe in file separati per area** durante l'estrazione (`strings_library.xml`, `strings_player.xml`, …): Android li unisce da
   solo, quindi niente conflitti sullo stesso `strings.xml`.
6. **Chi usa Haiku e chi no.** Haiku solo per compiti meccanici, ben definiti e verificabili da un controllo automatico
   (estrazione e traduzione di stringhe, test da specifica, controlli con grep/script, verifica sul telefono, aggiornamento di
   documenti). Non per decisioni di progetto, ciclo di vita del servizio, sicurezza dell'aggiornatore, concorrenza dei download:
   quelle le fa Sonnet (agente `core-python`, `android-ui`) o l'agente principale. Ogni risultato di Haiku si rivede prima di
   committare.
7. Commit piccoli, uno per passo, messaggio in inglese, `Co-Authored-By` come da istruzioni. Mai push/merge senza richiesta.

## 3. Onde di lavoro

Legenda: **M** = agente principale (Sonnet, sessione corrente); **S-core** = agente `core-python` (Sonnet, worktree);
**S-ui** = agente `android-ui` (Sonnet); **H** = agente Haiku. ‖ = in parallelo.

### Onda 0 — Preparazione (M, 15 min)
- Copiare `~/.config/pyusic/library.json` nella cartella dati dell'app debug (`adb run-as`), mai modificare l'originale.
- Aggiungere ad `app/build.gradle.kts` le dipendenze che servono dopo (`androidx.appcompat`, `androidx.work:work-runtime-ktx`),
  una volta sola, così nessun agente le tocca.
- Test-guardia a costo zero (H, vedi onda 1): script che fallisce se nel codice Kotlin compaiono stringhe visibili o emoji.

### Onda 1 — Tre filoni in parallelo ‖
| Filone | Chi | Possiede | Contenuto | Verifica |
|---|---|---|---|---|
| A. Sistema | M | `PlaybackService.kt`, `MainActivity.kt` | Voce 1: `onTaskRemoved` → `saveResume()`, `player.stop()`, `stopSelf()`. Voce 2: `setSessionActivity(PendingIntent→MainActivity)` con extra "apri Now Playing", gestito anche in `onNewIntent`. | H `android-verify` (dopo il build): swipe dal task manager → `dumpsys media_session` senza Pyusic, audio fermo; tocco sulla notifica → Now Playing |
| B. Copertine | H (spec precisa) | `data/Models.kt`, `ui/components/CoverImage.kt` | Voce 8: URL `maxresdefault.jpg`, fallback a `hqdefault.jpg` con il ritaglio attuale (maxres è 16:9 senza bande, niente zoom 4/3), dimensione richiesta = dimensione mostrata, cache disco Coil. M rivede il diff | confronto a vista dello schermo prima/dopo (H `android-verify`) |
| C. Design | S-ui | `docs/DESIGN-ANDROID.md` (solo documento, nessun codice) | Voci 6-7: nuovo linguaggio visivo TUI-touch per **tutte** le schermate, comprese le nuove (nuova playlist, aggiungi a playlist, Discover, download, Impostazioni con Language/Theme/yt-dlp/Downloads). Glifi, bordi, tipografia monospazio, 6 temi con le chiavi della palette della TUI, stati vuoto/errore/offline | revisione dell'utente su immagini/descrizione prima di implementare |
| D. Core Python | 3 × S-core in worktree distinti | un modulo nuovo ciascuno + il suo test | vedi onda 2 (parte core), che non dipende dal Kotlin | pytest + `test_core_isolation` |
| E. Guardie | H | `tests/test_android_lint.py` (nuovo) | Test Python che scansiona `android/app/src/main/java` e fallisce su: letterali visibili dentro `Text("…")`/`contentDescription = "…"`, emoji/simboli Unicode (`★`, `♥`, ecc.), `Icons.Filled.Star`. Parte "rosso": diventa verde alla fine dell'onda 3 | `pytest` |

L'onda 1 produce: voci 1, 2, 8 chiuse; design completo pronto; guardie pronte. Il build di A e B è unico (M lo esegue una volta dopo
aver rivisto B).

### Onda 2 — Core Python in parallelo ‖ (worktree, S-core; può cominciare insieme all'onda 1)
Quattro moduli indipendenti; nessuno modifica `api.py`: ciascuno consegna funzioni pure + test, e **M** aggiunge le funzioni `api.py`
(JSON) in un unico passaggio finale (evita conflitti).

| Modulo | Possiede | Contenuto | Test (pytest, rete simulata) |
|---|---|---|---|
| `playlists_local` (voce 4) | `pyusic/core/localplaylist.py` + `tests/test_localplaylist.py` | Playlist locale `{name, tracks:[{id,title,channel,duration,topic}], modified}` senza `url`; creare, rinominare, eliminare, aggiungere, rimuovere, spostare, evitare duplicati; compatibile con `library.json` v1 (chiavi sconosciute preservate, playlist remote intatte) | round-trip su file, retrocompatibilità con la libreria reale copiata nei fixture |
| `discover` (voce 5) | `pyusic/core/discover.py` + test | Semi = ultimi ascolti + preferiti + brano in corso (rotazione 2-3), `radio()` per seme, filtro: via brani già in libreria/in coda, morti e duplicati; ordinamento; cache su disco con scadenza | dedup, seme vuoto (libreria senza preferiti: usa solo la cronologia), errori di rete → cache |
| `ytdlp_update` (voce 9) | `pyusic/core/ytdlp_update.py` + test | Controllo ≤ 1/giorno, scarico `yt-dlp` + `SHA2-256SUMS`, verifica SHA-256, cartella per versione, prova di estrazione prima di attivare, rollback alla versione precedente, `activate()` che mette il file in testa a `sys.path`; stato in `settings` | hash errato → rifiuto, prova fallita → rollback, intervallo giornaliero, file parziale |
| `download` (voce 10) | `pyusic/core/download.py` + test | Scarico m4a con `yt_dlp` come libreria (`bestaudio[ext=m4a]/bestaudio`), cartella e indice `offline`, 3 in parallelo, ripresa dopo errore, stato per brano (assente/in corso/scaricato/errore), cancellazione, spazio usato; **ReasonedError** coerente con `reasons` | indice, ripresa, brano già presente, disco pieno simulato |

Gli stessi quattro moduli servono anche alla TUI (decisione dell'utente: la TUI deve restare funzionante); la TUI non ottiene nuove
schermate in questa fase.

Compiti Haiku dentro l'onda 2: **H** scrive la tabella dei casi di test dalla specifica sopra e i fixture JSON (libreria con 1 playlist
remota + 1 locale + chiavi sconosciute) prima che parta S-core; **H** esegue `pytest` a fine onda e riporta numeri reali.

### Onda 3 — Lingua e stringhe (voce 3) — dopo le onde 1-2, prima della grafica
Serve prima della riprogettazione, così il nuovo design nasce con le risorse. Parallelo per cartella (file disgiunti):

| Agente | Possiede | Compito |
|---|---|---|
| H1 | `ui/library/**` → `strings_library.xml` | estrarre ogni testo visibile in `R.string`, tradurre i sorgenti in inglese |
| H2 | `ui/player/**` → `strings_player.xml` | idem |
| H3 | `ui/playlist/**`, `ui/search/**` → `strings_playlist.xml`, `strings_search.xml` | idem |
| H4 | `ui/components/**`, `ui/TrackActions.kt`, `ui/PyusicRoot.kt`, `playback/**` (notifiche, messaggi) → `strings_common.xml` | idem; i messaggi che arrivano dal core Python (errori, ragioni) si mappano per **codice** a stringhe |
| H5 | dopo H1-H4: tutti i `values/strings_*.xml` → `values-it/` | traduzione italiana, stessa chiave, stessi segnaposto (`%1$s`) |
| M | `PyusicApp.kt`, `ui/settings/` (nuovo) | impostazione Language (`AppCompatDelegate.setApplicationLocales`, predefinito inglese, indipendente dalla lingua del telefono) e passaggio dei codici d'errore dal core |

Controllo: `tests/test_android_lint.py` deve passare per i letterali (non per le emoji, che restano all'onda 5); H conta che ogni
chiave di `values/` esista in `values-it/` con gli stessi segnaposto (script di verifica scritto da H). Poi **un** build di M e
una verifica a vista delle schermate nelle due lingue (H `android-verify`).

### Onda 4 — Integrazione delle funzioni nuove (M, sequenziale; Gradle unico)
Le funzioni si collegano con l'interfaccia già esistente (poi restyling):
1. `api.py`: wiring JSON dei quattro moduli (M, un solo commit) + test `tests/test_api.py` aggiornati.
2. Repository/ViewModel: playlist locali (nuova playlist, aggiungi a playlist dal menu del brano e dal player), Discover (sezione in
   Libreria), Impostazioni (Language, yt-dlp, Downloads).
3. `PyusicApp.kt`: all'avvio `ytdlp_update.activate()` (versione scaricata se valida, altrimenti quella dell'APK) e controllo
   giornaliero in background solo se consentito (Wi-Fi).
4. Download: `DownloadWorker` (WorkManager) + servizio in primo piano `dataSync` con notifica di avanzamento; `ResolvingDataSource` usa
   il file locale se presente; stato brano/playlist (non scaricato / in corso / scaricato); "Remove download"; "solo Wi-Fi".
   `AndroidManifest.xml`: permessi `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_DATA_SYNC`.
5. Test sul telefono con la playlist reale: creazione playlist locale, riproduzione offline in modalità aereo, Discover senza duplicati,
   aggiornamento yt-dlp con rete.

### Onda 5 — Riprogettazione TUI-touch (voci 6-7)
1. **Tema** (S-ui, `ui/theme/**`): colori da palette (chiavi della TUI), 6 temi (Catppuccin Mocha predefinito, Tokyo Night,
   Gruvbox, Nord, Rosé Pine, chiaro), font monospazio, forme ad angolo vivo, selettore tema salvato in `settings`.
2. **Schermate** in parallelo dopo il tema, in worktree distinti (file disgiunti) ‖: S-ui-1 Libreria + Discover + Impostazioni,
   S-ui-2 Player + mini player + coda, S-ui-3 Playlist + Ricerca + componenti riga brano. Ognuna consegna il diff; M integra e compila.
3. Sostituzione di icone/emoji con glifi testuali; `test_android_lint` diventa del tutto verde (emoji incluse).
4. H `android-verify`: confronto schermate con il design (screenshot), contrasto (controllo con valori noti), bersagli ≥ 48 dp.

### Onda 6 — Rifiniture rimaste e qualità
- Trascinamento per riordinare la coda; timer "fine brano"; cronologia di ricerca persistente; titolo reale del singolo video da URL;
  transizione mini → Now Playing; TalkBack (descrizioni, ordine di lettura).
- Test Kotlin (JUnit): H redige i test da specifica per `Store`/coda/formatter (parte pura), M rivede e fa girare.
- Verifica manuale della TUI con mpv reale su Linux (finora solo test automatici).

### Onda 7 — Chiusura
- H aggiorna `PLAN-ANDROID.md`, `DESIGN-ANDROID.md` e `CLAUDE.md` con lo stato reale.
- Revisione con `/code-review` sul diff dell'intera fase; correzioni.
- Dopo il tuo ok: decisione su merge/push di `feature/core-android-prep` (non lo faccio da solo).

## 4. Cosa gira in parallelo e cosa no (mappa)

```
Onda 0  M ──────────────┐
Onda 1  M: A sistema ───┤                           (Gradle: M, una volta)
        H: B copertine ─┤
        S-ui: C design ─┤  tutte indipendenti (file disgiunti)
        H: E guardie ───┤
Onda 2  S-core ×4 ──────┘  (worktree, solo Python, nessun Gradle) ‖ onda 1
        H: fixture + casi di test prima; pytest dopo
Onda 3  H1 H2 H3 H4 ‖  → H5 traduzioni → M lingua → build → verifica a vista
Onda 4  M sequenziale (api.py, Gradle, manifest, servizio)  → verifica telefono
Onda 5  S-ui tema → S-ui ×3 ‖ (schermate, worktree) → M integra → build → verifica
Onda 6  rifiniture (M/S-ui) ‖ H test Kotlin
Onda 7  H documenti → code-review → decisione utente
```
Serializzati per vincolo: build Gradle (M), telefono (un solo `android-verify`), file condivisi (`api.py`, manifest, `build.gradle.kts`,
`PyusicApp.kt`, `AppGraph.kt`).

## 5. Compiti Haiku (elenco completo, tutti con controllo automatico o a vista)
1. Copertine (spec precisa, diff rivisto da M).
2. Test-guardia `test_android_lint.py`.
3. Fixture e tabella dei casi di test per i moduli core; esecuzione pytest e rapporto.
4. Estrazione stringhe in 4 cartelle (H1-H4) + traduzione italiana (H5) + script di parità delle chiavi/segnaposto.
5. Tutte le verifiche sul telefono (`android-verify`, una alla volta).
6. Bozza dei test Kotlin puri.
7. Aggiornamento dei documenti a fine onda.
Costo atteso: basso, i compiti sono piccoli; il rischio è la qualità, mitigata dal controllo automatico e dalla revisione di M.

## 6. Criteri di accettazione

| Voce | Si considera fatta quando |
|---|---|
| 1 | swipe dal task manager: audio fermo entro 2 s e Pyusic assente da `dumpsys media_session`; alla riapertura riprende dal punto salvato |
| 2 | tocco sulla notifica/widget apre Now Playing sia con app chiusa sia aperta |
| 3 | `test_android_lint` verde, parità chiavi EN/IT, cambio lingua dalle Impostazioni senza riavvio manuale, predefinito inglese |
| 4 | playlist locale creata, popolata dal menu del brano, riordinata, rinominata, eliminata; sopravvive al riavvio; TUI apre lo stesso file |
| 5 | Discover mostra brani nuovi (nessuno già in libreria), si aggiorna a richiesta, funziona anche senza preferiti |
| 6-7 | nessuna emoji/icona piena; 6 temi selezionabili; contrasto AA; bersagli ≥ 48 dp; screenshot confrontati con il design |
| 8 | copertine nitide a tutte le dimensioni, nessuna banda nera, ripiego funzionante |
| 9 | aggiornamento verificato (SHA) e attivato; con file corrotto/prova fallita resta la versione precedente |
| 10 | brano e playlist scaricabili e riproducibili in modalità aereo; stato corretto in lista; rimozione libera lo spazio |

## 7. Rischi e mitigazioni
- **Conflitti tra agenti**: file disgiunti, worktree, file condivisi solo da M.
- **Build Gradle concorrenti**: un solo build per volta (regola 1).
- **Qualità di Haiku**: solo compiti con controllo automatico; revisione di M.
- **Doppio lavoro UI**: evitato mettendo il design (onda 1) prima delle schermate nuove e le stringhe (onda 3) prima del restyling (onda 5).
- **Libreria reale**: sempre copia, mai l'originale.
- **yt-dlp aggiornato che rompe**: prova di estrazione prima dell'attivazione + rollback + copia dell'APK come ripiego.
- **Download**: 403 già escluso dalla prova P1; restano spazio disco, notifiche (Android 13+: permesso), servizio `dataSync` con limiti di tempo.
- **Deriva di Android 15**: focus audio negato a schermo bloccato (già noto), si testa sbloccati.

## 8. Decisioni predefinite (cambiabili)
- Temi: Catppuccin Mocha (predefinito), Tokyo Night, Gruvbox, Nord, Rosé Pine, chiaro.
- Discover: semi da ascolti recenti + preferiti + brano in corso (senza preferiti si parte dalla cronologia); campo "parti da un artista" nella prima versione **no**.
- yt-dlp: verifica SHA-256 della release; la firma GPG **non** nella prima versione (uso personale).
- Download: solo Wi-Fi attivo di default, m4a nativo, 3 in parallelo.

## 9. Stato
- [x] Prove P1/P2, icona, `CLAUDE.md` + agenti + skill, piano Fase 3b (commit dd72f2c)
- [ ] Onda 0 (manca: copia della libreria sul telefono, dipendenze appcompat/work) · [~] Onda 1: voci 1, 2, 8 FATTE e verificate sul telefono (5a7c504), guardie lint pronte, design in corso · [x] Onda 2 (moduli core + test, 200 test verdi; da collegare ad `api.py` nell'onda 4) · [ ] Onda 3 · [ ] Onda 4 · [ ] Onda 5 · [ ] Onda 6 · [ ] Onda 7

## 10. Note di esecuzione (2026-12-05)
- **Voce 1 verificata**: rimozione del task (`am stack remove <task>`, sul POCO F5 lo swipe con `input` non funziona) → processo terminato, nessuna sessione media, nessuna notifica. Il solo `stopSelf()` non bastava: il `MediaController` della UI tiene il servizio legato (stesso processo), quindi `onTaskRemoved` salva la ripresa in modo sincrono, mette in pausa, toglie il foreground e termina il processo. La ripresa funziona (riapertura: stesso brano e posizione, in pausa).
- **Voce 2 verificata**: il tocco sulla notifica apre Now Playing.
- **Voce 8**: copertine nitide a vista (maxresdefault); l'artwork della notifica usa `hqdefault` (esiste sempre).
- **Worktree**: gli agenti `core-python` sono partiti da un commit vecchio (05960ea); hanno letto il codice dal checkout principale e i file nuovi sono stati copiati a mano. Prossima volta: avviare le worktree dal branch corrente.
- **Core**: playlist locali senza `url` ora tollerate da `Store.add/remove` e dalla TUI (si apre da `tracks`, niente refresh). Discover: la cronologia di ascolto non esiste ancora (`history.py` ha solo le ricerche): il wiring deve chiamare `discover.push_recent` a ogni brano avviato (`settings["recent_tracks"]`).
- **Aggiornatore yt-dlp**: rifiuta i downgrade, limite di 64 MB, `activate` rifà la verifica SHA-256 salvata; non ripiega sulla versione precedente se quella attiva è corrotta (resta quella dell'APK).
- **Onda 3 (lingua) fatta e verificata sul telefono**: 115 stringhe in `values/` (inglese) e `values-it/`, test di parità `tests/test_android_strings.py`, `AppLanguage` (AppCompat per-app language, inglese fissato al primo avvio), cambio lingua dal vivo senza riavvio (provato con l'intent di debug `--es lang it|en`; la voce nelle Impostazioni arriva con la nuova schermata). Restano in inglese nel codice, perché arrivano dal core o dal servizio: messaggi di errore del core e avvisi del `PlaybackService` ("Skipped...", "Playback keeps failing"): da rendere per codice nell'onda 4.
- **Decisioni di design dell'utente**: preferito `◆`/`◇`, Settings 4ª voce, palette corretta accettata, testo 14 sp (vedi `DESIGN-ANDROID.md`, sezione 13).
- **Onda 4 (parte dati/servizi) fatta e verificata sul telefono** (`api.py` collegato, repository Kotlin esteso, servizi):
  - **Aggiornatore yt-dlp**: `ytdlp_update_now` (prova di estrazione, SHA-256) in 6,5 s; dopo il riavvio `in_use` = versione scaricata e la ricerca funziona. Controllo automatico all'avvio, solo su rete non a consumo, al massimo una volta al giorno.
  - **Download offline**: `DownloadService` (primo piano `dataSync`, notifica con avanzamento e Annulla); 2 brani scaricati (4,1 + 2,8 MB), notifica rimossa a fine lavoro; il brano scaricato si riproduce dal file (`kind "file"` nel resolver, log "offline: playing the downloaded copy").
  - **Discover**: `record_played` a ogni brano avviato (semi). Playlist locali: API pronte nel repository.
  - Intent di debug: `--es lang it|en`, `--ez ytdlp true`, `--es dl id1,id2`.
  - **Manca (onda 5, UI)**: schermate per playlist locali, "Add to playlist", Discover, Downloads, Settings (Language, Theme, yt-dlp, Downloads); messaggi di errore del core e del servizio per codice (ora in inglese nel codice).
- **Onda 5 (schermate) fatta e vista sul telefono**: Libreria (Favorites, Playlist, Discover), Cerca, Download, Impostazioni (lingua, 6 temi con anteprima, stream, yt-dlp, download), Now Playing (barra seekabile, controlli a glifi), coda con riordino, timer, playlist con 82 brani e copertine nitide. 257 test verdi. Non ancora provati a mano: creazione di una playlist locale dall'interfaccia, selezione multipla, trascinamento in coda, swipe, notifica personalizzata, tutti e 6 i temi sulle schermate nuove.
- **Dopo il primo uso** (vedi `ROADMAP-MOBILE.md` sezione 1): corretti il titolo nero in Now Playing e il salto del pannello al trascinamento verso il basso; in attesa di decisione l'ammorbidimento dello stile (F1).
- **Errore di procedura nella verifica**: con i miei tap di prova sul telefono ho avviato per sbaglio "Radio" da Now Playing e la coda dell'utente è passata da 82 brani (playlist) a 50 (radio). Nessun dato perso (la playlist è intatta), ma la coda va riaperta dalla playlist.
- **Backup/importazione fatti** (vedi `ROADMAP-MOBILE.md` 2.2): `pyusic/core/backup.py` (+ `tests/test_backup.py`, 17 test), facade `backup_export/inspect/import`, TUI `pyusic backup export|import FILE [--replace]`, Android Impostazioni → Backup (selettore di file di sistema, Condividi, Unisci/Sostituisci con doppia conferma, copia di sicurezza `library.before-import-*.json`, max 3, promemoria a 30 giorni). Provato sul telefono; libreria del telefono ripristinata dopo le prove. Nota: il selettore di file di Android mostra "0 B" per un file appena scritto finché MediaStore non si aggiorna: il file è corretto.
- **Statistiche fatte** (vedi `ROADMAP-MOBILE.md` 2.1): `pyusic/core/stats.py` + `tests/test_stats.py` (11 test), facade `stats_record/summary/flush/clear`, raccolta di fette di tempo reale nel `PlaybackService` (a ogni pausa, cambio brano, chiusura, e ogni minuto), schermata `ui/stats/StatsScreen.kt`. Provato sul telefono: ascolto reale di 41 s registrato e contato; 261 eventi finti su 45 giorni (caricati dal log, aggregati ricostruiti al volo) con tutti i periodi, classifiche, barre, copertine; "Clear statistics" cancella i file. Dati finti rimossi. Errore mio: durante una prova precedente due tocchi sono andati su un'altra app (Amazon Haul) in primo piano; segnalato all'utente.
- **Generi chiusi** (opt-in): `pyusic/core/genres.py` + `tests/test_genres.py` (10 test con rete finta), setting `genres_online` (spento di default), `GenreSyncRunner` (a rounds di 8 artisti; all'avvio solo su rete non a consumo, e aprendo Statistiche), pannello Impostazioni → Statistiche con spiegazione di cosa viene inviato, pannello Generi nella schermata. Provato sul telefono con i dati finti: Nothing But Thieves = Alternative, Diamond Eyes = Dance (iTunes), NoCopyrightSounds = Sconosciuto (è un'etichetta); "Clear statistics" cancella anche la cache dei generi; dati finti cancellati. Nota di procedura: un mio tocco ha spento per sbaglio "Remind me every 30 days"; l'ho riacceso e ho spento "Look up genres online" (verificato nel file: `genres_online=False`, `backup_reminder=True`).
