# Roadmap mobile — idee future, feedback sulla UI e proposte di architettura

Data: 2026-12-05. Stato: **solo idee categorizzate, nessuna decisione presa**. Le voci dell'utente sono marcate [U]; le proposte
tecniche aggiunte da Claude sono marcate [C]. Il lavoro in corso resta in `PLAN-FASE-3B.md`.

## 1. Feedback sulla UI nuova (primo uso, 2026-12-05)

| # | Nota dell'utente | Stato / causa verificata | Proposta |
|---|---|---|---|
| F1 | **DECISO 2026-12-05: restano entrambi gli stili, scelta in Impostazioni → Stile (puro / morbido, `AppGraph.softStyle`).** **Fatto 2026-12-05 anche su mini player (angoli superiori arrotondati), barra in basso (voce attiva a pillola), copertine arrotondate ovunque e Now Playing.** [U] "Non mi piace la UI, non è molto user friendly: smussarla un po'" | Lo stile TUI è fedele ma rigido: pannelli con bordo su tutto, titoli di pannello, righe fitte, parole come `[x]`/`( )` al posto di controlli familiari, barra di navigazione solo testuale | **Ammorbidire senza perdere l'identità**: angoli leggermente arrotondati (4-8 dp), bordi a bassa intensità (colore `outlineVariant`) o pannelli a riempimento al posto del contorno, più respiro tra le righe (padding verticale +4 dp), meno titoli di pannello ridondanti (es. "Preferiti" dentro il pannello "Preferiti"), toggle e radio come controlli reali (interruttori) ma in colori del tema, barra di navigazione con etichette più grandi e area attiva evidente. Va deciso con un confronto a vista (2 varianti sullo schermo: "TUI puro" e "TUI morbido") prima di toccare il codice: chiedere all'utente quale preferisce |
| F2 | [U] Scorrendo giù il player, "la finestra si rialza per un attimo e poi va giù" | **Causa trovata e corretta**: al rilascio il codice azzerava subito l'offset del trascinamento mentre partiva l'animazione di uscita, quindi il pannello "saltava" su. Ora al rilascio scorre fino in fondo e poi si chiude, oppure torna al posto con una breve animazione (`NowPlayingScreen.kt`). L'effetto visivo va confermato dall'utente (non misurabile con gli screenshot) | confermare con l'utente; se resta incerta, usare un unico contenitore animato (`AnchoredDraggable`) per trascinamento + uscita |
| F3 | (trovato in verifica) Il titolo del brano in Now Playing era nero su sfondo scuro | **Corretto**: mancava il colore del testo (`onBackground`) | — |
| F4 | (trovato in verifica) La schermata Cerca ha una testata diversa dalle altre (senza `┌ ┐`) | **Corretto 2026-12-05**: usa `ScreenHeader` | — |
| F5 | (trovato in verifica) Download: i brani di prova mostrano l'id al posto del titolo | Solo per i download di debug (titolo = id); da verificare con un download vero da una playlist | verificare |

## 2. Nuove funzioni proposte dall'utente, categorizzate

Dipendenze: `Statistiche → Home con caroselli`; `Collage copertine → Home`; `Backup` è indipendente e prepara la Fase 4 (sync).

### 2.1 Statistiche di ascolto (S) — [U] richiesta, [C] architettura — **FATTO 2026-12-05 (senza generi)**: core `stats.py` (log `events.jsonl` + aggregati `stats.json` ricostruibili), raccolta nel `PlaybackService`, schermata Statistiche dal pannello "Ascolti" in Libreria. **Generi: yt-dlp NON li fornisce** (12 brani veri: `genre` vuoto, `categories` sempre "Music", tag rumorosi). **Risolto con ricerca online per artista, opt-in** (Impostazioni → Statistiche, spento di default): iTunes Search (nome esatto) con ripiego MusicBrainz, cache su disco, solo nomi di artista inviati, mai su rete a consumo; la prova su 6+10 artisti veri ha dato generi giusti (limite: etichette come NoCopyrightSounds restano "Sconosciuto"; omonimi gestiti col nome esatto). **Raccolta nella TUI: fatta 2026-12-05** (`Session.stats`, deltas di time-pos, `pyusic stats`; prova con mpv reale non ancora fatta). Aperti: correzione manuale del genere, Last.fm come terza fonte, "artista del mese". **Statistiche nel backup: fatto 2026-12-05** (eventi grezzi in `stats.events`; Unisci aggiunge gli eventi mancanti per ts+id+play_id, Sostituisci cambia il log e ne tiene una copia; i backup vecchi senza statistiche lasciano intatte quelle del dispositivo; provato solo con test, non ancora sul telefono)

