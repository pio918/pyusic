# Pyusic Android — specifica di design

Stato: bozza 1 (2026-12-04). Target: POCO F5, Android 15, 1080x2400 (≈ 393x873 dp, 6.7"). Stack: Compose, Material 3 (BOM 2025.10.01), Coil 3, `material-icons-extended`. Codice del tema: `android/app/src/main/java/com/pyusic/app/ui/theme/` (`Color.kt`, `Type.kt`, `Shape.kt`, `Spacing.kt`, `Theme.kt`).

## 1. Principi

1. **La musica è la cosa, non la cornice.** Sfondo quasi nero, un solo colore d'accento (verde menta), copertine come unico elemento colorato. Niente gradienti, niente colori dinamici.
2. **Una mano, pollice in basso.** Tutte le azioni frequenti (play/pausa, avanti, cerca, apri player) stanno nel terzo inferiore dello schermo. In alto solo titoli e azioni rare.
3. **Mai solo il colore.** Brano morto = grigio + icona croce + testo accessibile "non disponibile". Brano corrente = barra a sinistra + icona equalizzatore + colore. Preferito = stella piena vs. contorno.
4. **Contenuto imprevedibile.** Titoli lunghi (2 righe, ellissi), alfabeti non latini (font di sistema con fallback), 0 risultati, 300 brani (`LazyColumn` con chiavi uniche, vedi nota in 6).
5. **Movimento minimo e funzionale.** Solo: transizione mini → player (container transform), crossfade copertina (200 ms), sheet. Nessuna animazione decorativa; rispettare "Rimuovi animazioni" di sistema.

## 2. Colori

Palette ispirata alla TUI Linux (scura, sobria). Rapporti di contrasto calcolati con la formula WCAG 2.x (script Python nel messaggio di lavoro; ricalcolabili con `L=0.2126R+0.7152G+0.0722B`, `(L1+0.05)/(L2+0.05)`).

### 2.1 Scuro (predefinito)

| Ruolo | Hex | Uso |
|---|---|---|
| background / surfaceDim | `#101114` | sfondo schermate |
| surface | `#16181C` | barra in basso, sheet |
| surfaceContainer | `#1D2025` | mini player, card, campo di ricerca |
| surfaceVariant / ContainerHighest | `#262A31` | chip, placeholder copertine, traccia seek |
| primary | `#7FD1B9` | accento, play, slider attivo |
| onPrimary | `#00382B` | icona sul pulsante primario |
| primaryContainer / onPrimaryContainer | `#1F5143` / `#B8F0DE` | pulsante play grande, chip attivo |
| secondary | `#B0BCCB` | icone secondarie |
| tertiary = favorite | `#F2C14E` | stella preferito |
| error | `#FF8A80` | errori, rimuovi |
| onSurface | `#E6E8EC` | testo primario |
| onSurfaceVariant | `#A9AFBA` | testo secondario |
| outline | `#7C8491` | bordi campi, icone inattive |
| outlineVariant | `#363B44` | divisori |
| dead | `#8A8F98` | brano morto (+ croce) |
| playing / playingContainer | `#7FD1B9` / `#1B2A27` | riga del brano corrente |

Contrasti (scuro):

| Coppia | Rapporto | Esito |
|---|---|---|
| onSurface su background | 15.39 | AAA |
| onSurface su surface / surfaceContainer / surfaceVariant | 14.49 / 13.32 / 11.74 | AAA |
| onSurfaceVariant su background / surface / surfaceContainer / surfaceVariant | 8.57 / 8.06 / 7.41 / 6.54 | AAA |
| primary su background / surfaceContainer | 10.54 / 9.12 | AAA |
| onPrimary su primary | 7.32 | AAA |
| onPrimaryContainer su primaryContainer | 7.15 | AAA |
| secondary su surface | 9.23 | AAA |
| error su surface / surfaceContainer | 7.79 / 7.16 | AAA |
| dead su background / surface | 5.81 / 5.47 | AA (voluto: leggibile ma spento) |
| favorite su surface / surfaceContainer | 10.59 / 9.73 | AAA |
| outline su background | 5.00 | AA testo, > 3:1 per elementi UI |
| outline su surfaceContainer | 4.33 | > 3:1 elementi UI; **non usare per testo** su container |

### 2.2 Chiaro (sobrio, seguito solo se il sistema è chiaro)

background `#F7F8FA`, surface `#FFFFFF`, surfaceContainer `#EEF0F3`, surfaceVariant `#E1E4E9`, primary `#00695A`, onPrimary `#FFFFFF`, primaryContainer `#BDEBDD` / on `#00201A`, secondary `#475569`, error `#B3261E`, onSurface `#14161A`, onSurfaceVariant `#4B5260`, outline `#6F7683`, dead `#6B717C`, favorite `#8A6100`, playingContainer `#E3F3EE`.

| Coppia | Rapporto |
|---|---|
| onSurface su background / surface | 17.04 / 18.11 |
| onSurfaceVariant su background / surface / surfaceContainer | 7.39 / 7.85 / 6.88 |
| primary su background / surface | 6.24 / 6.63 |
| onPrimary su primary | 6.63 |
| onPrimaryContainer su primaryContainer | 13.17 |
| secondary su surface | 7.58 |
| error su surface | 6.54 |
| dead su background / surface | 4.62 / 4.91 |
| favorite su surface | 5.54 |
| outline su background | 4.30 (solo elementi UI) |

Il chiaro è secondario: l'app è pensata scura. Non c'è colore dinamico (Material You) per mantenere l'identità.

## 3. Tipografia

`FontFamily.Default` (Roboto / font di sistema HyperOS): nessun download, fallback automatico per CJK, cirillico, arabo ecc. La scala è compatta ma con corpo minimo 12sp e testo di lista a 16sp per la lettura a distanza di braccio. Tutte le dimensioni in `sp` (rispetta il ridimensionamento del sistema; verificare a 130%).

| Stile (`MaterialTheme.pyusicText.*` o `typography`) | Dimensione / peso / interlinea | Uso |
|---|---|---|
| `headlineMedium` | 26 / SemiBold / 32 | titoli grandi (raro) |
| `titleLarge` | 22 / SemiBold / 28 | titolo schermata, header playlist |
| `trackTitle` | 16 / Medium / 21 | titolo brano in lista (max 2 righe) |
| `trackSubtitle` | 13 / Regular / 18 | canale · durata (1 riga) |
| `caption` | 12 / Medium / 16, +0.5 | intestazioni di sezione, contatori |
| `miniTitle` / `miniSubtitle` | 14 Medium 18 / 12 Regular 16 | mini player (1 riga ciascuno) |
| `nowPlayingTitle` | 24 / Bold / 30 | titolo nel player (max 2 righe) |
| `nowPlayingArtist` | 16 / Regular / 22 | canale nel player (1 riga) |
| `time` | 12 / Medium / 16, cifre tabulari | tempi del seek |
| `bodyMedium`, `labelLarge` | 14 / 20 | corpo, pulsanti, voci menu |

## 4. Spaziatura e forme

Griglia 8 dp (4 dp per allineamenti fini): `Dimens.Space4/8/12/16/24/32`. Margine schermata 16 dp. Touch target minimo 48 dp (`Dimens.MinTouch`).

Forme (`Shape.kt`): extraSmall 4 (miniature in riga), small 8 (campi, snackbar), medium 12 (copertina player, mini player, card), large 16, extraLarge 28 (angoli alti dei bottom sheet). Elevazione quasi nulla: la profondità si ottiene con i toni `surfaceContainer*`, non con ombre.

Dimensioni fisse (`Dimens`): riga brano 72, miniatura 56, riga playlist 64, mini player 64 (copertina 48, progresso 2), riga coda 64 (copertina 48), pulsante play 72, area tocco seek 48, copertina player max 360.

## 5. Schermate

Struttura: `Scaffold` con `NavigationBar` (80 dp, Library / Search) e, sopra, il mini player. Il player completo è una superficie espandibile a tutto schermo, non una destinazione di navigazione. Il tasto Indietro lo comprime; poi naviga.

Copertine: `hqdefault` è 480x360 (4:3) con il video 16:9 (480x270) al centro e barre nere di 45 px sopra e sotto. Si mostra il **quadrato centrale 270x270 del video**: box 1:1 con `ContentScale.Crop` (che da solo mostrerebbe 360x360, barre incluse) più `graphicsLayer { scaleX = 4f/3f; scaleY = 4f/3f }` sull'immagine, clippato al box. Se le miniature reali non hanno barre (alcune tracce "Topic" sono già quadrate), verificare su 5 brani e disattivare lo zoom.

### 5.1 Library (a)

```
┌──────────────────────────────┐ 
│ Library                  [+] │  TopAppBar piccola 64dp, [+] = incolla URL
├──────────────────────────────┤
│ ┌──────────────────────────┐ │
│ │ ★  Preferiti        128  >│ │  riga 64dp, in evidenza (surfaceContainer, r12)
│ └──────────────────────────┘ │
│ PLAYLIST                     │  caption
│ ▢  Nome playlist             │  riga 64dp: icona/miniatura 48, nome 1 riga,
│    youtube.com/playlist?l…  ⋮│  url 1 riga (caption); ⋮ = rimuovi
│ ▢  ...                       │
│                              │
│                              │
├──────────────────────────────┤
│ ▢ mini player (64)           │
├──────────────────────────────┤
│ [Library]        [Search]    │  80dp
└──────────────────────────────┘
```
- [+] apre un dialog/sheet "Aggiungi": campo URL (precompilato dagli appunti se è un URL YouTube, con pulsante "Incolla"), campo nome (opzionale, si propone il titolo), "Aggiungi". Se l'URL è una playlist: `addPlaylist`; se è un video: avvia la riproduzione (in `Proposte`: aggiungere a una playlist).
- Rimozione: menu ⋮ → "Rimuovi" → snackbar con "Annulla" (10 s). Nessun dialog di conferma.
- Righe 64 dp, divisori `outlineVariant` solo tra sezioni.

### 5.2 Search (b)

```
┌──────────────────────────────┐
│ ┌──────────────────────┐ [x] │  campo 56dp, r28, in alto; IME action Search
│ │ 🔍 Cerca su YouTube   │     │
│ └──────────────────────┘     │
│ 1  ▢ Titolo del brano che     │  riga 72: rank (24dp, caption) + miniatura 56
│      va su due righe…       ⋮│  + titolo(2) + "Canale · 3:45"; ⋮ 48dp
│ 2  ▢ ...                      │
```
- L'ordine dei risultati resta quello del server; il numero d'ordine è visibile (colonna di 24 dp, `onSurfaceVariant`).
- Tap sulla riga: `playQueue(results, index)`. Menu ⋮ (`DropdownMenu`): Riproduci, Riproduci dopo, Aggiungi alla coda, Preferito / Rimuovi dai preferiti, Avvia radio.
- Stato iniziale: cronologia delle ricerche (chip/righe 48 dp) se disponibile; altrimenti suggerimento.
- La tastiera si chiude con scroll; il campo è ancorato in alto ma la tastiera sale dal basso: accettabile per ricerca testuale.

### 5.3 Playlist / Tracks (c)

```
┌──────────────────────────────┐
│ ←  Nome playlist          🔍 │  TopAppBar; 🔍 apre il filtro in lista
├──────────────────────────────┤
│ [▶ Riproduci] [⤮ Casuale]    │  2 pulsanti (48dp) sotto il titolo; "N brani"
├──────────────────────────────┤
│▌▢ Brano corrente      ♫    ★ │  riga corrente: barra 3dp primary a sinistra,
│   Canale · 3:45              │  fondo playingContainer, icona equalizzatore
│ ▢ Brano normale           ☆ ⋮│  stella 48dp
│ ▢ Brano morto  ✕             │  testo `dead`, miniatura al 40% di opacità, ✕
└──────────────────────────────┘
```
- Il filtro sostituisce il titolo con un campo; filtra per sottostringa (titolo/canale) sulla lista in memoria; "Nessun brano corrisponde" se vuoto.
- Brani morti: non cliccabili per la riproduzione (tap = snackbar "Non disponibile: <motivo se noto>"), il menu offre solo "Rimuovi dai preferiti" se applicabile. Sono saltati dal player.
- Se `PlaylistContent.stale`: banner sottile "Copia salvata, offline" (surfaceVariant, 40 dp, con icona `CloudOff`).
- Preferiti usa lo stesso layout (titolo "Preferiti", senza banner).

### 5.4 Mini player (d)

```
┌──────────────────────────────┐
│▬▬▬▬▬▬▬▬░░░░░░░░░░░░░░░░░░░░░░│  progresso 2dp (decorativo, non interattivo)
│ ▢48  Titolo (1 riga)    ⏮ ▶ ⏭│  altezza 64dp, margine 8dp, r12, surfaceContainer
│      Canale (1 riga)         │
└──────────────────────────────┘
```
- Larghezza = schermo - 16 dp. Elementi: copertina 48, testo flessibile, play/pausa 48x48, avanti 48x48 (indietro opzionale: se manca spazio, solo play + next). Tap sul corpo apre il player; swipe su = apre; swipe orizzontale = brano precedente/successivo (con hint nel contentDescription, e i pulsanti restano per l'accessibilità).
- In caricamento (`loading`): il play diventa `CircularProgressIndicator` 24 dp nello stesso box 48x48.
- Nascosto se `current == null`.

### 5.5 Now Playing (e)

```
┌──────────────────────────────┐
│ ⌄                      ⋮     │  barra 56dp: comprimi, overflow (qualità, timer)
│                              │
│    ┌──────────────────┐      │  copertina quadrata: larghezza - 48dp (max 360),
│    │                  │      │  r12, crossfade 200ms
│    │     (cover)      │      │
│    └──────────────────┘      │
│ Titolo del brano, anche su    │  nowPlayingTitle, max 2 righe       ☆
│ due righe                     │  canale, 1 riga (ellissi)
│ ━━━━━━●━━━━━━━━━━━━━━━━━━━━━ │  slider, area tocco 48dp
│ 1:23                  -2:22  │  `time`
│    ⇄      ⏮   ▶(72)   ⏭   ↻  │  riga controlli: shuffle, prev, play, next, repeat
│ [radio] [timer] [☰ coda]     │  riga azioni 48dp
└──────────────────────────────┘
```
- Ordine verticale per altezza utile (873 dp): barra 56, copertina ≈ 345, testi ≈ 90, seek ≈ 72, controlli 72+, azioni 48; resta aria. Su schermi corti (< 700 dp) la copertina si riduce (peso flessibile, min 200 dp).
- Seek: `Slider` M3 con stato locale durante il trascinamento e `seekTo` al rilascio; tempi a sinistra (trascorso) e destra (rimanente con "-"). Se `durationMs == 0`, slider disabilitato e "--:--".
- Ripetizione: icone `Repeat` (off, `onSurfaceVariant`), `Repeat` (all, `primary` + sfondo `primaryContainer` per non dipendere dal colore), `RepeatOne` (one). Shuffle: on = `primary` + sfondo tonale. Stato anche nel `contentDescription` / `stateDescription`.
- Preferito: stella 48 dp accanto al titolo, `favorite` quando piena.
- "Radio": `getRadio` dal brano corrente e sostituisce/accoda; "Timer": apre sheet con 15/30/45/60 min, "Fine brano", "Annulla" (stato attivo mostrato come chip con tempo residuo).
- Transizione: container transform dal mini player (copertina 48 → grande, titolo che scorre), 300 ms `FastOutSlowIn`; chiusura anche con swipe giù. In caso di "riduci animazioni" -> crossfade.

### 5.6 Queue sheet (f)

`ModalBottomSheet` (altezza ≈ 75% schermo, angoli 28), titolo "Coda · N brani".
```
│ IN RIPRODUZIONE              │
│▌▢ Brano corrente   ♫         │
│ PROSSIMI                     │
│ ≡ ▢ Brano 2           ⋮      │  ≡ = maniglia di trascinamento (48x48)
│ ≡ ▢ Brano 3           ⋮      │
```
- Riga 64 dp, copertina 48. Tap = `skipTo(i)`. ⋮ → "Sposta su", "Sposta giù", "Rimuovi" (alternativa accessibile al drag; richiama `moveInQueue`/`removeFromQueue`). Drag sulla maniglia = `moveInQueue(from, to)` (applicato al rilascio). Swipe orizzontale = rimuovi con snackbar Annulla (reinserisce nella stessa posizione).
- Il brano corrente non è trascinabile né rimovibile dal gesto (solo da menu: "Salta").
- Coda vuota: "La coda è vuota. Aggiungi brani dal menu ⋮ di qualsiasi brano."

### 5.7 Impostazioni / overflow (g)

Non è una schermata autonoma in nav: voce ⋮ del player e della Library apre un `ModalBottomSheet` "Riproduzione":
- **Qualità stream**: tre `RadioButton` in riga da 56 dp: Auto, Opus, HLS (con una riga di descrizione ciascuna, es. "Opus: migliore qualità, più dati").
- **Timer di spegnimento**: voce che apre il selettore del 5.5, mostra "Attivo: 12 min" se in corso.
Nessun'altra impostazione (vedi Proposte).

### 5.8 Stati vuoti, caricamento, errore (h)

| Contesto | Vuoto | Caricamento | Errore |
|---|---|---|---|
| Library | icona `LibraryMusic` 48 dp + "Nessuna playlist. Tocca + per incollare un link." | — | — |
| Preferiti | `StarBorder` + "Nessun preferito. Tocca la stella su un brano." | skeleton 6 righe | — |
| Search | prima della ricerca: cronologia/suggerimento; 0 risultati: `SearchOff` + "Nessun risultato per “query”" | indicatore lineare sotto il campo + skeleton righe | `CloudOff` + "Non riesco a cercare. Controlla la connessione." + pulsante "Riprova" |
| Playlist | "Questa playlist è vuota" | skeleton righe; se esiste la copia in cache (`cachedPlaylist`) si mostra subito con indicatore lineare in alto | con cache: banner "offline" e lista; senza cache: schermo errore con "Riprova" |
| Player | — | play → spinner 24 dp in `loading` | `PlayerState.message` → snackbar |

Snackbar: sopra il mini player (ancorato sopra la bottom bar), durata breve 4 s, azione opzionale ("Annulla", "Riprova"), testo da `PlayerState.message` poi `clearMessage()`. Esempio: "Saltato: video non disponibile".

## 6. Inventario componenti

| Componente | Parametri principali | Stati |
|---|---|---|
| `CoverImage(url, size, shape, dimmed)` | Coil `AsyncImage`, crop quadrato (v. sopra), crossfade | loading (placeholder `coverPlaceholder`), error (icona `MusicNote`), dimmed (morto) |
| `TrackRow(track, rank?, isCurrent, isPlaying, onClick, onToggleFav, onMenu)` | altezza 72, titolo 2 righe | normal, current(+playing: equalizzatore animato solo se `isPlaying`, altrimenti statico), dead, favorite, pressed, disabled |
| `TrackMenu(track, actions)` | DropdownMenu: Riproduci, Riproduci dopo, In coda, Preferito, Radio | morto: solo azioni valide |
| `PlaylistRow(ref, onClick, onRemove)` | 64 dp | normal, pressed |
| `FavoritesEntry(count, onClick)` | card 64 dp | normal |
| `AddUrlSheet(onAdd)` | url, nome | idle, invalid URL (errore sotto il campo), submitting |
| `SearchField(query, onSearch, history)` | IME Search, clear | vuoto, focus, loading |
| `FilterField(value, onChange, onClose)` | nella TopAppBar | aperto/chiuso |
| `MiniPlayer(state, onOpen, onToggle, onNext, onPrev)` | 64 dp | hidden, paused, playing, loading |
| `NowPlayingScreen(state, controller…)` | container transform | cover loading, nessuna durata, errore |
| `SeekBar(positionMs, durationMs, onSeek)` | tempi, drag locale | disabled, dragging |
| `PlayerControls(...)` | shuffle/prev/play/next/repeat | shuffle on/off, repeat off/all/one, loading |
| `QueueSheet(state, onSkip, onRemove, onMove)` | LazyColumn riordinabile | vuota, drag attivo |
| `SleepTimerSheet`, `StreamQualitySheet` | opzioni | timer attivo/non attivo |
| `StatusView(kind, message, action)` | empty / error / offline | |
| `SkeletonRow()` | shimmer assente (solo blocchi `surfaceVariant` statici, per movimento ridotto) | |
| `PyusicSnackbarHost(message)` | collegato a `PlayerState.message` | |

Nota liste: lo stesso `Track.id` può comparire due volte (coda, radio). Come chiave `LazyColumn` usare `"$id#$index"` o un contatore, non solo `id`, per evitare crash `Key already used`.

## 7. Interazioni

- Tap riga = riproduce da lì (`playQueue`). Long-press riga = apre lo stesso menu ⋮ (scorciatoia, mai unico accesso).
- Swipe riga verso destra (Library/Search/Playlist): "Riproduci dopo" con snackbar; verso sinistra: preferito on/off. Sono scorciatoie; l'equivalente esiste sempre nel menu ⋮ e come `customActions` TalkBack.
- Mini player: swipe su = apre; swipe sx/dx = successivo/precedente.
- Player: swipe giù = comprime; doppio tap su copertina non usato.
- Queue: drag dalla maniglia, swipe per rimuovere, Annulla in snackbar.
- Haptics: `LongPress` e al completamento del drag, niente altro.
- Tasto Indietro: chiude sheet → comprime player → naviga indietro → esce.

## 8. Matrice degli stati di una riga brano

| Stato | Testo | Miniatura | Icone | Fondo |
|---|---|---|---|---|
| normale | onSurface / onSurfaceVariant | 100% | stella contorno | trasparente |
| corrente | titolo `playing` | 100% | equalizzatore (animato solo in play) + barra sinistra 3 dp | playingContainer |
| preferito | normale | 100% | stella piena `favorite` | invariato |
| morto | `dead`, nessun pulsante play | 40% | croce `Cancel` 24 dp al posto dell'equalizzatore, stella nascosta | trasparente |
| caricamento | skeleton | blocco | — | — |
| pressed | ripple | — | — | `onSurface` 10% |
| corrente + preferito | combinati | | | |

## 9. Accessibilità

- [ ] Touch target >= 48x48 dp (anche stella, maniglia, mini play).
- [ ] Contrasto >= AA per ogni testo (tabelle in 2); elementi UI >= 3:1.
- [ ] `contentDescription` su ogni icona-pulsante ("Riproduci", "Pausa", "Aggiungi ai preferiti"…), `null` per decorative.
- [ ] Stato non solo con colore: croce per morto, forma stella, barra+icona per corrente, sfondo tonale per shuffle/repeat.
- [ ] `stateDescription` su shuffle/repeat/preferito; `Modifier.semantics { customActions }` per swipe e menu su righe.
- [ ] Slider con `contentDescription` "Posizione" e `stateDescription` "1:23 di 3:45".
- [ ] Testo scalabile fino a 200%: righe `heightIn(min = 72.dp)`, non altezze fisse.
- [ ] Rispetto di "Rimuovi animazioni".
- [ ] Ordine di focus: contenuto, mini player, bottom bar.
- [ ] Snackbar annunciate (`LiveRegion`).

## 10. Ordine di costruzione

1. Tema (fatto) + `MainActivity` con `PyusicTheme` e `Scaffold` con bottom bar vuota.
2. `CoverImage`, `TrackRow`, `StatusView`, `SkeletonRow` (con preview in tutti gli stati).
3. Playlist/Tracks detail con lista di prova e filtro (valida i 300 brani).
4. `MiniPlayer` + `PlayerController` collegato (play/pausa/next).
5. Search + menu azioni (`TrackMenu`) + snackbar `message`.
6. Library (playlist, preferiti, aggiungi URL).
7. `NowPlayingScreen` + `SeekBar` + transizione dal mini.
8. `QueueSheet` con riordino.
9. Sleep timer, qualità stream (sheet), radio.
10. Rifinitura: swipe, long-press, TalkBack, scala font 200%, tema chiaro.

## 11. Proposte (fuori dalla lista richiesta, da approvare)

- Aggiungere un video singolo a una playlist salvata, o "Salva questa ricerca/radio come playlist".
- Pulsante "Cancella coda" e "Riproduci tutto in ordine casuale" nella Library su Preferiti.
- Scheda "Cronologia" (ultimi brani riprodotti), oltre alla cronologia delle ricerche.
- Impostazione tema (sistema/scuro/chiaro) e riduzione dati (solo Wi-Fi).
- Widget o notifica media con copertina (Media3 la fornisce già: allineare i colori).

## 12. Stato implementazione

Fatto (package `com.pyusic.app.ui`): shell con bottom nav + mini player + Now Playing espandibile + snackbar (`PyusicRoot`, `AppViewModel`); Library (playlist, Preferiti, aggiungi URL con incolla/validazione, rimuovi con Annulla, impostazioni di riproduzione); Playlist/Preferiti (cache + refresh, filtro, banner offline, morti, stella, brano corrente, swipe, long-press, menu); Search (cronologia della sessione, errore/riprova); Now Playing (seek, controlli, shuffle/repeat, preferito, radio, timer, qualità stream); coda con rimuovi (swipe/menu + Annulla), sposta su/giù.

Deviazioni:
- Nessun drag & drop nella coda (era opzionale): riordino con "Sposta su/giù".
- La coda è un pannello nella stessa finestra del player e non un `ModalBottomSheet`: una finestra dialog nasconde la snackbar "Annulla" e ne blocca i tocchi.
- Transizione mini -> player: slide verticale 300 ms (crossfade con "Rimuovi animazioni"), non un vero container transform.
- Timer: solo 15/30/45/60 e Annulla ("Fine brano" richiederebbe un'estensione di `PlayerController`).
- Aggiunta di un video singolo: parte la riproduzione con titolo provvisorio (l'id), perché il repository non espone i metadati di un video.
- Cronologia ricerche solo in memoria (non persiste tra i riavvii).
- Copertine "Topic": solo crop, senza zoom 4/3.
- `PlaybackService.onAddMediaItems`: la modalità stream viene letta una volta per batch invece che una volta per brano (chiamata Python sul main thread: bloccava la UI con code da 200 brani).
