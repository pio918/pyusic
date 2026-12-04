# Pyusic — piano di sviluppo

Stato di partenza (2026-12-04): TUI Textual + mpv (IPC) + yt-dlp. `app.py` ~1300 righe, nessun test.
Appena fatto: modalità stream `auto/opus/hls` con ripiego HLS su 403 (tasto `Q`).

Ordine = priorità. Ogni fase è indipendente e rilasciabile da sola. Stime: S ≈ 1 ora, M ≈ mezza giornata, L ≈ 1+ giornata.


## Stato (2026-12-04, branch `dev/reliability-and-queue`)

| Voce | Stato |
|---|---|
| 0 Test + `PlayQueue` | fatto (tests/, `playqueue.py`) |
| 1.1 Motivo errori + `[HLS]` | fatto |
| 1.2 yt-dlp (`U`) | fatto: mostra il comando se gestito da pacman, non esegue mai sudo |
| 1.3 Pre-risoluzione | fatto, con cache di URL diretti (non `--prefetch-playlist`: misurato, con ytdl non aiuta) |
| 2.1 Coda (`e` `E` `o`) | fatto, finestra con `o` |
| 2.2 Ripresa | fatto, riparte in pausa (`space`) |
| 2.3 Sleep timer (`z`, `ctl sleep N`) | fatto |
| 2.4 Normalizzazione (`l`) | fatto, spenta di default |
| 3.1 Preferiti (`f`) | fatto |
| 3.2 Riordino ricerca | fatto (solo riordino, parole della query escluse) |
| 3.3 Testi, 4 Omarchy/scrobbling | **non fatti**: servizi esterni, in attesa di OK |
| 5 Divisione `app.py`, 6 Pacchetto | non fatti (da fare a codice stabile) |

## Lista della spesa — stato (2026-12-04)

Fatto sul branch `dev/reliability-and-queue`:
- Fallback 403 veloce (`docs/PLAN-403.md`).
- Titolo vero in MPRIS (media keys, notifiche); corretto anche il prefisso `%n%` di mpv, che conta byte e non caratteri.
- Schermata di aiuto `?` rifatta (`helptext.py`, finestra 76 colonne con scorrimento).
- Radio dal brano (`R`), cronologia di ricerca (frecce nel prompt di `g`), `--no-resume`.
- Brani morti: segnati con ✗, grigi, saltati; si "resuscitano" se tornano a suonare.
- Test automatici della UI (`tests/test_ui.py`, `tests/conftest.py`, `tests/test_meta.py`), isolati: niente mpv, rete, audio né dati utente.