Obiettivo [U]: artista più ascoltato, canzone più ascoltata, minuti ascoltati (giorno, settimana, mese, anno, da sempre), top 10 artisti
e brani, generi più ascoltati, schermata con immagini, raccolta continua su JSON.

**Cosa raccogliere** [C]: per ogni ascolto un evento `{ts, id, title, artist, album?, duration, played_ms, source, device_id}` dove
`source` ∈ {playlist, search, discover, radio, download}. `played_ms` si calcola dai delta di posizione del player (non dalla durata
del brano); un ascolto "conta" oltre 30 s o 50 % (regola tipo Last.fm); le pause non contano; i salti sì ma pesano il tempo reale.
Altro da memorizzare che ha senso: ora del giorno (per "ascolti serali"), numero di salti per brano (segnale di gradimento),
completamento (%), da quale lista è partito, brani riascoltati, serie di giorni consecutivi.

**Genere** [C]: yt-dlp espone `genre`/`categories`/`tags` solo in parte (per i canali "Topic" spesso c'è `artist`/`album`/`track` ma non il
genere; le `categories` di YouTube sono quasi sempre solo "Music"). Quindi: usare il campo se c'è; ripiego 1 = tag dell'utente sulle
playlist ("rock", "studio"); ripiego 2 (opzionale, rete) = servizio esterno gratuito tipo MusicBrainz/Last.fm per artista, con cache
locale e disattivabile; ripiego 3 = mostrare "n/d". **Da verificare con una prova** prima di promettere la schermata dei generi.

**Architettura** (efficiente e comoda per chi vive di JSON) [C]:
1. `events.jsonl` append-only (una riga per ascolto): scrittura O(1), nessuna riscrittura del file intero, robusto ai crash.
2. `stats.json` = **aggregati incrementali** aggiornati a ogni evento in memoria e salvati a intervalli (es. ogni 5 min e allo
   stop del servizio): bucket giornalieri `{day: {minutes, plays, by_artist: {...}, by_track: {...}}}`, totali da sempre, top-N pre-calcolati.
   Le schermate leggono solo `stats.json` (veloce); gli eventi grezzi servono a ricostruire gli aggregati e si archiviano oltre N mesi.
3. Dimensioni: ~100 ascolti/giorno × ~120 byte ≈ 4 MB/anno di eventi: nessun problema. SQLite solo se un giorno servono query ad hoc;
   per ora JSON (coerente con `library.json`, versionato con `schema_version`, `device_id` per la futura sincronizzazione: eventi con id
   univoco `device_id+seq` si fondono senza conflitti).
