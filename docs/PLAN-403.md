# Piano — fallback 403 veloce

Branch: `dev/reliability-and-queue`. Data: 2026-12-04.

## Problema

Quando YouTube rifiuta (HTTP 403) lo stream diretto, oggi un brano impiega circa **9 s** a partire:

| Passo | Tempo |
|---|---|
| 1ª risoluzione yt-dlp (la fa l'hook di mpv) | ~3,7 s |
| mpv apre l'URL diretto e riceve il 403 | ~0,3 s |
| 2ª risoluzione yt-dlp, solo per ottenere l'HLS | ~3,5 s |
| avvio dell'HLS | ~1,4 s |

Il tempo perso è la **seconda risoluzione**, non l'attesa del 403.

## Fatto accertato (misurato su 9 video)

- Gli URL diretti (Opus/m4a) che contengono il parametro `spc` danno 403 in mpv: **6 su 6**.
- Quelli senza `spc` funzionano: **2 su 2**.
- `spc` è per video, ma non per ogni formato: in un video senza `spc` il formato 139 (m4a low) lo ha comunque, mentre
  140 e 251 no. Per questo l'euristica guarda **il formato che verrebbe suonato** (l'ultimo diretto), non uno qualsiasi.
- Un solo `yt-dlp -J` senza `-f` restituisce in `formats` sia gli URL diretti sia l'HLS: non serve una seconda chiamata.
- Formati audio nel JSON: HLS = `protocol` che inizia per `m3u8`, `vcodec == "none"` (233 low, 234 high, senza `abr`);
  diretti = `protocol == "https"`, `vcodec == "none"` (139, 249, 250, 140, 251). **yt-dlp li elenca dal peggiore al migliore:
  il migliore di ogni gruppo è l'ultimo.** Il JSON senza `-f` non ha il campo `url` al livello superiore.

## Obiettivo

Con la modalità `auto`:

1. una sola chiamata a yt-dlp per brano;
2. se l'URL diretto ha `spc`, si parte **subito in HLS**, senza provare e fallire (~5 s invece di ~9 s);
3. se l'euristica sbaglia (403 comunque), si passa all'**HLS già risolto**, senza nuova chiamata: ~1,4 s di ripiego;
4. i brani senza `spc` restano in Opus, qualità invariata.

Le modalità `opus` e `hls` (tasto `Q`) restano come sono: `opus` = sempre diretto, `hls` = sempre HLS.

## Design

### `pyusic/youtube.py` (sostituisce `Resolved`, `pick_stream`, `resolve(track, fmt)`)

```python
@dataclass
class Stream:
    url: str
    user_agent: str            # http_headers["User-Agent"] del formato, "" se assente

@dataclass
class Resolution:
    opus: Stream | None        # miglior formato audio diretto (https), l'ultimo dell'elenco
    hls: Stream | None         # miglior formato audio HLS (m3u8*), l'ultimo dell'elenco
    at: float                  # time.time() della risoluzione
    @property
    def opus_refused(self) -> bool: ...   # True se opus esiste e il suo URL ha il parametro "spc"

def pick_streams(data: dict) -> Resolution | None
    # data = output di `yt-dlp -J` senza -f. None se non c'è né opus né hls.
    # Considera solo formati con vcodec == "none", acodec != "none" per i diretti (gli HLS hanno acodec None: ammessi),
    # url che inizia per "http", e scarta protocol "mhtml" (storyboard).

def choose(res: Resolution, mode: str) -> tuple[Stream, str] | None
    # mode in {"auto", "opus", "hls"}. Ritorna (stream, kind) con kind in {"opus", "hls"}.
    # hls  -> hls, altrimenti opus
    # opus -> opus, altrimenti hls
    # auto -> opus se esiste e non opus_refused; altrimenti hls se esiste; altrimenti opus
    # None solo se res non ha nessuno dei due.

async def resolve(track: Track) -> Resolution | None
    # `yt-dlp --no-warnings --no-playlist -J <track.url>` (NIENTE -f), come l'attuale resolve per il resto.

class ResolveCache:        # stessa interfaccia di prima, ma senza il parametro fmt
    def get(self, track_id) -> Resolution | None      # None se scaduta (TTL 3600 s)
    def put(self, track_id, res: Resolution) -> None  # MAX 8, scarta i più vecchi
    def drop(self, track_id) -> None
```

La cache non dipende più dal formato: si risolve una volta, si sceglie al momento di suonare.

### `pyusic/app.py`