Ancora da fare:
- Playlist locali modificabili (rinomina, riordino, sposta brani).
- Prefetch a due brani e pre-risoluzione del brano sotto il cursore.
- Download di un singolo brano (`D` scarica l'intera lista).
- Equalizzatore con profili.
- Crossfade o gapless.
- Scelta del formato per brano (solo se YouTube cambia ancora i 403).
- Quando un video è rimosso, `resolve` fallisce e mpv rifà la stessa estrazione (~3,5 s sprecati): riconoscere il motivo già dall'errore di yt-dlp.
- Testi sincronizzati, scrobbling, widget Omarchy e notifiche (servizi esterni, serve OK).
- Divisione di `app.py` e pacchetto installabile (a codice stabile).

---

## Fase 0 — Fondamenta (S)

Serve prima di tutto il resto, per non rompere cose mentre si aggiunge.

- `tests/` con pytest: `youtube.py` (`clean`, `_parse`, `_track`, `offline_index`, `safe_name`, `Store` su cartella temporanea) e la logica di coda in `app.py`.
- Estrarre da `Pyusic` la logica di coda (`build_order`, `advance`, shuffle/repeat) in `queue.py`, testabile senza UI. Non spostare altro per ora.
- `pyproject.toml` con script `pyusic` (vedi fase 6), ma i test funzionano già con `.venv/bin/python -m pytest`.

**Fatto quando:** `pytest` passa; il comportamento di shuffle/repeat è identico a prima.

---

## Fase 1 — Affidabilità (M)

### 1.1 Motivo reale degli errori + indicatore HLS (S)
- `player.py` già passa `file_error`; aggiungere a `Player` l'ultimo messaggio di mpv (`log-message` a livello `error`, `request_log_messages`) per distinguere 403 / privato / geoblocco / rete.
- Messaggio: "Can't play X — 403 (YouTube ha rifiutato il flusso)" invece di solo "skipping".
- Mostrare `[HLS]` accanto al titolo quando `_hls_for == current.id`.
- **Rischio:** il testo degli errori mpv cambia tra versioni → mappare solo parole chiave (`403`, `Private`, `unavailable`, `geo`), il resto come testo grezzo.

### 1.2 Aggiornamento yt-dlp dall'app (S)
- Dopo 2 errori consecutivi (contatore `errors_in_a_row` già esiste) proporre con `Confirm`: "Aggiornare yt-dlp?".
- Esecuzione: `yt-dlp -U` non funziona se installato da pacman. Rilevare: se `yt-dlp` è in `/usr/bin` → mostrare il comando `sudo pacman -Syu yt-dlp`, **non eseguirlo**; se è in `~/.local` o pipx → eseguire l'aggiornamento.
- Tasto `U` (maiuscolo) per farlo a mano; mostra la versione corrente.

### 1.3 Pre-risoluzione del brano successivo (M)
- A metà del brano corrente (`time-pos > 50%`), risolvere il prossimo con `yt-dlp -g` (stesso formato scelto) e passare a mpv `append` in coda, oppure caricare con `loadfile … append`.
- Più semplice e robusto: tenere mpv playlist di 2 elementi e usare `--prefetch-playlist=yes`.
- Attenzione a shuffle/repeat one e a "salta" manuale (in quel caso la pre-risoluzione va scartata).
- **Rischio:** mpv riusa l'URL già risolto che può scadere (6 h) → irrilevante per la durata di un brano.

---

## Fase 2 — Riproduzione (M)

### 2.1 Coda temporanea (`e` accoda, `E` accoda come prossimo) (M)
- Nuova lista `up_next` consultata da `advance()` prima di `order`.
- Pannello/modale `Q`ueue? `Q` è già lo stream → usare `o` per aprire la coda; `d` rimuove, `J/K` sposta.
- Persistenza: no (la coda è temporanea).
- Dipende da: fase 0 (logica coda separata e testata).

### 2.2 Riprendere dove si era rimasti (S)
- In `on_unmount` salvare `{playlist url, track id, position}` in `settings["resume"]`.
- All'avvio non partire da solo: selezionare la playlist e il brano, e `space` riprende dalla posizione (`start=<sec>` in `loadfile`).
- Opzione `--no-resume`.

### 2.3 Sleep timer (S)
- `pyusic ctl sleep 30` (minuti) e tasto `z`; allo scadere, dissolvenza di 10 s del volume poi `pause`.
- `control.py` già ha il canale ctl: aggiungere il comando lì.

### 2.4 Normalizzazione del volume (S)
- Impostazione `norm` on/off con `--af=lavfi=[loudnorm=I=-16:TP=-1.5:LRA=11]`.
- Tasto `l`. Default off (aggiunge latenza all'avvio del brano); provare prima su qualche brano.

---

## Fase 3 — Ricerca e libreria (M–L)

### 3.1 Preferiti locali (M)
- Playlist speciale "★ Preferiti" in `library.json` (lista di `Track`), tasto `f` per aggiungere/togliere il brano evidenziato o in riproduzione.
- Funziona anche per brani da ricerca. Il download offline la tratta come una playlist normale.

### 3.2 Filtri e ordinamento risultati di ricerca (S)
- Penalizzare nei risultati parole come `karaoke`, `slowed`, `reverb`, `nightcore`, `8d`, `cover` (lista configurabile, attiva di default ma disattivabile con un tasto).
- Mostrare la durata e il canale; ordinare mettendo in cima i canali `- Topic` e quelli il cui nome compare nel titolo.
- Non nascondere nulla: solo riordinare, così non si perde un risultato voluto.

### 3.3 Testi sincronizzati (L)
- LRCLIB (`https://lrclib.net/api/get?artist_name=…&track_name=…&duration=…`), nessuna chiave richiesta.
- Mostrare 3 righe sotto la copertina, evidenziando quella corrente in base a `time-pos`.
- Cache in `~/.cache/pyusic/lyrics/`.
- **Privacy:** invia titolo e artista a un servizio esterno → opzione **spenta di default**, con avviso la prima volta.
- Pulizia del titolo (rimuovere `(Official Video)`, `ACOUSTIC VERSION` ecc.) è la parte difficile → tenere una funzione dedicata e testata.

---

## Fase 4 — Integrazione Omarchy (M)

- Completare `omarchy-widget` (barra Waybar/omarchy-shell): titolo, progresso, play/pausa/avanti con `pyusic ctl`. Verificare prima cosa c'è già nella cartella.
- Notifica al cambio brano con la copertina (`notify-send -i`), opzione `notify` off di default.
- Scrobbling ListenBrainz (token in `~/.config/pyusic/`, permessi 600): invio dopo il 50% o 4 minuti di ascolto.

---

## Fase 5 — Divisione di `app.py` (L, solo dopo le fasi 1–3)

Obiettivo: nessun file sopra ~500 righe, senza cambiare comportamento.

- `widgets.py` (Slider, Visualizer, Ctl, FilterInput), `dialogs.py` (Prompt, Confirm, Choice, Help), `app.py` (solo `Pyusic`).
- Fare **una mossa per commit**, con i test della fase 0 verdi a ogni passo.
- Non cambiare il CSS né i binding durante lo spostamento.

---

## Fase 6 — Pacchetto (S)

- `pyproject.toml` (setuptools o hatchling) con `[project.scripts] pyusic = "pyusic.app:main"`.
- Installazione: `pipx install .` o `uv tool install .`; `install.sh` e il launcher in `bin/` restano per lo sviluppo.
- Opzionale: `PKGBUILD` per Arch (dipendenze di sistema: `mpv`, `yt-dlp`, `ffmpeg`, `pipewire` per il visualizzatore).

---

## Ordine consigliato

1. Fase 0 → 1.1 → 1.2 → 2.1 → 1.3 (le tre scelte più utili, più i test che le proteggono)
2. 2.2, 2.3, 3.2 (piccole, si notano subito)
3. 3.1, 2.4
4. Fase 4, 3.3
5. Fase 5 e 6 quando il codice si è stabilizzato

## Da decidere con te

- Testi sincronizzati (3.3) e scrobbling (4): vanno su servizi esterni, li vuoi?
- Coda (2.1): preferisci un pannello fisso accanto alle tracce o una finestra che si apre con `o`?
- Resume (2.2): ripartire in pausa (proposto) o suonare subito?