4. Modulo `pyusic/core/stats.py` condiviso con la TUI (test Python: aggregazione, fusi orari, scadenza dei bucket, ricostruzione da eventi).
5. Raccolta nel `PlaybackService` (già c'è `record_played`): invia `start`/`progress`/`end` al core.
**Schermata Stats**: totali (oggi/settimana/mese/anno/sempre) con barre a blocchi in stile TUI (`▁▂▃▅▇`), top 10 artisti e brani con
copertine, "artista del mese", serie di giorni, generi (se disponibili). Privacy: tutto locale, nessun invio; "Cancella statistiche".

### 2.2 Backup e importazione dati (B) — [U] richiesta, [C] dettagli — **FATTO 2026-12-05** (core `backup.py`, TUI `pyusic backup`, Android Impostazioni → Backup; provato su telefono: esporta, unisci, sostituisci con copia di sicurezza, file non valido)

- File unico `pyusic-backup-AAAAMMGG.json` con `schema_version`, `device_id`, `exported_at`, playlist (locali e remote), preferiti, "dead",
  cronologia di ricerca, impostazioni (tema, lingua, stream), statistiche (aggregati ed eventi opzionali), non i file scaricati (troppo
  grandi; opzione a parte).
- **Esporta**: Storage Access Framework (`ACTION_CREATE_DOCUMENT`) e menu Condividi (`ACTION_SEND`): da lì l'utente sceglie Drive,
  Mega, email. Nessuna integrazione diretta con servizi cloud [U: preferito]; dopo l'esportazione un invito a caricarlo ("Save it
  somewhere safe") con link ai servizi più comuni. Promemoria di backup se l'ultimo ha più di N giorni (impostabile).
- **Importa**: `ACTION_OPEN_DOCUMENT`, con anteprima ("12 playlist, 340 brani, 2 mesi di statistiche") e due modi: *Sostituisci* o *Unisci*
  (per `modified` di ciascuna playlist, unione dei preferiti, somma degli eventi senza duplicati): è il primo mattone della Fase 4 (sync).
- Validazione dello schema, copia di sicurezza automatica prima di importare, test Python sul formato (`pyusic/core/backup.py`), uguale per TUI.

### 2.3 Info app / About (A) — [U] richiesta

Nelle Impostazioni: origine del progetto, scopo non commerciale, link al repository (**da fornire**), dichiarazione "uso personale e di
test; se altri la usano non è responsabilità dell'autore", versione e build, licenze di terze parti (yt-dlp, Media3, Coil, Chaquopy,
JetBrains Mono OFL: `android/THIRD_PARTY.md`). Piccola, indipendente; testo EN+IT. Da definire: URL del repo, il testo esatto del disclaimer.

### 2.4 Copertine delle playlist (C) — [U] richiesta — **FATTO 2026-12-05 per le playlist locali** (collage 2×2 automatico e stabile, "collage casuale" che cambia l'estrazione, copertina di un brano, immagine dalla galleria con Photo Picker ritagliata 512 px in `files/covers`, nessuna copertina; menu "Cambia copertina"; campo `cover` nel formato, passa nel backup, le immagini da galleria no: in quel caso si ripiega sul collage). Le playlist YouTube non hanno brani salvati: restano con il riquadro con glifo