- `play_track`: brano offline → file locale (invariato). Altrimenti: `res = self.resolved.get(track.id)`; se manca,
  `res = await resolve(track)` **dentro play_track**, tenendo `self.loading = True` e la UI com'è già. Dopo l'`await`,
  se `self.current is not track` → `return` (l'utente ha cambiato brano mentre si risolveva).
  Con `res`: `choice = choose(res, self.stream)`; se c'è → `player.play(stream.url, user_agent=stream.user_agent, start=at)`,
  `self._direct_for = track.id`, `self._hls_for = track.id if kind == "hls" else None`.
  Se `resolve` fallisce (`None`) → **percorso vecchio**: `player.play(track.url, ...)` con l'hook ytdl di mpv.
- `next_candidate` e `prefetch_next`: `prefetch_next` chiama `resolve(t)` una volta e fa `self.resolved.put(t.id, res)`.
  Niente più `fmt` in cache.
- Errore di riproduzione (`_player_event`, ramo `error`):
  1. se `self.stream == "auto"`, il brano suona da un URL diretto Opus (`_direct_for == id` e `_hls_for != id`) e la
     `Resolution` in cache ha `hls` → `player.play(res.hls.url, user_agent=...)` subito, `_hls_for = id`, notifica
     "<motivo> — passo a HLS", `update_now_ui()`. **Nessuna nuova risoluzione.**
  2. altrimenti i rami già esistenti restano com'erano (ripiego su ytdl, poi salto del brano).
  - Modalità `opus`: un errore su URL pre-risolto → `drop` dalla cache e riprova col percorso normale una volta (come oggi).
- `self.resolved.get(track.id, fmt)` e `fmt` locale in `play_track`/`prefetch_next` spariscono; `DEFAULT_FORMAT` e
  `HLS_FORMAT` restano solo per il percorso vecchio.

### Non toccare

`player.py`, `playqueue.py`, `sleep.py`, la UI (tasti, aiuto), il resto di `youtube.py` (ricerca, download, Store).

## Test

`tests/test_youtube.py` (sostituisce `test_pick_stream` e `test_resolve_cache_ttl_format_and_size`):

- `tests/fixtures/formats_spc.json` e `tests/fixtures/formats_nospc.json`: JSON ridotti **creati da yt-dlp reale**
  (`avsrEtGEZ5g` ha `spc`, `UwwNcjxzXi0` no) con solo i campi usati: `format_id, protocol, vcodec, acodec, abr, tbr,
  format_note, http_headers.User-Agent`, più un `url` **sintetico** (`https://rr1.example/videoplayback?itag=251&spc=x`,
  con o senza `spc` come nell'originale). **Mai committare URL, IP o token veri.**
- `pick_streams`: sul JSON con `spc` → `opus_refused` vero, `hls` = itag 234 (l'ultimo), `opus` = itag 251; sul JSON senza
  → `opus_refused` falso; scarta storyboard `mhtml`; JSON senza formati audio → `None`.
- `choose`: tabella 3 modalità × {con spc, senza spc, senza hls, senza opus}.
- `ResolveCache`: TTL, tetto di 8, `drop` (come i test attuali, senza `fmt`).

Prova end-to-end (script in `/tmp/claude-1000/`, non committato), da eseguire dopo l'integrazione:

1. `avsrEtGEZ5g` (ha `spc`), modalità `auto`: dal momento di `play_track` al primo `time-pos` < **6,5 s**,
   `_hls_for == id`, nessun errore.
2. `UwwNcjxzXi0` (senza `spc`), `auto`: parte in Opus (`_hls_for` è `None`).
3. Errore forzato su un brano Opus in `auto`: passa all'HLS **senza** chiamare `resolve` (contatore a zero) e riparte.
4. Cambio brano durante la risoluzione: il brano vecchio non parte.
5. `opus` e `hls` si comportano come prima.

## Come si esegue

Due agenti `haiku`, **in sequenza** (il secondo dipende dall'API del primo), ognuno limitato ai suoi file:

1. **Agente A** — `youtube.py` + `tests/test_youtube.py` + `tests/fixtures/`. Consegna: `pytest` verde.
2. Revisione mia del diff di A (API come da questo documento, nessun dato sensibile nelle fixture).
3. **Agente B** — `app.py`. Consegna: `import pyusic.app` ok e `pytest` verde.
4. Revisione mia del diff di B, poi le prove end-to-end qui sopra, fatte da me.
5. Un commit per agente (`youtube.py`+test; `app.py`), più uno per l'aggiornamento di `docs/PLAN.md`.

Rollback: ogni passo è un commit sul branch; `git revert` del commit di B (o di A e B) riporta il comportamento attuale.

## Rischi

- **Euristica `spc` sbagliata in futuro** (YouTube cambia): coperta dal ripiego sull'HLS già risolto, che costa ~1,4 s.
- **JSON più grande** senza `-f`: possibile qualche decina di ms in più; da misurare nella prova 1.
- **`resolve` dentro `play_track`** blocca l'avvio finché dura (stessa attesa dell'hook di mpv); protetto dal controllo
  `self.current is track`.
- **HLS di alcuni video assente** (dirette, premiere): `choose` ripiega su Opus, e in caso di 403 resta il vecchio percorso.

## Esito (2026-12-04)

Eseguito con due agenti haiku in sequenza (A: `youtube.py` + test + fixture; B: `app.py`), con revisione dei diff e
prove end-to-end fatte a mano con l'app vera e mpv reale (volume a zero, configurazione finta).

| Prova | Prima | Dopo |
|---|---|---|
| Video con `spc`, modalità `auto` | ~9 s, passando da un 403 | **5,6 s**, nessun errore, una risoluzione |
| Video senza `spc`, `auto` | ~3,5 s | 3,5 s, resta in Opus |
| Euristica sbagliata (403 forzato) | ~9-10 s, due risoluzioni | **5,7-6,9 s**, una risoluzione, errore a ~3,7 s e HLS già pronto |
| Cambio brano durante la risoluzione | — | parte solo il brano nuovo (1 chiamata a `play`) |
| Modalità `opus` e `hls` | — | scelgono ancora Opus e HLS come da `Q` |

Note:
- Il confronto "prima" dei 9 s è la misura fatta prima del lavoro (vedi sopra), non rieseguita sul vecchio codice.
- Una prima versione della prova 3 era sbagliata: il brano precedente suonava ancora e i suoi aggiornamenti di posizione
  sembravano il primo audio del nuovo. Rifatta fermando mpv tra le prove.
- Limite rimasto: con l'euristica sbagliata il brano passa comunque dall'errore (circa 3,7 s attesi per la prima risoluzione
  + ~2-3 s di ripiego). Evitarlo del tutto non è possibile senza sapere in anticipo che YouTube rifiuta.