- Immagine da galleria (Photo Picker di sistema, nessun permesso; si copia nello spazio dell'app, ridimensionata) oppure da un brano
  della playlist, oppure **collage automatico** fino a 4 copertine in griglia 2×2 scelte a caso tra i brani (stabile: seme salvato).
- Dati: campo `cover` nella playlist (`{type: none|track|file|collage, ref, seed}`), retrocompatibile. Il collage si disegna a runtime
  (Compose), senza generare file. Test Python sul formato; la TUI ignora il campo.

### 2.5 Home con caroselli (H) — [U] richiesta, dipende da S, C e Discover — **FATTO 2026-12-05**: la Home è una **quinta voce, la prima** della barra (la Libreria resta com'è; in italiano la voce Impostazioni è già "Opzioni" e le 5 voci ci stanno). Caroselli: più ascoltati (dalle statistiche), "Da provare" (Discover), "Altro come <artista più ascoltato>" (ricerca per artista senza i brani già sentiti), playlist; ogni carosello ha il pulsante carosello ⇄ elenco (ricordato). Il tocco su un brano avvia la lista; dal carosello non c'è il menu del brano (c'è nella vista a elenco). Trovato e corretto durante la prova: la testata della schermata Playlist finiva sotto la barra di stato

Caroselli: brani più ascoltati; consigliati in base ai dati raccolti; playlist (con interruttore **carosello ⇄ righe**, le righe sono la
vista attuale, vale anche per i brani); brani dei tuoi artisti preferiti (scoperta a partire dagli artisti top: `radio`/ricerca per artista,
senza duplicati, usando il filtro di Discover già fatto). **Decisione aperta**: la Home sostituisce Library come prima voce, oppure Library
resta e la Home è una quinta voce? (la barra a 4 voci è già al limite di larghezza in italiano: "Opzioni" invece di "Impostazioni").

## 3. Ordine proposto (da confermare)

1. Rifinire la UI (F1: confronto a vista tra "TUI puro" e "TUI morbido" → scelta → applicare; F4, F5).
2. **A** Info app (piccola, subito).
3. **B** Backup/importazione (indipendente, utile prima di accumulare dati).
4. **S** Raccolta statistiche nel core + test, poi schermata Stats. Prova preliminare sui generi.
5. **C** Copertine playlist (collage).
6. **H** Home con caroselli (usa S, C, Discover).
7. Poi: Fase 4 (sincronizzazione tra dispositivi) sul formato di backup/eventi.

Punti da decidere con l'utente: aspetto della UI (F1), URL del repository e testo del disclaimer (A), Home al posto di Library oppure quinta voce (H),
fonte esterna per i generi sì/no (S), esportare anche gli eventi grezzi nel backup (B).

## 4. Stato al 2026-12-05 (sera)

Fatto: statistiche nel backup (eventi grezzi), raccolta statistiche nella TUI (`pyusic stats`), artista del mese, correzione manuale del genere
(tocco su un artista; le scelte manuali non vengono mai sostituite né cancellate da "Clear statistics"), copertine delle playlist locali,
Home con caroselli (quinta voce, la prima), stile morbido completato, testata di Cerca, barra di avanzamento e Annulla nei Download,
coda con "Svuota" e "Salva come playlist", notifica con i glifi di Pyusic. Corretto un difetto trovato in prova: la testata della Playlist
finiva sotto la barra di stato.

Ancora aperto: URL GitHub vero per About; Last.fm come terza fonte dei generi; copertine per le playlist YouTube; menu del brano nei caroselli
della Home; F5 (titoli dei download di debug: solo build di debug); prove non fatte sul telefono (Sostituisci, tasto Condividi, TalkBack, pannello
di avanzamento dei download perché finiscono troppo presto, TUI con mpv reale); test unitari Kotlin; `/code-review` finale e decisione su merge/push.

### Generi: perché per l'uso reale non bastava (2026-12-05, sera)
La ricerca online funzionava, ma nella playlist dell'utente l'artista più frequente era **NoCopyrightSounds (91 brani su ~140)**: un'etichetta, quindi
"Sconosciuto". Soluzione: i canali di etichette (`LABELS` in `stats.py`: NCS, Monstercat, Trap Nation...) cedono il posto all'artista scritto nel titolo
("Artista - Brano | Genere | NCS ..."), e se il titolo dice anche il genere si usa quello senza rete. Priorità: scelta manuale, poi titolo, poi ricerca
online. Gli aggregati hanno `version` 2: quelli vecchi si ricalcolano dal registro. Limite: la ricerca online resta spenta di default e parte solo su rete
non a consumo (con dati mobili non parte da sola: si vede "Sconosciuto" finché non si è in Wi-Fi).

### Revisione del codice (2026-12-05) e correzioni
Trovati e corretti: salvataggi della libreria sovrapposti da più thread (ora c'è un lock, file temporaneo unico, file illeggibile messo da parte invece di
essere sovrascritto, campi sconosciuti non fanno più perdere preferiti e impostazioni); brani locali che passavano da yt-dlp; "Elimina tutti i dati" che
non cancellava la cache di Discover e scriveva la coda vecchia dopo la pulizia (ora ferma il player prima); riproduzione dei brani scaricati con la
modalità HLS (sorgente dati che apre anche file, elemento sostituito con uno senza tipo HLS); motivo dell'errore perso quando un video è rimosso o
privato (ora i brani morti vengono segnati); ripetizione "una volta" che non si riarmava; convalida dei backup rovinati; prova del nuovo yt-dlp che
poteva sovrapporsi a un'estrazione in corso; stringhe italiane delle notifiche di salto. Test aggiunti per ciascuno (320 in tutto).

### Aggiornamento dell'app, export in Download (2026-12-05)
- Impostazioni > Informazioni > "Cerca aggiornamenti": legge le release di GitHub (anche le pre-release), scarica l'APK in cache, controlla dimensione e
  SHA-256, apre l'installer di sistema. Prima salva un backup in `Download/Pyusic`. Serve il permesso "installa app sconosciute" (richiesto al primo uso).
- **I dati si conservano solo se la firma è la stessa.** Le build di debug sono firmate con `~/.config/.android/debug.keystore` (non in `~/.android`):
  fai una copia di quel file. Su un altro PC la firma sarebbe diversa e Android rifiuterebbe l'aggiornamento (si dovrebbe disinstallare, perdendo i dati:
  per questo esiste il backup in Download). `versionCode` va aumentato a ogni release (ora 2, versione 0.2).
- Download: opzione "Salva i download anche nella cartella Download" (attiva di default) e pulsante per copiare quelli già presenti, in `Download/Pyusic/<titolo>.<ext>`
  via MediaStore (Android 10+). La riproduzione usa sempre la copia privata.
- Non provato sul telefono (non collegato): export, controllo aggiornamenti e installazione. Da fare con `/android-verify`.

## Feedback del 2026-12-06: obiettivi e ordine

Principio: i problemi che dipendono da dp e scala del testo, non dal rapporto d'aspetto. Il rapporto conta poco in Compose; contano la larghezza in dp
(320 .. 1000+), la scala del carattere di sistema (fino a 2.0), la densità/dimensione schermo, i ritagli (notch) e l'orientamento. L'elenco di
dispositivi si riduce a una matrice di prova (sotto), non a una variante per modello. Le tabelle iPhone/iPad non servono: l'app è solo Android.

### A. Layout adattivo (bug: scritte sovrapposte)
- A1 Audit: matrice di prova sul telefono con `adb shell wm size` / `wm density` e `settings put system font_scale`, poi ripristino.
  Larghezze dp: 320, 360, 411, 600 (tablet verticale), 840 (pieghevole aperto). Font: 1.0, 1.3, 2.0. Orientamento: verticale e orizzontale.
- A2 Correzioni: righe flessibili (`weight`, `maxLines` + ellissi, niente larghezze fisse), altezze minime e non fisse, testi che vanno a capo; barra in basso con 5 voci
  che regge font 2.0 (etichette corte, 1 riga). Nessun testo sovrapposto in nessuna cella della matrice.
- A3 Schermi larghi (>= 600 dp): navigazione laterale al posto della barra, contenuto con larghezza massima, Home/Libreria a due colonne. `WindowSizeClass`.
- A4 Orizzontale: lettore a due colonne (copertina e comandi), mini player compatto.

### B. Ricerca migliore
- B1 Risultato canonico: una ricerca esterna gratuita (iTunes Search, già usato per i generi; MusicBrainz come riserva, nessuna chiave) dice artista e titolo
  veri ("Crawling" di Linkin Park). Si alzano i risultati dal canale dell'artista, `- Topic`, VEVO, canale verificato; si abbassano repost, lyric video, cover, karaoke.
  Sono inviati solo il testo cercato e il nome dell'artista (opt-in, come per i generi).
- B2 Filtro dei risultati che non sono brani: la pagina dell'artista, i canali, gli elementi senza durata o con titolo uguale al canale.
- B3 Album e playlist nei risultati: sezione "Album" sopra o accanto ai brani (per "guns and roses use your illusion" l'album completo). Fonte dei brani:
  le playlist ufficiali "Album - Artista" di YouTube (si riproducono subito); il servizio esterno serve solo per riconoscere l'album e ordinare le tracce.
  Richiede un nuovo tipo di risultato nella UI.

### C. Identità dell'artista e statistiche
- C1 `artist_of` per i repost: se il canale non è ufficiale e il titolo dice "Artista - Brano", l'artista è quello del titolo; poi, se c'è, l'artista canonico di B1
  (messo in cache). Aggiornamento di `stats.VERSION`: gli aggregati si ricostruiscono dal registro.
- C2 Mai "?" in classifica: il valore vuoto diventa "Artista sconosciuto" (tradotto) ed è escluso da top artisti e suggerimenti.
- C3 Canali da non vedere: elenco "non suggerire questo canale" (menu del brano, backup incluso) che vale per Discover, Home e risultati di ricerca;
  più un'euristica per i canali di repost evidenti.

### D. Terzo stile "Classico" (player tradizionale)
- Accanto a Pure e Soft: tipografia di sistema (sans), icone piene per i comandi, copertine grandi, barre e schede Material. È un'eccezione voluta alla regola "stile TUI"
  di CLAUDE.md (valida per Pure e Soft). Va costruito sul layout adattivo di A (se no si rifanno le correzioni due volte). Tema e lingua restano indipendenti.

### Ordine consigliato
1. B1, B2, C1, C2 (core Python, si provano con i test senza telefono). 2. A (serve il telefono collegato). 3. C3, B3. 4. D.
Prima di tutto: provare sul telefono ciò che è già pronto (export in Download, aggiornamento app) e pubblicare la v0.2.

### Sicurezza (2026-12-06)
Fatto e provato sul telefono: build `release` non debuggable (`run-as` rifiutato, intent di debug inerti: tema e download non cambiano), firmata con la stessa chiave
(impronta SHA-256 2be25069...; l'aggiornamento sopra la build di debug ha conservato i dati); il servizio di riproduzione rifiuta i controller non fidati.
Provato anche: controllo aggiornamenti ("hai l'ultima versione") ed export automatico di un download in `Download/Pyusic/`.
Da ricordare: copia di `~/.config/.android/debug.keystore` al sicuro (la perdita impedisce gli aggiornamenti), verifica in due passaggi su GitHub,
cancellare i backup `pyusic-before-update-*.json` dopo un aggiornamento riuscito.

## Stato v0.2 (2026-12-06)

- A layout adattivo, B ricerca (canale ufficiale/verificato + brano esatto in prima o seconda posizione), C identita' artista nelle statistiche e "nascondi canale", D stile Classico: fatti, in un solo aggiornamento.
- Collaudo ricerca con criterio rigoroso (canale ufficiale/verificato E brano giusto nei primi due): 23/27 su 9 artisti scelti a caso. Limiti noti: musica classica (il "canale ufficiale" e' di orchestre ed etichette, non del compositore) e titoli ambigui senza artista ("So What": prima P!nk, poi Miles Davis).
- Matrice su telefono reale: larghezza 320 dp, testo al 200%, orizzontale con barra laterale e lettore a due colonne: nessuna sovrapposizione.

## Import da Spotify (2026-12-06)

- Fonte: pagina pubblica `embed` di Spotify (nessun account, nessuna chiave; si invia solo l'id). Limite: 100 brani per lista, segnalato all'utente. Playlist private o rimosse non si leggono.
- Abbinamento: per ogni brano ricerca "primo artista + titolo"; vince il canale dell'artista (o Topic) con durata entro 45 s da Spotify, poi qualsiasi upload entro 15 s, altrimenti il primo risultato segnato "versione incerta".
- Prova: Today's Top Hits 49/50 (sul telefono), Nevermind 13/13 tutti dal canale Nirvana. Core: `pyusic/core/spotify.py`, test in `tests/test_spotify.py`.

## Sezione Video (idea dell'utente, 2026-12-08)

Una sezione separata dalla musica, che funziona più o meno allo stesso modo.

- **Accesso:** selettore `Music | Video` in alto a destra, che cambia modalità a tutta l'app (la barra in basso ha già 5 voci).
- **Home:** continua a guardare, visti di recente. **Library:** video salvati, playlist video, canali seguiti (solo nell'app, senza
  account). **Search:** a sé, senza le regole per trovare la canzone giusta.
- **Player:** video, schermo intero, velocità, ripresa della posizione, pulsante "Solo audio" (per un video o ricordato per canale:
  i podcast partono senza immagine).
- **Statistiche separate:** tempo guardato, tempo solo ascoltato, canali e video più visti, senza generi.
- **Convivenza:** suona una cosa alla volta; la coda musicale resta; i dati video vanno in file separati da quelli musicali.
- **Proposte non ancora confermate:** uscendo dall'app continua solo l'audio; download video rimandati.
- **TUI:** stessa sezione, video in una finestra mpv separata con i comandi nella TUI. Nucleo in comune, interfaccia dopo Android.

Ordine: 1. prototipo (flussi sul telefono, "Solo audio" scarica solo l'audio) · 2. selettore, ricerca, player · 3. Library e
canali · 4. statistiche · 5. TUI.

### Stato al 2026-12-08 e prossimi passi (idee dell'utente dopo la prima prova)

**Fatto (passo 2):** selettore, Home e Cerca video, player con qualità, velocità, schermo intero, "Solo audio", ripresa, audio a
schermo spento, swipe giù per ridurre e su per riaprire, tre stili.

**Passo 3 — Ricerca video diversa da quella delle canzoni**
- Ogni risultato con **data di pubblicazione** (oltre a durata, visualizzazioni, canale). Provato: yt-dlp la dà in elenco con
  `youtubetab:approximate_date`; per i video vecchi è approssimata, quindi mostrarla come "1 anno fa".
- **Schermata del canale**, come su YouTube: gli ultimi 20 video e un pulsante "Carica altri". Il canale si apre dal risultato e dal
  player. Provato: l'elenco `/videos` del canale si legge, con le date.
- Numero di video per pagina: 20 è un valore di partenza, eventualmente **regolabile nelle Impostazioni**.
- Il pulsante "Carica altri" anche nella **ricerca delle canzoni**.

**Passo 4 — Canali preferiti**
- Si aggiunge un canale ai preferiti dalla sua schermata (solo nell'app, senza account YouTube).
- La **Home video** mostra gli ultimi video pubblicati dai canali seguiti, sotto "Continua a guardare".
- Da decidere: ogni quanto aggiornare l'elenco (all'apertura, con una cache), e quanti video per canale.

**Passo 5 — Library video** (video salvati, playlist) · **6 — Statistiche video** · **7 — Video nel backup** · **8 — TUI**.

### Piano dei passi 3 e 4 (2026-12-08, realizzato; restano le prove a mano in `PLAN-ANDROID.md`)
1. Core: elenchi con data approssimata, canale dei risultati, pagina canale paginata, canali preferiti e feed (cache 30 min, date
   esatte dal feed RSS del canale), numero di risultati per pagina (10/20/30/50, predefinito 20).
2. Cerca video: schede con miniatura grande, scheda canale in cima, "Carica altri".
3. Schermata canale (da un risultato, dalla Home e dal player): avatar, preferito, video, "Carica altri".
4. Home video: canali preferiti, continua a guardare, ultime uscite dei preferiti, visti di recente.
5. Impostazioni: numero per pagina. Cerca canzoni: "Carica altri" (la prima pagina resta di 30 candidati per l'ordinamento).

## Piano dopo la release 0.4 (2026-12-09)

La 0.4 è una pre-release di prova dal branch `feature/video-prototype` (non ancora in `main`). L'utente la prova su altri dispositivi
e segnala i bug. In ordine:

1. **Bug dalle prove → 0.4.x.** Per ognuno: dispositivo e versione di Android, riprodurre, correggere, test, nuova release
   (aumentare `versionCode`). Da controllare, mai provato: "Carica altri" (ricerca video, canale, canzoni), "Risultati per pagina",
   canale dal player, preferito col dito, schermo spento a lungo, rete mobile, dirette, video verticali o doppiati, tablet e
   orizzontale nella sezione video, schermi di 320 dp.
2. **Stabile → pull request verso `main`** (solo su richiesta esplicita).
3. **Video nel backup:** `video.json` (preferiti, cronologia, posizioni, preferenze) dentro l'esportazione e l'importazione di
   `core/backup.py`, con unione dei preferiti; i backup vecchi restano validi.
4. **Libreria video:** scheda Library nella modalità video: salvati ("guarda dopo"), playlist video, elenco dei canali preferiti.
5. **Statistiche video:** tempo guardato e tempo solo ascoltato, canali e video più visti; file separato dalle statistiche musicali.
6. **TUI:** sezione video con mpv in finestra separata (`tools/video-proto.py` è il punto di partenza; serve `http_persistent=0`).

**Limiti noti, da valutare se danno fastidio:** in ricerca qualche titolo resta tradotto in inglese; Short e dirette non compaiono
nelle pagine canale (stanno in altre schede); gli iscritti ci sono solo quando YouTube li fornisce; download video rimandati.
