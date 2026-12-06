# Pyusic Android — specifica di design (v2, stile TUI-touch)

Stato: **versione 2** (2026-12-05), riscrive la v1 (Material 3 tondeggiante, verde acqua). Target: POCO F5, Android 15, 1080x2400 (≈ 393x873 dp). Stack: Compose, Material 3 solo come base tecnica (`ColorScheme`, `Typography`, `Shapes`), Coil 3. **Niente `material-icons-extended`**: nessuna icona Material, nessuna emoji. Codice del tema: `android/app/src/main/java/com/pyusic/app/ui/theme/`.

Origine della richiesta (Fase 3b, voci 6-7 di `PLAN-ANDROID.md`): UI "informatica", con le vibes della TUI Linux (`pyusic/tui/app.py`: `DEFAULT_PALETTE`, pannelli con bordo e titolo, barra `━━━●───`, glifi `★ > = ✗`), temi selezionabili, adatta al tocco; interfaccia in inglese con traduzione italiana (selettore lingua nelle Impostazioni, predefinito inglese).

Cosa si porta dalla TUI e cosa cambia: sono uguali palette (chiavi e valori di Catppuccin Mocha), pannelli con titolo nel bordo, barra di avanzamento, righe brano (stato + titolo + canale), `✗` per i morti, titolo barrato. Cambiano: bersagli tocco >= 48 dp (la TUI ha righe da 1 carattere), un solo pannello principale per schermata, azioni per riga raccolte in `⋮`, gesture swipe, e l'accento della palette si usa meno (solo stato corrente, selezione, azioni primarie).

Indice: 1 Principi · 2 Font e glifi · 3 Tipografia · 4 Forme e spaziatura · 5 Temi e contrasto · 6 Mappatura Material3 · 7 Schermate · 8 Gesture · 9 Animazioni · 10 Accessibilità · 11 Componenti · 12 Ordine di implementazione · 13 Punti aperti · 14 Storico v1 · Appendice A (script contrasto).

## 1. Principi

1. **Terminale, ma con le dita.** Monospazio ovunque, angoli vivi, bordi da 1 dp, titoli nel bordo del pannello, glifi testuali. Nessuna ombra, nessun gradiente, nessuna icona Material, nessuna emoji. L'unica immagine a colori è la copertina.
2. **Una mano, pollice in basso.** Navigazione, mini player e azioni frequenti stanno nel terzo inferiore; in alto titolo schermata e azioni rare.
3. **Mai solo il colore.** Ogni stato ha un glifo o una forma oltre al colore: preferito `◆`/`◇`, morto `✗` + titolo barrato, scaricato `↧`, corrente `▶`/`‖` + barra `▌`, selezionato `(•)`. I toni dei temi cambiano, i glifi no.
4. **Il contenuto è imprevedibile.** Titoli lunghi (ellissi, 2 righe a font grande), alfabeti non latini (fallback di sistema, non monospazio: non fare calcoli di colonne sui titoli), 0 risultati, 300 brani (`LazyColumn` con chiave `"$id#$index"`).
5. **Movimento minimo.** Solo slide del player/sheet e dissolvenza della copertina; tutto spento con "Rimuovi animazioni" (sezione 9).
6. **Tutto dal tema.** Nessun colore, nessuna dimensione di font, nessun glifo scritto a mano nei componenti: `MaterialTheme.pyusic`, `MaterialTheme.pyusicText`, oggetto `Glyph`. Nessuna stringa nel codice (`res/values/strings_*.xml` + `values-it`).

## 2. Font e alfabeto dei glifi

### 2.1 Font

**JetBrains Mono, variante "NL" (no ligatures)**, licenza SIL OFL 1.1 (uso e inclusione nell'APK liberi; includere `OFL.txt` in `assets/licenses/` e citarlo in About). Versione verificata: 2.304 (https://github.com/JetBrains/JetBrainsMono, release `JetBrainsMono-2.304.zip`, cartella `fonts/ttf`).

- File da copiare in `android/app/src/main/res/font/` (nomi minuscoli con underscore, obbligatori per Android): `jetbrains_mono_nl_regular.ttf`, `jetbrains_mono_nl_medium.ttf`, `jetbrains_mono_nl_bold.ttf` (≈ 200 KB l'uno, ≈ 600 KB in totale). Una `FontFamily` con tre `Font(resId, weight)`: Regular 400, Medium 500, Bold 700. Non servono corsivi né la variabile.
- Si usa la **NL** e non la normale perché la normale ha ligature (`->`, `!=`, `==`, `www`) che deformerebbero titoli di brani e URL; la NL non ha nemmeno la tabella GSUB (verificato).
- Avanzamento uniforme: 600/1000 em, cioè **0,6 × font size**. A 14 sp un carattere è 8,4 dp: schermo da 393 dp con margini da 12 dp = 369 dp utili ≈ **44 colonne**. I wireframe sotto sono a 40 colonne per stare larghi.
- Alternative libere equivalenti, se un giorno servisse: Iosevka (OFL), Fira Code/Mono (OFL), DejaVu Sans Mono (licenza Bitstream Vera). Non provate: la copertura sotto è stata verificata solo per JetBrains Mono.

### 2.2 Verifica copertura glifi (eseguita davvero)

Con `fontTools` (`getBestCmap()`) su tutti i pesi statici NL (Thin … ExtraBold) e sul variabile `JetBrainsMono[wght].ttf`, per i **78 caratteri** dell'alfabeto di questa specifica (tabella 2.3 più box-drawing, barre e punteggiatura):

```
JetBrainsMonoNL-Regular.ttf   glifi: 78 mancanti: nessuno
JetBrainsMonoNL-Medium.ttf    glifi: 78 mancanti: nessuno
JetBrainsMonoNL-Bold.ttf      glifi: 78 mancanti: nessuno
(+ ExtraBold, ExtraLight, Light, SemiBold, Thin, variabile: nessuno mancante)
```

Insieme usato (tutto coperto): box-drawing `┌ ┐ └ ┘ ─ │ ├ ┤ ┬ ┴ ┼ ━`; forme `● ○ ◆ ◇ ◌ ◔ ▶ ◀ ▸ ▾ ▴ ◂`; blocchi `▌ █ ░ ▒ ▁ ▂ ▃ ▄ ▅ ▆ ▇ ▏ ▎`; frecce `← → ↑ ↓ ↧ ⌄ ⌃`; simboli `✓ ✗ ✕ × ‖ « » ≡ ∷ ⋮ ∞ ↔ ≈ · • … ⏎` e ASCII `/ + - ! ? % [ ] ( ) < > * # ~ _ : .`.

**Candidati NON coperti (non usarli, cadrebbero sul font emoji di sistema):** `★ ☆ ♥ ♡` (preferito), `♪ ♫`, `⏮ ⏭ ⏸ ⏯ ⏹ ⏺ ⏵`, `⇄ ⤮ ↻ ↺ ⟳` (shuffle/repeat), `☰`, `✔ ✘ ✖`, `⌕`, `⠿` (braille, maniglia), `◐ ◷ ◴`, `⚑`. Per questo il preferito è `◆/◇` e non `★` (che era nella TUI), shuffle/repeat sono `↔`/`∞`, play/avanti/indietro sono `▶`, `▶|`, `|◀` (due caratteri), la pausa è `‖`.

**Regola anti-emoji:** poiché ogni glifo dell'alfabeto è nel font, Compose non ricade mai sul font emoji; non usare mai `U+FE0F` né caratteri fuori dall'allowlist. `tests/test_android_lint.py` (onda 1) deve controllare che i valori di `strings*.xml` e le costanti di `Glyph` contengano solo caratteri dell'allowlist (ASCII + i 78 sopra + lettere accentate/IT). I titoli di brani con emoji reali (arrivano da YouTube) restano com'è: sono contenuto, non UI.

### 2.3 Alfabeto dei glifi (unica fonte: oggetto `Glyph` + stringhe `cd_*`)

I glifi sono decorativi per TalkBack (`clearAndSetSemantics`): il significato è nel `contentDescription` del bottone o nel `stateDescription` della riga. Descrizioni in inglese (predefinito) / italiano.

| Glifo | Significato | Chiave `strings` | contentDescription EN | contentDescription IT |
|---|---|---|---|---|
| `◆` | preferito (acceso) | `cd_fav_on` | Remove from favorites | Rimuovi dai preferiti |
| `◇` | non preferito | `cd_fav_off` | Add to favorites | Aggiungi ai preferiti |
| `↧` | scaricato (disponibile offline) | `cd_downloaded` | Downloaded | Scaricato |
| `↓` + `42%` | download in corso | `cd_downloading` | Downloading, 42 percent | Download in corso, 42 per cento |
| `◌` | in coda di download | `cd_queued` | Queued for download | In coda per il download |
| `!` | errore (download, sync, rete) | `cd_error` | Error | Errore |
| `✗` | brano morto / non disponibile | `cd_dead` | Unavailable | Non disponibile |
| `▶` | play (comando) · brano corrente in riproduzione (riga) | `cd_play` / `cd_now_playing` | Play / Now playing | Riproduci / In riproduzione |
| `‖` | pausa (comando) · brano corrente in pausa (riga) | `cd_pause` / `cd_now_paused` | Pause / Paused | Pausa / In pausa |
| `▶\|` | brano successivo | `cd_next` | Next track | Brano successivo |
| `\|◀` | brano precedente | `cd_prev` | Previous track | Brano precedente |
| `↔` | shuffle | `cd_shuffle` (+ stateDescription on/off) | Shuffle | Casuale |
| `∞` / `∞1` | repeat tutto / repeat un brano | `cd_repeat` (+ stateDescription off/all/one) | Repeat | Ripeti |
| `⋮` | menu (azioni del brano o della schermata) | `cd_menu` | More actions | Altre azioni |
| `≡` | coda | `cd_queue` | Queue | Coda |
| `∷` | maniglia di trascinamento | `cd_drag` | Reorder. Use actions to move up or down | Riordina. Usa le azioni per spostare su o giù |
| `◔` | timer di spegnimento | `cd_sleep` | Sleep timer | Timer di spegnimento |
| `/` | cerca / filtra | `cd_search` | Search | Cerca |
| `+` | aggiungi / nuova playlist | `cd_add` | Add | Aggiungi |
| `×` | chiudi / cancella testo / annulla download | `cd_clear` / `cd_cancel` | Clear / Cancel | Cancella / Annulla |
| `←` | indietro | `cd_back` | Back | Indietro |
| `⌄` / `⌃` | comprimi / espandi il player | `cd_collapse` / `cd_expand` | Collapse player / Expand player | Riduci il player / Espandi il player |
| `›` | apri / vedi tutto | (decorativo) | | |
| `✓` | già presente / completato | `cd_done` | Done | Fatto |
| `▌` | barra del brano corrente / riga selezionata | (decorativo) | | |
| `(•)` `( )` | casella selezionata / vuota | role `Checkbox` + `toggleableState` | Selected / Not selected | Selezionato / Non selezionato |
| `(•)` `( )` | opzione scelta / non scelta | role `RadioButton` | Selected / Not selected | Selezionata / Non selezionata |
| `━ ● ─` | barra avanzamento: piena, cursore, vuota | role `ProgressBar`/slider | Position, 1:23 of 3:45 | Posizione, 1:23 di 3:45 |
| `░` | segnaposto di caricamento (skeleton) | nascosto, `liveRegion` "Loading" | Loading | Caricamento |
| `…` `·` | ellissi, separatore | (decorativo) | | |

Regola: nessun glifo è la **sola** informazione; accanto compare testo ("42%", "12/42") oppure il bottone ha un'etichetta accessibile.

## 3. Tipografia

Famiglia unica `PyusicMono` (JetBrains Mono NL). Dimensioni in `sp` (seguono il ridimensionamento di sistema; verificare a 130% e 200%). Corpo minimo 12 sp. Interlinea ≈ 1,4. `letterSpacing = 0`. Niente `includeFontPadding` (`PlatformTextStyle(includeFontPadding = false)`).

| Stile (`MaterialTheme.pyusicText.*`) | sp / peso / interlinea | Uso |
|---|---|---|
| `screenTitle` | 18 / Bold / 24 | `┌ Library ┐` in testata |
| `panelTitle` | 12 / Bold / 16 | titolo nel bordo del pannello (accento se il pannello ha il fuoco) |
| `rowTitle` | 14 / Regular / 20 (Medium se corrente) | titolo brano/playlist, 1 riga (2 righe se font scale > 130%) |
| `rowSub` | 12 / Regular / 16 | canale · durata · glifi di stato |
| `body` | 14 / Regular / 20 | testo di Impostazioni, messaggi |
| `button` | 14 / Medium / 20 | testo dei bottoni `[ Play ]` |
| `label` | 12 / Medium / 16 | intestazioni, contatori, chip |
| `time` | 12 / Regular / 16 | tempi del seek |
| `nowTitle` | 20 / Bold / 26 | titolo nel player (max 2 righe) |
| `nowSub` | 14 / Regular / 20 | canale nel player |
| `glyphLarge` | 28 / Regular / 32 | `▶`/`‖` nel bottone play da 72 dp |
| `glyphMid` | 20 / Regular / 24 | `|◀ ▶| ↔ ∞` nei controlli |

Mappatura `Typography` M3: `titleLarge`=screenTitle, `titleMedium`=rowTitle, `titleSmall`=panelTitle, `bodyLarge/Medium`=body, `bodySmall`=rowSub, `labelLarge`=button, `labelMedium/Small`=label. Un solo peso maiuscolo (Bold) per titoli, Medium per interazione/corrente, Regular altrove. Niente maiuscolo forzato né corsivo: la TUI usa minuscole per i titoli di pannello (`playlists`, `now playing`); su Android i titoli sono in Title Case inglese (`Library`, `Now playing`).

## 4. Forme e spaziatura

- **Forme:** `RectangleShape` ovunque (`Shapes` M3 tutti a 0 dp). Nessuna elevazione né ombra: la profondità viene dai toni (`background` < `lighter_background` < `selection`).
- **Bordi:** 1 dp. *Cornice di pannello* (decorativa) in `muted`; *controllo interattivo* (bottone, campo, casella) in `outline` = `dark_foreground` (contrasto >= 3:1, vedi 5); *fuoco/attivo* in `accent`, spessore 2 dp.
- **Pannello (`Panel`):** rettangolo con bordo da 1 dp; il titolo ` Library ` è testo (`panelTitle`) sulla linea superiore, a 12 dp dall'angolo sinistro, con sfondo = sfondo di schermata per "tagliare" la linea (come `border_title` di Textual). Opzionale `subtitle` a destra (`border_subtitle`, es. `42 tracks`). Padding interno 8 dp, spazio tra pannelli 12 dp. Un pannello cliccabile ha stato premuto = riempimento `selection`.
- **Testata schermata:** testo letterale `┌ Library ┐` in `screenTitle`, colore `accent`, altezza 56 dp, azioni a destra come bottoni-glifo 48x48.
- **Titoli nel testo, non nel disegno:** le cornici si disegnano con `Canvas` (linee da 1 dp, allineate ai pixel), non con caratteri `┌─┐`, per non dipendere dalla larghezza del carattere; nei wireframe sotto appaiono come box-drawing solo per leggibilità.
- **Griglia:** 4 dp; margine di schermata 12 dp; padding riga 8 dp.
- **Dimensioni fisse (`Dimens`):** testata 56 · riga brano 56 (min, cresce col font) · riga playlist 56 · riga cronologia 48 · bottone 48 alto (larghezza min 64) · bottone-glifo 48x48 · campo 48 · mini player 56 · barra di navigazione 56 · coperture: riga 40x40, mini 40x40, player max 360x360 (larghezza schermo − 48) · bottone play 72x56 · seek area tocco 48 alto · maniglia 48x56 · snackbar 48.
- **Pressione:** niente ripple tondo; stato premuto = riempimento `selection` (indicazione custom `PyusicIndication`). **Fuoco** (tastiera/TalkBack/switch): bordo accent 2 dp.
- **Copertina (`CoverImage`):** quadrato con bordo 1 dp `muted`, angoli vivi. Sorgente `maxresdefault.jpg` (16:9, senza bande): `ContentScale.Crop` sul **quadrato centrale** senza zoom; ripiego `hqdefault.jpg` (480x360 con barre nere sopra e sotto): crop + `graphicsLayer` scala 4/3 come nella v1 (la Fase 3b/voce 8 decide l'ordine). Placeholder durante il caricamento: quattro righe di `░` nel colore `muted` (nessun glifo musicale esiste nel font); errore di caricamento: `!` centrato in `dark_foreground`.

## 5. Temi e contrasto

Sei temi, scelti in Impostazioni → Theme (anteprima immediata, salvato in `settings["theme"]` come `mocha | tokyo | gruvbox | nord | rosepine | latte`, predefinito `mocha`). Ogni tema è una palette con **le chiavi della TUI** (`DEFAULT_PALETTE` / `colors.toml` di Omarchy): `background, dark_background, lighter_background, foreground, dark_foreground, accent, muted, selection, red, yellow, green, magenta, cyan, blue` (+ `mode` = dark/light). La chiave `darker_background` della TUI non serve su telefono. Il tema Omarchy corrente del PC non è leggibile dal telefono: si sceglie a mano.

Uso dei ruoli nella UI: `background` sfondo schermata · `dark_background` barra di navigazione, mini player, campi, testata · `lighter_background` pannelli, sheet, righe del menu · `selection` riga premuta/selezionata/filtro attivo · `foreground` testo primario · `dark_foreground` testo secondario, bordi dei controlli · `muted` cornici decorative, divisori, tracce disabili · `accent` titolo schermata, brano corrente, azione primaria, fuoco · `red` errore/rimuovi · `yellow` preferito/avviso · `green` scaricato/ok · `cyan` download in corso/info · `magenta` evidenza secondaria (Discover) · `blue` link/info.

### 5.1 Valori (Android)

Valori **finali per Android**. Un asterisco `*` marca i valori corretti rispetto alla palette originale del tema perché non passavano il contrasto (originali nell'output dello script, appendice A). Mocha è la palette della TUI; sul PC resta com'è, solo su Android `dark_foreground` e `selection` sono leggermente corretti.

| Chiave | Mocha | Tokyo Night | Gruvbox | Nord | Rosé Pine | Latte |
|---|---|---|---|---|---|---|
| `mode` | dark | dark | dark | dark | dark | light |
| `background` | `#1e1e2e` | `#1a1b26` | `#282828` | `#2e3440` | `#191724` | `#eff1f5` |
| `dark_background` | `#181825` | `#16161e` | `#1d2021` | `#272c36` | `#14121f` | `#e6e9ef` |
| `lighter_background` | `#313244` | `#292e42` | `#3c3836` | `#3b4252` | `#26233a` | `#ccd0da` |
| `foreground` | `#cdd6f4` | `#c0caf5` | `#ebdbb2` | `#d8dee9` | `#e0def4` | `#4c4f69` |
| `dark_foreground` | `#979cac`* | `#8c95b7`* | `#b0a290`* | `#a5b2bd`* | `#908caa` | `#565964`* |
| `accent` | `#89b4fa` | `#7aa2f7` | `#fabd2f` | `#88c0d0` | `#c4a7e7` | `#0a4cd2`* |
| `muted` | `#585b70` | `#414868` | `#665c54` | `#4c566a` | `#6e6a86` | `#9ca0b0` |
| `selection` | `#414354`* | `#283860`* | `#504945` | `#3f4858`* | `#403d52` | `#cbcfd6`* |
| `red` | `#f38ba8` | `#f7768e` | `#fb7d70`* | `#d8a1a3`* | `#eb6f92` | `#af0f32`* |
| `yellow` | `#f9e2af` | `#e0af68` | `#fabd2f` | `#ebcb8b` | `#f6c177` | `#764f0d`* |
| `green` | `#a6e3a1` | `#9ece6a` | `#b8bb26` | `#a3be8c` | `#8dbf9d` | `#26641c`* |
| `magenta` | `#f5c2e7` | `#bb9af7` | `#d58ea1`* | `#c4a6bd`* | `#ebbcba` | `#a01b7b`* |
| `cyan` | `#94e2d5` | `#7dcfff` | `#8ec07c` | `#8fbcbb` | `#9ccfd8` | `#0b6263`* |
| `blue` | `#89b4fa` | `#7aa2f7` | `#89a99c`* | `#93b2cd`* | `#5b9bb5` | `#0a4cd2`* |


Correzioni fatte (colore originale → Android):

- **Mocha**: `dark_foreground` #7f849c → #979cac; `selection` #45475a → #414354
- **Tokyo Night**: `dark_foreground` #565f89 → #8c95b7; `selection` #33467c → #283860
- **Gruvbox**: `dark_foreground` #a89984 → #b0a290; `red` #fb4934 → #fb7d70; `magenta` #d3869b → #d58ea1; `blue` #83a598 → #89a99c
- **Nord**: `dark_foreground` #7b88a1 → #a5b2bd; `selection` #434c5e → #3f4858; `red` #bf616a → #d8a1a3; `magenta` #b48ead → #c4a6bd; `blue` #81a1c1 → #93b2cd
- **Rosé Pine**: nessuna correzione (palette originale; blu/verde/cyan derivati dove Rosé Pine non ne ha)
- **Latte**: `dark_foreground` #6c6f85 → #565964; `accent` #1e66f5 → #0a4cd2; `selection` #bcc0cc → #cbcfd6; `red` #d20f39 → #af0f32; `yellow` #df8e1d → #764f0d; `green` #40a02b → #26641c; `magenta` #ea76cb → #a01b7b; `cyan` #179299 → #0b6263; `blue` #1e66f5 → #0a4cd2


Note sui temi: Gruvbox usa il giallo `#fabd2f` come accento (l'arancione `#fe8019` faceva < 4,5:1 su `selection`); quindi `accent` e `yellow` coincidono in quel tema, e il preferito `◆` non si distingue dall'accento per colore (si distingue per forma). Rosé Pine non ha un verde né un rosso ben contrastato: `green #8dbf9d` e `blue #5b9bb5` sono derivati (Pine `#31748f` non passava). In Nord il rosso corretto `#d8a1a3` è un rosa pallido. Nel chiaro i colori semantici sono molto scuri (giallo → marrone `#764f0d`) per rispettare 4,5:1 su pannelli grigio-azzurri: è il costo del contrasto AA su Latte.

### 5.2 Rapporti di contrasto (WCAG 2.x)

Soglie: testo >= 4,5:1; componenti UI e bordi dei controlli >= 3:1. Testo verificato su `background`, `dark_background`, `lighter_background` (e `selection` per `foreground` e `accent`, che sono gli unici usati sulla riga selezionata; il testo secondario su una riga selezionata usa `foreground`). Testo sul fondo dell'accento (`on_accent`, testo di bottone pieno): `dark_background` nei temi scuri, `background` nel chiaro. Il valore `muted` è usato **solo** per cornici decorative di pannello (non identificano un controllo: esenti da 1.4.11) e mai per testo; `selection` come riempimento non è mai l'unico indicatore (c'è sempre `▌` o `(•)`). Il riepilogo qui sotto è l'output reale dello script dell'appendice A, eseguito con Python 3 (formule WCAG: `L = 0,2126 R + 0,7152 G + 0,0722 B` linearizzati, `(L1+0,05)/(L2+0,05)`):

<details><summary>Output completo dello script (6 temi, tutte le coppie)</summary>

```text

=== Catppuccin Mocha (dark) ===
originale: 3 coppie sotto soglia: dark_foreground/back=4.44, dark_foreground/ligh=3.40, accent/sele=4.33
correzioni: dark_foreground #7f849c->#979cac, selection #45475a->#414354
ruolo (testo >=4.5)        bg   dark  light    sel
foreground              11.34  12.14   8.69   6.74  OK
dark_foreground          5.99   6.41   4.59         OK
accent                   7.79   8.34   5.97   4.63  OK
red                      7.08   7.58   5.43         OK
yellow                  12.91  13.81   9.89         OK
green                   11.03  11.81   8.46         OK
magenta                 10.74  11.50   8.23         OK
cyan                    11.01  11.79   8.44         OK
blue                     7.79   8.34   5.97         OK
on_accent = dark_background (#181825) su accent: 8.34  OK
on_accent su riempimenti M3: red=7.58, magenta=11.50, cyan=11.79  OK
componenti outline(dark_foreground) su bg/dark/light: 5.99/6.41/4.59  (>=3 richiesto) OK
componenti accent su bg/dark/light: 7.79/8.34/5.97 OK
info (non richiesto): muted/bg=2.46 (solo cornici decorative), selection/bg=1.68

=== Tokyo Night (dark) ===
originale: 4 coppie sotto soglia: dark_foreground/back=2.76, dark_foreground/dark=2.91, dark_foreground/ligh=2.17, accent/sele=3.61
correzioni: dark_foreground #565f89->#8c95b7, selection #33467c->#283860
ruolo (testo >=4.5)        bg   dark  light    sel
foreground              10.59  11.14   8.32   7.13  OK
dark_foreground          5.78   6.08   4.54         OK
accent                   6.79   7.14   5.33   4.57  OK
red                      6.46   6.80   5.08         OK
yellow                   8.55   8.99   6.72         OK
green                    9.35   9.84   7.35         OK
magenta                  7.39   7.77   5.81         OK
cyan                     9.96  10.48   7.83         OK
blue                     6.79   7.14   5.33         OK
on_accent = dark_background (#16161e) su accent: 7.14  OK
on_accent su riempimenti M3: red=6.80, magenta=7.77, cyan=10.48  OK
componenti outline(dark_foreground) su bg/dark/light: 5.78/6.08/4.54  (>=3 richiesto) OK
componenti accent su bg/dark/light: 6.79/7.14/5.33 OK
info (non richiesto): muted/bg=1.91 (solo cornici decorative), selection/bg=1.49

=== Gruvbox (dark) ===
originale: 5 coppie sotto soglia: dark_foreground/ligh=4.17, red/back=4.29, red/ligh=3.37, magenta/ligh=4.23, blue/ligh=4.31
correzioni: dark_foreground #a89984->#b0a290, red #fb4934->#fb7d70, magenta #d3869b->#d58ea1, blue #83a598->#89a99c
ruolo (testo >=4.5)        bg   dark  light    sel
foreground              10.75  11.95   8.45   6.43  OK
dark_foreground          5.91   6.57   4.65         OK
accent                   8.69   9.67   6.84   5.20  OK
red                      5.81   6.46   4.57         OK
yellow                   8.69   9.67   6.84         OK
green                    7.14   7.94   5.62         OK
magenta                  5.77   6.41   4.53         OK
cyan                     7.01   7.79   5.51         OK
blue                     5.77   6.42   4.54         OK
on_accent = dark_background (#1d2021) su accent: 9.67  OK
on_accent su riempimenti M3: red=6.46, magenta=6.41, cyan=7.79  OK
componenti outline(dark_foreground) su bg/dark/light: 5.91/6.57/4.65  (>=3 richiesto) OK
componenti accent su bg/dark/light: 8.69/9.67/6.84 OK
info (non richiesto): muted/bg=2.26 (solo cornici decorative), selection/bg=1.67

=== Nord (dark) ===
originale: 10 coppie sotto soglia: dark_foreground/back=3.50, dark_foreground/dark=3.92, dark_foreground/ligh=2.82, accent/sele=4.31, red/back=3.05, red/dark=3.42, red/ligh=2.46, magenta/back=4.41, magenta/ligh=3.55, blue/ligh=3.74
correzioni: dark_foreground #7b88a1->#a5b2bd, selection #434c5e->#3f4858, red #bf616a->#d8a1a3, magenta #b48ead->#c4a6bd, blue #81a1c1->#93b2cd
ruolo (testo >=4.5)        bg   dark  light    sel
foreground               9.25  10.36   7.45   6.82  OK
dark_foreground          5.77   6.47   4.65         OK
accent                   6.24   7.00   5.03   4.61  OK
red                      5.68   6.37   4.57         OK
yellow                   8.00   8.97   6.44         OK
green                    6.13   6.87   4.94         OK
magenta                  5.67   6.36   4.57         OK
cyan                     5.99   6.72   4.83         OK
blue                     5.64   6.33   4.55         OK
on_accent = dark_background (#272c36) su accent: 7.00  OK
on_accent su riempimenti M3: red=6.37, magenta=6.36, cyan=6.72  OK
componenti outline(dark_foreground) su bg/dark/light: 5.77/6.47/4.65  (>=3 richiesto) OK
componenti accent su bg/dark/light: 6.24/7.00/5.03 OK
info (non richiesto): muted/bg=1.69 (solo cornici decorative), selection/bg=1.36

=== Rose Pine (dark) ===
originale: 0 coppie sotto soglia: -
correzioni: nessuna
ruolo (testo >=4.5)        bg   dark  light    sel
foreground              13.39  14.02  11.51   7.93  OK
dark_foreground          5.48   5.74   4.71         OK
accent                   8.43   8.83   7.25   5.00  OK
red                      6.07   6.36   5.22         OK
yellow                  10.77  11.28   9.26         OK
green                    8.47   8.87   7.28         OK
magenta                 10.45  10.95   8.99         OK
cyan                    10.37  10.85   8.91         OK
blue                     5.72   5.99   4.91         OK
on_accent = dark_background (#14121f) su accent: 8.83  OK
on_accent su riempimenti M3: red=6.36, magenta=10.95, cyan=10.85  OK
componenti outline(dark_foreground) su bg/dark/light: 5.48/5.74/4.71  (>=3 richiesto) OK
componenti accent su bg/dark/light: 8.43/8.83/7.25 OK
info (non richiesto): muted/bg=3.42 (solo cornici decorative), selection/bg=1.69

=== Catppuccin Latte (light) ===
originale: 25 coppie sotto soglia: foreground/sele=4.39, dark_foreground/back=4.37, dark_foreground/dark=4.06, dark_foreground/ligh=3.20, accent/back=4.34, accent/dark=4.04, accent/ligh=3.18, accent/sele=2.70, red/dark=4.46, red/ligh=3.52, yellow/back=2.31, yellow/dark=2.15, yellow/ligh=1.70, green/back=2.96, green/dark=2.75, green/ligh=2.17, magenta/back=2.34, magenta/dark=2.17, magenta/ligh=1.71, cyan/back=3.31, cyan/dark=3.08, cyan/ligh=2.43, blue/back=4.34, blue/dark=4.04, blue/ligh=3.18
correzioni: dark_foreground #6c6f85->#565964, accent #1e66f5->#0a4cd2, selection #bcc0cc->#cbcfd6, red #d20f39->#af0f32, yellow #df8e1d->#764f0d, green #40a02b->#26641c, magenta #ea76cb->#a01b7b, cyan #179299->#0b6263, blue #1e66f5->#0a4cd2
ruolo (testo >=4.5)        bg   dark  light    sel
foreground               7.06   6.57   5.17   5.11  OK
dark_foreground          6.17   5.74   4.52         OK
accent                   6.24   5.80   4.57   4.51  OK
red                      6.32   5.88   4.63         OK
yellow                   6.42   5.97   4.70         OK
green                    6.36   5.91   4.66         OK
magenta                  6.32   5.88   4.63         OK
cyan                     6.31   5.87   4.62         OK
blue                     6.24   5.80   4.57         OK
on_accent = background (#eff1f5) su accent: 6.24  OK
on_accent su riempimenti M3: red=6.32, magenta=6.32, cyan=6.31  OK
componenti outline(dark_foreground) su bg/dark/light: 6.17/5.74/4.52  (>=3 richiesto) OK
componenti accent su bg/dark/light: 6.24/5.80/4.57 OK
info (non richiesto): muted/bg=2.30 (solo cornici decorative), selection/bg=1.38

--- palette finali ---
Catppuccin Mocha background=#1e1e2e dark_background=#181825 lighter_background=#313244 foreground=#cdd6f4 dark_foreground=#979cac accent=#89b4fa muted=#585b70 selection=#414354 red=#f38ba8 yellow=#f9e2af green=#a6e3a1 magenta=#f5c2e7 cyan=#94e2d5 blue=#89b4fa
Tokyo Night background=#1a1b26 dark_background=#16161e lighter_background=#292e42 foreground=#c0caf5 dark_foreground=#8c95b7 accent=#7aa2f7 muted=#414868 selection=#283860 red=#f7768e yellow=#e0af68 green=#9ece6a magenta=#bb9af7 cyan=#7dcfff blue=#7aa2f7
Gruvbox background=#282828 dark_background=#1d2021 lighter_background=#3c3836 foreground=#ebdbb2 dark_foreground=#b0a290 accent=#fabd2f muted=#665c54 selection=#504945 red=#fb7d70 yellow=#fabd2f green=#b8bb26 magenta=#d58ea1 cyan=#8ec07c blue=#89a99c
Nord background=#2e3440 dark_background=#272c36 lighter_background=#3b4252 foreground=#d8dee9 dark_foreground=#a5b2bd accent=#88c0d0 muted=#4c566a selection=#3f4858 red=#d8a1a3 yellow=#ebcb8b green=#a3be8c magenta=#c4a6bd cyan=#8fbcbb blue=#93b2cd
Rose Pine background=#191724 dark_background=#14121f lighter_background=#26233a foreground=#e0def4 dark_foreground=#908caa accent=#c4a7e7 muted=#6e6a86 selection=#403d52 red=#eb6f92 yellow=#f6c177 green=#8dbf9d magenta=#ebbcba cyan=#9ccfd8 blue=#5b9bb5
Catppuccin Latte background=#eff1f5 dark_background=#e6e9ef lighter_background=#ccd0da foreground=#4c4f69 dark_foreground=#565964 accent=#0a4cd2 muted=#9ca0b0 selection=#cbcfd6 red=#af0f32 yellow=#764f0d green=#26641c magenta=#a01b7b cyan=#0b6263 blue=#0a4cd2
```
</details>

Sintesi dopo le correzioni (valore minimo di ogni gruppo; tutti >= soglia):

| Tema | foreground | dark_foreground | accent | colori semantici (red…blue) | on_accent su accent | outline (componenti) | accent (componenti) |
|---|---|---|---|---|---|---|---|
| Mocha | 6.74 | 4.59 | 4.63 | 5.43 | 8.34 | 4.59 (>=3) | 5.97 (>=3) |
| Tokyo Night | 7.13 | 4.54 | 4.57 | 5.08 | 7.14 | 4.54 (>=3) | 5.33 (>=3) |
| Gruvbox | 6.43 | 4.65 | 5.20 | 4.53 | 9.67 | 4.65 (>=3) | 6.84 (>=3) |
| Nord | 6.82 | 4.65 | 4.61 | 4.55 | 7.00 | 4.65 (>=3) | 5.03 (>=3) |
| Rosé Pine | 7.93 | 4.71 | 5.00 | 4.91 | 8.83 | 4.71 (>=3) | 7.25 (>=3) |
| Latte | 5.11 | 4.52 | 4.51 | 4.57 | 6.24 | 4.52 (>=3) | 4.57 (>=3) |


### 5.3 Colori semantici e loro contrasto

Tutti derivati da chiavi già verificate sopra (>= 4,5:1 su `background`, `dark_background`, `lighter_background`):

| Token `MaterialTheme.pyusic.*` | Chiave palette | Uso | Forma che lo accompagna |
|---|---|---|---|
| `accent` / `onAccent` | `accent` / `dark_background` (scuri), `background` (chiaro) | titolo schermata, azione primaria, fuoco, brano corrente | `▌`, `▶`/`‖` |
| `favorite` | `yellow` | `◆` preferito | forma `◆` vs `◇` |
| `downloaded` | `green` | `↧` | glifo + testo "12/42" |
| `downloading` | `cyan` | `↓` e percentuale | testo "42%" |
| `queued` | `dark_foreground` | `◌` | glifo |
| `dead` | `dark_foreground` | titolo barrato + `✗` | `✗`, barrato |
| `error` | `red` | `!`, errori, "Remove" | `!` + testo |
| `warning` | `yellow` | offline, Wi-Fi non disponibile | testo |
| `success` | `green` | `✓` | `✓` |
| `info` | `blue` | link, versione | testo |
| `highlight` | `magenta` | titolo del pannello Discover | testo |
| `dim` | `dark_foreground` | testo secondario | — |
| `frame` | `muted` | cornici decorative, divisori | — |
| `outline` | `dark_foreground` | bordo di bottoni/campi/caselle/traccia seek (>= 3:1) | — |
| `panel` / `panelDark` | `lighter_background` / `dark_background` | pannelli, sheet / testata e barre | — |
| `selection` | `selection` | riga premuta/selezionata | `▌` o `(•)` |
| `scrim` | nero 60% | sfondo dietro gli sheet | — |
| `isDark` | `mode` | scelta tra icone della barra di stato chiare/scure | — |

## 6. Mappatura palette → Material3 (`ColorScheme`)

Material 3 serve solo da base tecnica (testo, campi, `Scaffold`); ogni tema genera un `ColorScheme` (`darkColorScheme`/`lightColorScheme` secondo `mode`) con questa tabella. Nessun colore dinamico (Material You) né tonal palette generata.

| Ruolo M3 | Chiave palette |
|---|---|
| `primary` / `onPrimary` | `accent` / `on_accent` (`dark_background` o `background`) |
| `primaryContainer` / `onPrimaryContainer` | `selection` / `foreground` |
| `secondary` / `onSecondary` | `magenta` / `on_accent` |
| `secondaryContainer` / `onSecondaryContainer` | `lighter_background` / `foreground` |
| `tertiary` / `onTertiary` | `cyan` / `on_accent` |
| `tertiaryContainer` / `onTertiaryContainer` | `lighter_background` / `foreground` |
| `error` / `onError` | `red` / `on_accent` |
| `errorContainer` / `onErrorContainer` | `lighter_background` / `red` |
| `background` / `onBackground` | `background` / `foreground` |
| `surface` / `onSurface` | `background` / `foreground` |
| `surfaceVariant` / `onSurfaceVariant` | `lighter_background` / `dark_foreground` |
| `surfaceDim`, `surfaceContainerLowest` | `dark_background` |
| `surfaceContainerLow` | `background` |
| `surfaceContainer`, `surfaceContainerHigh`, `surfaceBright` | `lighter_background` |
| `surfaceContainerHighest` | `selection` |
| `outline` | `dark_foreground` |
| `outlineVariant` | `muted` |
| `inverseSurface` / `inverseOnSurface` / `inversePrimary` | `foreground` / `background` / `blue` |
| `scrim` | nero (alpha 0,6 applicato dallo sheet) |
| `surfaceTint` | `accent` (non usato: nessuna elevazione tonale) |

I componenti Material usati direttamente sono pochi (`Scaffold`, `BasicTextField`/`TextField` stilizzato, `SnackbarHost`, `LazyColumn`): il resto sono i componenti di sezione 11, che leggono `MaterialTheme.pyusic` e non i colori M3. `MaterialTheme.pyusic` (`CompositionLocal` fornita da `PyusicTheme`) espone i token della tabella 5.3 più `palette` (le 14 chiavi, per usi eccezionali come la barra di stato). `PyusicTheme(themeId)` sceglie la palette, costruisce `ColorScheme` + `PyusicColors`, applica `Typography`/`Shapes` e imposta la barra di sistema trasparente con icone chiare/scure da `isDark`. Il cambio tema è immediato (nessun riavvio dell'activity).

## 7. Schermate

Convenzioni dei wireframe (circa 40 colonne; 1 colonna ≈ 9 dp): `┌─┐` pannello con titolo nel bordo · `[ Testo ]` bottone con bordo 1 dp, alto 48 dp · `(•)` `[ ]` casella · `(•)` `( )` opzione · `░` skeleton · `▌` barra corrente/selezione. Le quote sono in dp, i bersagli tocco sono >= 48 dp anche quando il glifo è più piccolo (area tocco più grande del disegno). Tutti i testi sono chiavi di `strings` (EN, con traduzione IT); qui compaiono in inglese.

### 7.0 Guscio dell'app (shell)

```
┌ Library ┐                       [ + ]
 (contenuto: scorre)
┌─────────────────────────────────────┐
│▌ Song title – Channel        ‖   ▶| │
└─────────────────────────────────────┘
  [Library]  Search  Downloads Settings
```
- **Barra di navigazione** (56 dp, sfondo `dark_background`, bordo superiore 1 dp `muted`): 4 voci in testo, ognuna 1/4 della larghezza (≈ 98 dp x 56). Attiva = `[Library]` con parentesi, `accent` Bold; inattive `dim` Regular. Ordine: Library, Search, Downloads, Settings. Etichette `nav_library`, `nav_search`, `nav_downloads`, `nav_settings`. Badge download: `Downloads·2` (conteggio in coda) in `downloading`.
- **Mini player** sopra la barra, nascosto se non c'è un brano corrente (7.5). Snackbar sopra il mini player (7.12).
- Il Now Playing è una superficie a tutto schermo che scorre sopra il guscio (non una destinazione di navigazione). Indietro: chiude sheet → comprime il player → torna indietro → esce.
- Edge-to-edge: barre di sistema trasparenti, contenuto con `windowInsetsPadding`; sfondo `background`.

### 7.1 Library

```
┌ Library ┐                       [ + ]
┌ Favorites ──────────────────────────┐
│ ◆ Favorites                  128  › │
└─────────────────────────────────────┘
┌ Playlists ──────────────────── 3 ───┐
│ Pyus Balatrus                     ⋮ │
│ youtube · 42 tracks · ↧ 12/42       │
│─────────────────────────────────────│
│ Road trip                         ⋮ │
│ local · 18 tracks · ↧ 18/18         │
│─────────────────────────────────────│
│ Study                             ⋮ │
│ local · 0 tracks                    │
└─────────────────────────────────────┘
┌ Discover ───────────────────────────┐
│ Suggested track one               ⋮ │
│ Channel · 3:45                      │
│ Suggested track two               ⋮ │
│ Channel · 4:02                      │
│ [ Refresh ]           [ See all › ] │
└─────────────────────────────────────┘
```
- Testata 56: `┌ Library ┐` + `[ + ]` (48x48) che apre lo sheet "Add" (7.7): *New playlist* / *Import YouTube link*.
- **Favorites**: pannello con una sola riga da 56 dp (tap = apre Playlist "Favorites"); a destra il conteggio e `›`.
- **Playlists**: una riga = 56 dp min (2 righe: nome `rowTitle`, sottotitolo `rowSub` `origine · N tracks · stato download`), `⋮` 48x48 a destra. Origine: `youtube` (con URL) oppure `local`. Stato download di playlist: `↧ 12/42` (parziale), `↧ 18/18` (tutta, in `downloaded`), `↓ 42%` mentre scarica, assente se nulla. Tap = apre Playlist. Divisori 1 dp `muted` tra le righe. `⋮` → *Rename* (solo local), *Download all* / *Remove downloads*, *Play*, *Shuffle*, *Delete* (youtube: *Remove*), con snackbar *Undo* 10 s per la rimozione/eliminazione.
- **Discover** (voce 5): pannello (titolo in `highlight`) con 3 suggerimenti (stessa riga di 7.2 ma senza stato numerico), `[ Refresh ]` (rilancia, 48 alto) e `[ See all › ]` (apre 7.8). Tap su un suggerimento = riproduce la lista Discover da lì. Il pannello sta dopo Playlists perché è contenuto "pigro".
- Ordine verticale: Favorites, Playlists, Discover. Scroll unico (`LazyColumn`).
- **Stati**
  - *Vuoto (nessuna playlist)*: il pannello Playlists mostra `No playlists yet.` + `[ New playlist ]` `[ Import link ]` (bottoni 48 alto, affiancati o in colonna se stretti). Favorites con `0`.
  - *Caricamento (apertura app, cache assente)*: 3 righe skeleton (`░░░░░░░░░░░░` nel colore `muted`, 56 dp, nessuna animazione) e `Loading…` annunciato.
  - *Errore* (lettura libreria): pannello con `! Couldn't read your library.` + `[ Retry ]`.
  - *Offline*: la libreria è locale, funziona. Discover: se c'è la cache, righe + riga `! offline · cached 2h ago` (`warning`, 40 dp); altrimenti `! Needs a connection.` e Refresh disabilitato (bordo `muted`, testo `dim`).
  - Discover vuoto (nessun ascolto né preferito): `Play or favorite a few tracks to get suggestions.`

### 7.2 Playlist (e Favorites)

```
┌ Pyus Balatrus ┐          [ / ]  [ ⋮ ]
 42 tracks · 2:51:03 · ↧ 12/42
 [ ▶ Play ] [ ↔ Shuffle ] [ ↓ Download ]
┌ Tracks ─────────────────────── 42 ──┐
│▌▶ Current track that is long…    ◆ ⋮│
│▌  Channel · 3:45 · ↧                │
│ 2 Another track                  ◇ ⋮│
│   Channel · 4:12                    │
│ ✗ Dead track (struck through)     ⋮ │
│   Unavailable · 2:58                │
│ 4 Downloading track              ◇ ⋮│
│   Channel · 3:01 · ↓ 42%            │
└─────────────────────────────────────┘
```
- Testata: `┌ Name ┐` (se lungo: ellissi, nome intero nel `contentDescription`), `[ / ]` apre il filtro, `[ ⋮ ]` menu schermata: *Rename*, *Reorder*, *Delete* (solo local); *Refresh* (solo youtube); *Download all* / *Remove downloads*; *Select*.
- Riga di statistiche (`rowSub`, 24 dp): `N tracks · durata · ↧ x/N`.
- **Azioni di playlist**: tre bottoni da 48 alto, larghezza uguale (≈ 118 dp): `[ ▶ Play ]` (riproduce da capo), `[ ↔ Shuffle ]`, `[ ↓ Download ]`. Il terzo cambia: `[ ↓ Download ]` (nessuno scaricato) → `[ ↓ 42% × ]` mentre scarica (tap = annulla, con `contentDescription` "Cancel download") → `[ ↧ Downloaded ]` (tap = menu *Remove downloads*). In Favorites e local: stessi bottoni. Playlist youtube non ancora scaricabile se offline: disabilitato.
- **Riga brano (`TrackRow`)**, 56 dp min:
  - colonna stato 28 dp (a sinistra): numero d'ordine (`dim`); corrente in riproduzione `▶`, in pausa `‖` (entrambi `accent`); morto `✗` (`dim`); selezione `(•)`/`( )` al posto del numero.
  - corpo: `rowTitle` (1 riga, ellissi; `accent` + Medium se corrente; `dim` + barrato se morto), sotto `rowSub`: `channel · m:ss` seguito dai glifi di stato `↧` (`downloaded`), `↓ 42%` (`downloading`), `◌` (`queued`), `!` (`error`). La sottoriga del morto dice `Unavailable` (o il motivo se noto) al posto del canale.
  - a destra: `◆`/`◇` 48x48 (toggle, `favorite` se acceso, `dim` se spento) e `⋮` 48x48. La riga morta nasconde `◇` (se era preferito mostra `◆` per poterlo togliere).
  - il brano corrente ha anche barra `▌` da 3 dp `accent` sul bordo sinistro e sfondo `selection`.
  - Larghezza testo disponibile: 393 − 24 (margini) − 16 (padding pannello) − 28 − 96 = ≈ 229 dp ≈ 27 caratteri a 14 sp.
- **Menu `⋮` della riga** (`TrackMenu`, `DropdownMenu` stilizzato: pannello `panel` con bordo, voci da 48 dp, testo `button`): *Play next* · *Add to queue* · *Add to playlist…* · *Add to favorites* / *Remove from favorites* · *Download* / *Remove download* · *Start radio* · *Remove from playlist* (solo playlist local) · *Select*. Per un brano morto: solo *Remove from favorites*, *Remove from playlist*, *Check again*.
- **Selezione**: long-press su una riga (o *Select* nel menu) entra in modalità selezione: la testata diventa `3 selected` con `[ × ]` (esci) e `[ All ]`; compare in basso (sopra la nav, sostituisce il mini player) una barra azioni con bottoni da 48: `[ + Playlist ]` `[ Queue ]` `[ ↓ ]` `[ ⋮ ]` (il `⋮` contiene *Favorite*, *Play next*, *Remove*). Tap sulla riga = seleziona/deseleziona. Il drag/swipe è disattivato.
- **Reorder** (solo playlist local, da *Reorder* nel menu): compare `∷` 48x56 a sinistra al posto dello stato, trascinamento = `moveInPlaylist`; `[ Done ]` in testata.
- **Filtro**: `[ / ]` trasforma la testata in un campo (`/ ` prefisso, `×` per chiudere), filtra per sottostringa su titolo/canale in memoria; zero risultati: `No tracks match “abc”`.
- **Stati**
  - *Vuoto*: local `This playlist is empty. Use ⋮ on any track → Add to playlist.` ; youtube `No tracks.`; Favorites `No favorites yet. Tap ◇ on a track.` (qui `◇` è glifo reale nel testo, ammesso dall'allowlist).
  - *Caricamento*: 6 righe skeleton; se c'è la copia salvata si mostra subito con una riga `Refreshing…` (`dim`) sopra le righe.
  - *Errore*: con cache → banner sotto la testata `! Couldn't refresh · showing saved copy` (`warning`, 40 dp, tap = Retry); senza cache → vista errore `! Couldn't load this playlist.` + `[ Retry ]`.
  - *Offline*: banner `! offline · saved copy`; i brani `↧` restano riproducibili e non sono mai `✗` (un brano scaricato non è mai morto); gli altri sono attenuati e al tap dicono `Needs a connection` in snackbar.
  - *Brani morti*: non riproducibili, il player li salta; tap = snackbar `Unavailable: <reason>`.

### 7.3 Search

```
┌ Search ┐
┌─────────────────────────────────────┐
│ / lofi beats                      × │
└─────────────────────────────────────┘
┌ Results ───────────────────── 20 ───┐
│ 1 Track title that is long…       ⋮ │
│   Channel · 3:45                    │
│ 2 Another result                  ⋮ │
│   Channel · 4:12 · ↧                │
└─────────────────────────────────────┘
```
Stato iniziale (campo vuoto, con focus):
```
┌ Search ┐
┌─────────────────────────────────────┐
│ / Search YouTube                    │
└─────────────────────────────────────┘
┌ Recent ──────────────── [ Clear ] ──┐
│ / lofi beats                      × │
│ / pyus balatrus                   × │
└─────────────────────────────────────┘
```
- Testata `┌ Search ┐` 56 dp; sotto, **campo** da 48 dp con bordo 1 dp `outline` (2 dp `accent` con fuoco), prefisso `/` (`accent`), testo `body`, `×` 48x48 per svuotare. IME action = Search (`ImeAction.Search`). Il campo è **in alto** (la tastiera sale dal basso: accettato); la tastiera si chiude scorrendo.
- **Cronologia** (pannello `Recent`, righe da 48 dp): tap sulla riga = esegue la ricerca; `×` 48x48 = elimina la voce; `[ Clear ]` (48 alto) in testata del pannello = svuota (con snackbar *Undo*). Max 20 voci, ultime in alto, persistente (`settings["search_history"]`; oggi è solo in memoria).
- **Risultati**: l'ordine è quello del server, con il numero visibile; stessa `TrackRow` di 7.2 (senza stato corrente salvo se il brano suona). Tap = `playQueue(results, index)`; `⋮` = *Play*, *Play next*, *Add to queue*, *Add to playlist…*, *Add to favorites*, *Download*, *Start radio*. Swipe come 8.
- **Stati**
  - *Vuoto iniziale senza cronologia*: `Type to search YouTube.`
  - *Caricamento*: sotto il campo una riga `searching…` e 5 righe skeleton; niente indicatori che girano.
  - *Nessun risultato*: `No results for “query”.`
  - *Errore*: `! Couldn't search. Check your connection.` + `[ Retry ]`.
  - *Offline*: la cronologia resta usabile; al submit: `! Search needs a connection.` (`warning`) + `[ Retry ]`; i risultati precedenti restano in cache solo per la sessione.

### 7.4 Player / Now Playing

```
┌ Now playing ┐         [ ⋮ ]  [ ⌄ ]
┌─────────────────────────────────────┐
│                                     │
│            ( cover 1:1 )            │
│                                     │
└─────────────────────────────────────┘
 Title of the track that can run
 over two lines                    ◆ +
 Channel name
 ━━━━━━━●────────────────────────────
 1:23                           -2:22
   [ ↔ ]  [ |◀ ]  [ ▶ ]  [ ▶| ]  [ ∞ ]
 [ ◔ off ]  [ stream: auto ]  [ ≡ 12 ]
```
- **Testata** 56 dp: `┌ Now playing ┐`, `[ ⋮ ]` 48x48 (menu del brano: *Start radio*, *Add to playlist…*, *Download* / *Remove download*, *Sleep timer*) e `[ ⌄ ]` 48x48 (comprime; anche swipe giù).
- **Copertina**: quadrato `min(larghezza − 48 dp, 360 dp, altezza residua)`, centrato, cornice 1 dp `muted` (diventa `accent` mentre suona? **no**: nessuna animazione di colore; sempre `muted`). Su schermi < 700 dp di altezza la copertina scende fino a un minimo di 200 dp. Cambio brano: dissolvenza 150 ms (nessuna con "riduci animazioni"). Tap non fa nulla (nessun gesto nascosto).
- **Titolo/canale**: `nowTitle` max 2 righe, ellissi; `nowSub` 1 riga. A destra del titolo (non in fila col testo, in colonna a destra 48 dp) `◆`/`◇` (preferito, 48x48) e `+` (Add to playlist, 48x48).
- **Barra di avanzamento a caratteri** (`SeekBar`): una riga di testo mono 12 sp calcolata sulla larghezza: `n = floor(larghezza / 7,2 dp)` colonne (≈ 47 su 345 dp); `filled = round(n · pos / durata)`; si disegna `━` × `filled` in `accent`, `●` in `foreground`, `─` per il resto in `outline`. Altezza area tocco **48 dp** (la riga di testo è centrata); tap = salta, drag = scorre con anteprima del tempo; `seekTo` solo al rilascio. Tempi sotto: `1:23` a sinistra, `-2:22` a destra (`time`). Senza durata (`durationMs == 0`, stream live/caricamento): `░` × n e `--:--`, disattivata. Accessibilità: `progressBarRangeInfo`, `stateDescription` "1:23 of 3:45", azioni ±10 s (`customActions` *Back 10 seconds* / *Forward 10 seconds*).
- **Controlli** (riga, altezza 56): `[ ↔ ]` shuffle, `[ |◀ ]`, **`[ ▶ ]`** play/pausa (72x56, bordo 1 dp `accent`, glifo `glyphLarge` accent; durante `loading` il glifo diventa `…` e il bottone mostra `░`), `[ ▶| ]`, `[ ∞ ]` repeat. Gli altri 4: 56x48, glifo `glyphMid`. Stato: shuffle/repeat attivi = bordo `accent` 2 dp + glifo `accent` (non solo colore: bordo più spesso); repeat uno = `∞1`. `stateDescription` "On/Off" e "Repeat all/one/off".
- **Azioni** (riga, 48 alto, tre bottoni uguali ≈ 118 dp): `[ ◔ off ]` timer di spegnimento: tap = sheet con *15 min*, *30 min*, *45 min*, *60 min*, *End of track* (fine brano: richiede estensione di `PlayerController`, vedi 13), *Cancel timer*; con timer attivo il bottone mostra il residuo `[ ◔ 12:00 ]` in `accent`. `[ stream: auto ]` stream mode (`auto`/`opus`/`hls`): tap = sheet con tre opzioni `(•) Auto  ( ) Opus  ( ) HLS`, ciascuna con una riga di descrizione (`Opus: best quality, more data`); la modalità è anche in Impostazioni. `[ ≡ 12 ]` apre la coda (7.6) con il numero di brani.
- **Verticale** (873 dp utili): testata 56, copertina ≈ 345, titolo+canale ≈ 90, seek 48+tempi 20, controlli 64, azioni 56, margini ≈ 60, nav assente (il player copre il guscio).
- **Stati**: *Caricamento* (`loading`): play `[ … ]`, seek disattivata, titolo noto. *Errore*: `PlayerState.message` in snackbar (`Skipped: video unavailable`) e il player passa al brano dopo. *Offline* con brano non scaricato: `! offline · can't stream` in `warning` sotto il canale e play disattivato; con brano `↧` suona normalmente e sotto il canale compare `↧ offline copy`. *Senza brano*: il player non si apre (nascosto con il mini player). *Fine coda*: play torna `[ ▶ ]` e il tempo è `0:00`.
- **Transizione mini → player**: slide verticale 250 ms `FastOutSlowIn` (sezione 9); la coda e gli sheet dentro il player sono pannelli sulla stessa finestra (non finestre di dialogo: una finestra di dialogo copre la snackbar *Undo*).

### 7.5 Mini player

```
┌─────────────────────────────────────┐
│▬▬▬▬▬▬▬▬░░░░░░░░░░░░░░░░░░░░░░░░░░░░░│
│[c] Track title – Channel      ‖   ▶| │
└─────────────────────────────────────┘
```
- Altezza 56 dp (+ 2 dp di progresso in cima, linea `accent` su `muted`, non interattiva), larghezza intera, sfondo `dark_background`, bordo superiore 1 dp `muted`. Contenuto: copertina 40x40 (cornice 1 dp), testo flessibile (`rowTitle` 1 riga + `rowSub` 1 riga: `Channel · 1:23/3:45`), `[ ‖ ]`/`[ ▶ ]` 48x48, `[ ▶| ]` 48x48. Brano precedente solo da swipe orizzontale e dal player (hint nel `contentDescription` e `customActions`).
- Tap sul corpo = apre il player; swipe su = apre; swipe sx = brano successivo, swipe dx = precedente.
- *Caricamento*: il glifo play diventa `…`. *Errore*: la sottoriga diventa `! Unavailable` per 3 s. Nascosto se `current == null`. *Offline* con brano in streaming che si interrompe: sottoriga `! offline`.

### 7.6 Coda (Queue)

```
┌ Queue ┐                   [ ⋮ ] [ × ]
┌ Now playing ────────────────────────┐
│▌▶ Current track                   ⋮ │
│▌  Channel · 3:45                    │
└─────────────────────────────────────┘
┌ Up next ───────────────── 11 ───────┐
│ ∷ 2 Next track                    ⋮ │
│     Channel · 4:12                  │
│ ∷ 3 Another one                   ⋮ │
│     Channel · 3:01 · ↧              │
└─────────────────────────────────────┘
```
- Pannello a tutto schermo dentro il player (testata `┌ Queue ┐`, `[ ⋮ ]` con *Clear queue* e *Save as playlist…*, `[ × ]` chiude). Righe come `TrackRow` con **maniglia `∷`** 48x56 a sinistra.
- **Riordino con trascinamento**: premere e trascinare la maniglia sposta la riga (la riga si solleva: sfondo `selection`, bordo `accent` 1 dp, nessuna ombra, nessuno scaling); le altre righe si spostano senza animazione se "riduci animazioni", altrimenti 100 ms. Al rilascio: `moveInQueue(from, to)` e vibrazione leggera. Soglia di scroll automatico ai bordi (48 dp). Il brano corrente **non** si trascina né si rimuove col gesto.
- Alternativa accessibile (sempre disponibile): `⋮` → *Move up*, *Move down*, *Move to top*, *Remove*; per TalkBack le stesse come `customActions`.
- **Rimuovi**: swipe orizzontale (qualsiasi verso) o menu → riga rimossa con snackbar `Removed “title”` + `Undo` (reinserisce nella stessa posizione, 10 s).
- Tap sulla riga = `skipTo(i)`. Intestazione `Up next` con conteggio.
- **Stati**: *Vuota*: `The queue is empty. Add tracks from the ⋮ menu of any track.` + `[ Browse library ]`. *Caricamento* (coda lunga in costruzione): righe già note + `Loading…` in fondo. *Errore*: voce con `!` e `Unavailable`, la coda continua. *Offline*: le righe non scaricate sono in `dim` con `!`, saltate in riproduzione se non c'è rete.

### 7.7 Sheet: nuova playlist, aggiungi a playlist, aggiungi link

Gli **sheet** sono pannelli ancorati in basso (`PyusicSheet`): bordo superiore 2 dp `accent` e laterali 1 dp, sfondo `panel`, angoli vivi, scrim nero 60% sopra il contenuto, altezza al contenuto (max 75% schermo), `imePadding`, chiusura con Indietro/tocco sullo scrim/swipe giù sul titolo. Sono nella stessa finestra dell'app (non `ModalBottomSheet`/`Dialog`) per non coprire la snackbar. Tutti i bottoni 48 alto.

**New playlist** (da `[ + ]` della Library o da *Add to playlist…* → `+ New playlist`):
```
┌ New playlist ───────────────── [ × ]┐
│ Name                                │
│ ┌─────────────────────────────────┐ │
│ │ Road trip                       │ │
│ └─────────────────────────────────┘ │
│ ! A playlist with this name exists. │
│ [ Cancel ]            [ Create ]    │
└─────────────────────────────────────┘
```
- Campo `Name` 48 dp, fuoco automatico con tastiera, `ImeAction.Done` = crea. `Create` disabilitato se vuoto (bordo `muted`, testo `dim`). Nome già esistente: errore sotto il campo (`error`, con `!`) e `Create` resta disabilitato (il core `localplaylist` evita i duplicati). Se si è arrivati da un brano, la playlist nasce con quel brano e lo snackbar dice `Created “Road trip” · 1 track`.

**Add to playlist** (da `⋮` di un brano, dal `+` del player, dalla barra di selezione; titolo `Add 3 tracks` se più di uno):
```
┌ Add to playlist ────────────── [ × ]┐
│ + New playlist…                     │
│─────────────────────────────────────│
│ Road trip                  18  ✓    │
│ Study                       0       │
│ Gym                        42       │
└─────────────────────────────────────┘
```
- Righe 56 dp: nome + numero di brani; `✓` (`success`) se il brano è già dentro (tap = nessuna azione, snackbar `Already in “Road trip”`; con più brani aggiunge solo quelli mancanti). Tap = aggiunge e chiude, snackbar `Added to “Road trip”` + `Undo`. Compaiono solo le playlist **locali**: le playlist YouTube non si modificano (`Only local playlists can be edited` come riga `dim` in fondo se ce ne sono di youtube). *Vuoto* (nessuna playlist local): solo `+ New playlist…` e `You have no local playlists yet.`

**Add link** (da `[ + ]` → *Import YouTube link*): campo `YouTube link` (precompilato dagli appunti se è un URL YouTube, `[ Paste ]` 48 alto), campo `Name (optional)`, `[ Cancel ]` `[ Add ]`. *Caricamento* (`Adding…`, bottone `░`), errore sotto il campo (`! Not a YouTube link` / `! Couldn't load this link`). Un URL di playlist → `addPlaylist`; un URL di video → riproduce (e propone *Add to playlist…*).

### 7.8 Discover

```
┌ Discover ┐                [ Refresh ]
 Based on: recent plays, favorites
┌ Suggestions ────────────────── 20 ──┐
│ 1 Suggested track                 ⋮ │
│   Channel · 3:45                    │
│ 2 Another suggestion              ⋮ │
│   Channel · 4:02                    │
└─────────────────────────────────────┘
```
- Schermata raggiunta da `[ See all › ]` (Library); testata con `[ Refresh ]` (48 alto) e `←` a sinistra. La riga `Based on: …` (`rowSub`, 24 dp) è informativa. Lista fino a 20 `TrackRow` senza stato numerico del corrente salvo se suona; tap = riproduce la lista da lì; `⋮` come in Search più *Not interested* (nasconde il brano da Discover: punto aperto 13).
- **Stati**: *Caricamento* = skeleton 6 righe + `Finding new music…`; *Vuoto* = `Play or favorite a few tracks to get suggestions.` con `[ Open library ]`; *Errore* = `! Couldn't load suggestions.` + `[ Retry ]` (con cache: lista + banner); *Offline* = cache + banner `! offline · cached 2h ago`, Refresh disabilitato; senza cache `! Needs a connection.`

### 7.9 Downloads

```
┌ Downloads ┐                     [ ⋮ ]
┌ Storage ────────────────────────────┐
│ 412 MB · 36 tracks · 18.2 GB free   │
│ ██░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░ │
│ (•) Download only on Wi-Fi          │
└─────────────────────────────────────┘
┌ In progress ──────────────────── 2 ─┐
│ Track being downloaded            × │
│ ↓ 42%  ━━━━━━●────────────          │
│ Waiting track                     × │
│ ◌ queued                            │
│ Failed track                [Retry] │
│ ! couldn't download                 │
└─────────────────────────────────────┘
┌ Playlists ──────────────────────────┐
│ Pyus Balatrus                     ⋮ │
│ ↧ 12/42 · 180 MB                    │
└─────────────────────────────────────┘
┌ Downloaded tracks ─────────── 36 ───┐
│ Track title                       ⋮ │
│ Channel · 3:45 · 4.1 MB             │
└─────────────────────────────────────┘
```
- **Storage**: testo `rowSub`, barra `█`/`░` di spazio usato dall'app (`downloaded`) su spazio libero; casella `(•) Download only on Wi-Fi` (riga 48 dp, `role=Checkbox`; lo stesso valore delle Impostazioni). Con la regola attiva e senza Wi-Fi le voci in coda mostrano `◌ waiting for Wi-Fi` e un bottone `[ Use mobile data once ]` (48 alto).
- **In progress**: per brano: titolo, `↓ 42%` e barra `━●─` (stessa routine di `SeekBar`, non interattiva, 12 sp) oppure `◌ queued` oppure `! couldn't download` + `[ Retry ]` (48 alto); `×` 48x48 annulla (nessuna conferma). Massimo 3 in parallelo (come nel core). Testata del pannello: conteggio; `[ ⋮ ]` della schermata: *Pause all*, *Cancel all*.
- **Playlists**: una riga per playlist con download (`↧ 12/42 · 180 MB`); tap = apre la Playlist; `⋮` = *Download all* (se parziale), *Remove downloads*, *Open*. **Downloaded tracks**: righe brano con `↧` implicito, dimensione del file; `⋮` = *Play*, *Add to playlist…*, *Remove download*. Rimozione di un singolo brano o di una playlist: immediata, snackbar `Removed download` **senza** Undo (il file è cancellato; si può riscaricare). Solo *Remove all downloads* (Impostazioni) chiede conferma con dialogo (`[ Cancel ]` `[ Remove all ]`).
- **Stati**: *Vuoto*: `Nothing downloaded yet. Open a playlist and tap ↓ Download.` + `[ Open library ]`. *Caricamento*: skeleton 3 righe (lettura dell'indice). *Errore* disco pieno: `! Not enough space (needs 4 MB, 2 MB free)`, coda messa in pausa, `[ Resume ]`. *Offline*: lista invariata; i download in corso passano a `◌ waiting for connection`.
- Notifica del servizio in primo piano (`dataSync`): vedi 7.11.

### 7.10 Impostazioni (Settings)

```
┌ Settings ┐
┌ Language ───────────────────────────┐
│ (•) English                         │
│ ( ) Italiano                        │
└─────────────────────────────────────┘
┌ Theme ──────────────────────────────┐
│ (•) Catppuccin Mocha   ██████       │
│ ( ) Tokyo Night        ██████       │
│ ( ) Gruvbox            ██████       │
│ ( ) Nord               ██████       │
│ ( ) Rosé Pine          ██████       │
│ ( ) Catppuccin Latte   ██████       │
└─────────────────────────────────────┘
┌ Playback ───────────────────────────┐
│ Stream mode                         │
│ (•) Auto   best available           │
│ ( ) Opus   best quality, more data  │
│ ( ) HLS    most compatible          │
└─────────────────────────────────────┘
┌ yt-dlp ─────────────────────────────┐
│ Version  2026.11.23                 │
│ Checked  today 09:12 · up to date   │
│ [ Update now ]                      │
│ (•) Auto-update                     │
└─────────────────────────────────────┘
┌ Downloads ──────────────────────────┐
│ (•) Download only on Wi-Fi          │
│ Used  412 MB · 36 tracks            │
│ [ Remove all downloads ]            │
└─────────────────────────────────────┘
┌ About ──────────────────────────────┐
│ Pyusic 0.x · JetBrains Mono (OFL)   │
└─────────────────────────────────────┘
```
- Schermata di navigazione (4a voce), scroll unico, pannelli. Ogni opzione è una riga da 48 dp con tutta la riga cliccabile (`Modifier.selectable`/`toggleable`, role RadioButton/Checkbox).
- **Language**: `English` / `Italiano` (i nomi non si traducono mai); applicata subito con `AppCompatDelegate.setApplicationLocales` (predefinito inglese, indipendente dalla lingua del telefono); la UI si ricompone senza riavviare. Il core non traduce: invia codici.
- **Theme**: un'opzione per tema; a destra l'anteprima = 6 blocchi `█` colorati con i colori del tema (`accent, red, yellow, green, cyan, magenta`) su sfondo del tema (la riga dell'anteprima è decorativa, nascosta a TalkBack). Applicazione immediata. Il tema attivo ha `(•)` e testo Bold. *Opzione futura:* `[ ] Follow system light/dark` (13).
- **Playback → Stream mode**: tre opzioni con descrizione (`rowSub`).
- **yt-dlp**: `Version` (monospazio, copiabile con long-press), `Checked` con data e stato; `[ Update now ]` (48 alto) → durante: `Checking…` poi `Downloading 42%` con barra `━●─`, verifica SHA-256, esito. Stati: *Aggiornato* `up to date`; *Aggiornato ora* `updated to 2026.12.01 (restart to apply)`; *Errore rete* `! Couldn't reach GitHub`; *Verifica fallita* `! Checksum mismatch, kept 2026.11.23`; *Prova fallita/rollback* `! New version failed its test, kept 2026.11.23`; offline `! offline` (bottone disabilitato). `(•) Auto-update`: controllo al massimo una volta al giorno (solo Wi-Fi se la casella Wi-Fi è attiva).
- **Downloads**: `(•) Download only on Wi-Fi` (attivo di default), `Used`, `[ Remove all downloads ]` → dialogo di conferma (`Remove all downloads? This frees 412 MB.` / `[ Cancel ]` `[ Remove all ]`; unica conferma dell'app).
- **Stati**: la schermata non ha caricamento (valori locali). *Errore* lettura impostazioni: valori predefiniti e snackbar `! Couldn't read settings`.

### 7.11 Notifica di riproduzione e notifica di download

```
┌─────────────────────────────────────┐
│ [>_] Pyusic · Channel name        ⌄ │
│ [cover]  Track title                │
│          Channel name               │
│   |◀        ▶ / ‖        ▶|         │
└─────────────────────────────────────┘
```
- Notifica `MediaStyle` di Media3 (sessione `PlaybackService`), vista compatta con 3 azioni (`|◀`, play/pausa, `▶|`). Titolo = brano, testo = canale, sottotesto = `Pyusic`. Copertina = `largeIcon` quadrata (stesso crop di 2/4, 256 px). Colore (`setColor`) = `accent` del tema attivo, non colorizzato. Tocco sul corpo = apre l'app direttamente su **Now Playing** (`setSessionActivity` + extra, anche con app già aperta); visibile anche sulla schermata di blocco.
- **Niente emoji né icone da emoticon**: la *small icon* è un vettore monocromatico del prompt `>_` (`ic_stat_pyusic`, disegnato con due tracciati, non un'icona Material); i tre pulsanti sono vettori geometrici derivati dai glifi (`ic_np_prev` `|◀`, `ic_np_play` `▶`, `ic_np_pause` `‖`, `ic_np_next` `▶|`, 24 dp, tracciati a spigoli vivi, colore applicato dal sistema). Le notifiche di sistema non possono usare il font: i vettori replicano la forma del glifo. `contentDescription` delle azioni = stringhe `cd_*` (EN/IT).
- **Notifica di download** (servizio `dataSync`): canale `Downloads`, titolo `Downloading 3 of 12`, testo = brano corrente, barra di avanzamento di sistema, azione `Cancel`; a fine lavoro `12 tracks downloaded` (si chiude da sola). Con Wi-Fi mancante: `Waiting for Wi-Fi`.
- Permesso `POST_NOTIFICATIONS` (Android 13+): richiesta al primo download o al primo play; se negato, le funzioni funzionano e Downloads mostra `! Notifications are off` (`warning`) con `[ Open settings ]`.

### 7.12 Elementi trasversali

- **Snackbar**: pannello `panel` con bordo `outline` 1 dp, sopra il mini player, 48 dp, testo `body`, azione in testo `[ Undo ]` (48 alto), durata 4 s (10 s con *Undo*), `LiveRegion.Polite`. Messaggi da `PlayerState.message` per **codice** (`msg_skipped_unavailable` …), poi `clearMessage()`.
- **Vista di stato (`StatusView`)**: colonna centrata nel pannello: glifo grande (`!` per errore/offline, `░` per vuoto, `…` per caricamento), testo `body` `dim`, bottone d'azione opzionale.
- **Banner**: riga da 40 dp, riempimento `panel`, bordo `muted`, glifo `!` + testo in `warning`; tap = azione (Retry).
- **Dialogo di conferma**: unico (Remove all downloads): pannello centrato 296 dp, bordo `accent` 2 dp, `[ Cancel ]` `[ Confirm ]`.

### 7.13 Matrice degli stati di riga brano

| Stato | Colonna stato | Testo | Sottoriga | Fondo | Note |
|---|---|---|---|---|---|
| normale | numero (`dim`) | `foreground` | `canale · m:ss` | — | `◇` |
| preferito | numero | invariato | invariata | — | `◆` (`favorite`) |
| corrente, suona | `▶` (`accent`) | `accent`, Medium | invariata | `selection` + `▌` | |
| corrente, in pausa | `‖` (`accent`) | `accent`, Medium | invariata | `selection` + `▌` | |
| scaricato | numero | invariato | `… · ↧` (`downloaded`) | — | mai morto |
| in download | numero | invariato | `… · ↓ 42%` (`downloading`) | — | |
| in coda | numero | invariato | `… · ◌` | — | |
| errore download | numero | invariato | `… · !` (`error`) | — | |
| morto | `✗` (`dim`) | `dim`, barrato | `Unavailable · m:ss` | — | nessun `◇`; non riproducibile |
| selezionato | `(•)` (`accent`) | `foreground` | invariata | `selection` + `▌` | |
| premuto | — | — | — | `selection` | |
| caricamento | — | — | — | — | `░░░░░░░░` + `░░░░░` (`muted`) |

## 8. Gesture

Ogni gesture è una **scorciatoia**: l'azione equivalente esiste sempre come bottone/menu e come `customActions` per TalkBack.

| Dove | Gesture | Effetto | Equivalente |
|---|---|---|---|
| Riga brano (Playlist/Search/Discover) | tap | riproduce da qui (`playQueue`) | — |
| Riga brano | long-press | entra in selezione (con vibrazione `LongPress`) | `⋮` → *Select* |
| Riga brano | swipe a destra | *Play next* (rivela `»` su fondo `panel`, snackbar) | `⋮` → *Play next* |
| Riga brano | swipe a sinistra | preferito on/off (rivela `◆`/`◇`) | `◆` della riga |
| Riga in coda | swipe orizzontale | rimuove, con *Undo* | `⋮` → *Remove* |
| Riga in coda | trascinamento da `∷` | riordina (`moveInQueue`) | `⋮` → *Move up/down* |
| Riga playlist (Library) | long-press | apre il menu `⋮` | `⋮` |
| Mini player | tap / swipe su | apre il player | — |
| Mini player | swipe sx / dx | successivo / precedente | `▶|` / (nel player) `|◀` |
| Player | swipe giù (dalla testata/copertina) | comprime | `⌄` |
| Barra seek | tap / drag | salta / scorre (`seekTo` al rilascio) | azioni ±10 s |
| Sheet | swipe giù sul titolo / tap sullo scrim / Indietro | chiude | `×` |
| Liste | pull-to-refresh **non usato** (si usa `[ Refresh ]`) | — | — |

Le soglie di swipe: 30% della larghezza o velocità > 400 dp/s; sotto, la riga torna al suo posto. Durante la selezione e il riordino gli swipe sono disattivati. Haptics: solo `LongPress`, fine drag e conferma di toggle shuffle/repeat; mai altro.

## 9. Animazioni (minime) e "Rimuovi animazioni"

Rilevamento: `Settings.Global.ANIMATOR_DURATION_SCALE == 0` (e `TRANSITION_ANIMATION_SCALE == 0`) → `LocalReducedMotion = true`, letto una volta in `PyusicTheme`.

| Animazione | Normale | Con "riduci animazioni" |
|---|---|---|
| Mini player → Now Playing | slide verticale 250 ms `FastOutSlowIn` | cambio istantaneo |
| Sheet / coda | slide dal basso 200 ms + scrim 100 ms | comparsa istantanea |
| Cambio copertina | dissolvenza 150 ms | cambio istantaneo |
| Riordino coda | 100 ms alle altre righe | nessuna |
| Cambio tema | nessuna (ricomposizione immediata) | — |
| Skeleton | **nessuna** (blocchi `░` statici) | — |
| Download/seek/avanzamenti | si aggiornano per stato, non si animano | — |

Nessuna animazione continua (niente equalizzatore animato, cursore lampeggiante, shimmer, spinner che gira): il caricamento si mostra con testo `…`/`░`. Il seek durante la riproduzione si aggiorna ogni 500 ms (non a 60 fps).

## 10. Accessibilità

- [ ] Bersagli >= 48x48 dp: tutti i bottoni-glifo (`◆ ⋮ ∷ × / + [ ▶ ]`), righe (56), campi (48), voci di menu (48), seek (48 alto).
- [ ] Contrasto: tabelle 5.2 (tutte le coppie >= 4,5:1 testo, >= 3:1 componenti, per i 6 temi).
- [ ] Ogni glifo ha `contentDescription` dalla tabella 2.3 (stringa risorsa EN/IT); i glifi dentro un bottone con testo (`[ ▶ Play ]`) sono nascosti (`clearAndSetSemantics`) e il bottone ha una sola descrizione.
- [ ] Stato non solo colore: forma `◆/◇`, `✗` + barrato, barra `▌`, bordo 2 dp per toggle attivi, `(•)/( )`.
- [ ] `stateDescription` su preferito, shuffle, repeat, download, selezione; `role` Checkbox/RadioButton/Button/ProgressBar; seek con `progressBarRangeInfo`.
- [ ] `customActions` su ogni riga (play next, preferito, add to playlist, remove); su coda: move up/down.
- [ ] Testo scalabile fino a 200%: righe `heightIn(min = 56.dp)`, titoli a 2 righe oltre 130%, bottoni che vanno a capo in colonna; nei test usare titoli lunghi e CJK.
- [ ] Ordine di focus: testata → contenuto → mini player → navigazione. Fuoco visibile (bordo `accent` 2 dp).
- [ ] Snackbar e banner come `LiveRegion`; `░` skeleton nascosto con annuncio "Loading".
- [ ] "Rimuovi animazioni" rispettato (sezione 9). Nessun lampeggio.
- [ ] Orientamento: portrait bloccato nella v2 (landscape = punto aperto).

## 11. Componenti riutilizzabili da implementare

Tutti in `ui/components/` (primitive) e nelle cartelle di schermata. Parametri principali (oltre a `modifier`). I colori vengono solo dal tema.

**Primitive (onda 0, blocchi per tutto il resto)**

| Componente | Parametri | Note |
|---|---|---|
| `PyusicTheme` | `themeId: ThemeId`, `content` | genera `ColorScheme` + `PyusicColors`, `LocalReducedMotion`, tipografia, barra di sistema |
| `Glyph` (oggetto) | costanti `FAV_ON, FAV_OFF, DOWNLOADED, DOWNLOADING, QUEUED, ERROR, DEAD, PLAY, PAUSE, NEXT, PREV, SHUFFLE, REPEAT, REPEAT_ONE, MENU, QUEUE, DRAG, SLEEP, SEARCH, ADD, CLEAR, BACK, COLLAPSE, EXPAND, MORE, CHECK, BAR_FILL, BAR_KNOB, BAR_EMPTY, SKELETON` | unica fonte dei caratteri; allowlist per il lint |
| `Panel` | `title: String?`, `subtitle: String?`, `focused: Boolean`, `onClick: (() -> Unit)?`, `content` | bordo 1 dp `Canvas`, titolo nel bordo |
| `ScreenHeader` | `title: String`, `onBack: (() -> Unit)?`, `actions: @Composable RowScope.() -> Unit` | `┌ Title ┐` 56 dp |
| `GlyphButton` | `glyph: String`, `contentDescription: String`, `onClick`, `active: Boolean`, `enabled`, `badge: String?` | 48x48, senza bordo (toolbar) |
| `TuiButton` | `text: String`, `glyph: String?`, `onClick`, `primary: Boolean`, `enabled`, `loading: Boolean` | `[ ▶ Play ]`, 48 alto, bordo `outline`/`accent` |
| `TuiCheckbox` / `TuiRadioRow` | `checked`, `label`, `description: String?`, `onChange` | riga 48 dp, `(•)` / `(•)` |
| `TuiTextField` | `value`, `onChange`, `prefix: String?`, `placeholder`, `error: String?`, `imeAction`, `onClear` | 48 dp, prefisso `/` |
| `ProgressText` (barra a caratteri) | `fraction: Float`, `interactive: Boolean`, `onSeek: ((Float) -> Unit)?`, `semanticsText: String` | base di `SeekBar` e delle barre download/storage |
| `StatusView` | `kind: Empty/Error/Offline/Loading`, `message: String`, `actionLabel: String?`, `onAction` | glifi `░ ! …` |
| `SkeletonRow` | `lines: Int = 2` | blocchi `░` statici |
| `Banner` | `kind: Warning/Info`, `text`, `onClick` | 40 dp |
| `PyusicSheet` | `visible`, `title`, `onDismiss`, `content` | in-window, scrim, `imePadding`, Back |
| `PyusicMenu` | `expanded`, `onDismiss`, `items: List<MenuItem(label, enabled, onClick)>` | `DropdownMenu` stilizzato, voci 48 dp |
| `PyusicSnackbarHost` | `state`, collegato a `PlayerState.message` per codice | sopra il mini player |
| `PyusicIndication` | — | pressione = riempimento `selection` |

**Dominio brano e liste**

| Componente | Parametri | Note |
|---|---|---|
| `CoverImage` | `urls: CoverUrls(maxres, hq)`, `size: Dp`, `crop: CoverCrop`, `dimmed: Boolean` | frame 1 dp; ripiego a catena |
| `TrackRow` | `track`, `rank: Int?`, `state: RowState(isCurrent, isPlaying, isDead, isFavorite, download: DownloadState)`, `selection: Selection?(checked)`, `dragHandle: Boolean`, `onClick`, `onToggleFav`, `onMenu`, `onLongClick` | 7.13; con `customActions` |
| `TrackMenu` | `track`, `context: Search/Playlist/Queue/Discover/Downloads`, `actions: TrackActions` | voci per contesto, morti ridotti |
| `SwipeActionRow` | `startAction`, `endAction`, `enabled`, `content` | swipe destra/sinistra con etichetta glifo |
| `SelectionBar` | `count`, `actions: List<GlyphAction>`, `onExit` | modalità selezione |
| `PlaylistRow` | `ref: PlaylistRef(name, source, trackCount, downloadState)`, `onClick`, `onMenu` | 7.1 |
| `FavoritesEntry` | `count`, `onClick` | |
| `DownloadStateText` | `state: DownloadState`, `trackOrPlaylist` | produce `↧ 12/42` / `↓ 42%` |
| `DiscoverPanel` | `tracks`, `status`, `onRefresh`, `onSeeAll`, `onTrack` | |
| `FilterField` | `value`, `onChange`, `onClose` | |

**Player**

| Componente | Parametri | Note |
|---|---|---|
| `MiniPlayer` | `state: PlayerState`, `onOpen`, `onToggle`, `onNext`, `onPrev` | swipe |
| `NowPlayingScreen` | `state`, `controller`, `onCollapse`, `sheets` | |
| `SeekBar` | `positionMs`, `durationMs`, `onSeek`, `onSeekFinished` | `ProgressText` interattivo |
| `PlayerControls` | `isPlaying`, `loading`, `shuffle`, `repeat: RepeatMode`, callbacks | 7.4 |
| `QueuePanel` | `queue`, `currentIndex`, `onSkip`, `onRemove(+undo)`, `onMove(from,to)`, `onClear` | trascinamento da `∷` (dipendenza `sh.calvin.reorderable` o implementazione propria: punto aperto) |
| `SleepTimerSheet` | `active: Duration?`, `onSelect`, `onCancel` | |
| `StreamModeSheet` | `mode`, `onSelect` | |
| `AddToPlaylistSheet` | `tracks`, `localPlaylists`, `onAdd`, `onNew` | |
| `NewPlaylistSheet` | `existingNames`, `onCreate`, `initialTrack?` | |
| `AddLinkSheet` | `clipboardUrl?`, `onAdd` | |

**Schermate e sistema**

`LibraryScreen`, `PlaylistScreen`, `SearchScreen`, `DiscoverScreen`, `DownloadsScreen`, `SettingsScreen` (+ `LanguageSection`, `ThemeSection` con `ThemePreview(palette)`, `YtDlpSection`), `PyusicNavBar`, e in `playback/`: `NotificationProvider` (icone vettoriali `ic_stat_pyusic`, `ic_np_*`) e `DownloadNotification`. Risorse: `res/font/*`, `res/values/strings_*.xml` + `values-it`, vettori `ic_*`.

## 12. Ordine di implementazione consigliato

Allineato a `PLAN-FASE-3B.md` (onde 3 e 5). Prerequisito dell'onda 5: stringhe già in risorse (onda 3).

0. **Fondamenta (una persona, blocca il resto, compila una volta):** copiare i 3 font in `res/font`, `Glyph`, `PyusicPalette` + 6 temi, `PyusicTheme` (ColorScheme + `MaterialTheme.pyusic`), `Typography`, `Shapes`, `Dimens`, `LocalReducedMotion`, salvataggio `settings["theme"]`. Poi le primitive: `Panel`, `ScreenHeader`, `GlyphButton`, `TuiButton`, `TuiCheckbox/RadioRow`, `TuiTextField`, `ProgressText`, `StatusView`, `SkeletonRow`, `Banner`, `PyusicSheet`, `PyusicMenu`, `PyusicSnackbarHost`, `PyusicIndication`. Una schermata di prova (galleria dei componenti in debug) per i 6 temi e il font scale 200%.
1. **Contratti condivisi** (stub con parametri già fissati dalla sezione 11, così le tre squadre non si bloccano): `TrackRow`, `TrackMenu`, `RowState`, `DownloadState`, `CoverImage`. Chi li possiede (Playlist/Search) li consegna per primo e rapidamente.
2. **In parallelo, file disgiunti (worktree separati, un solo `./gradlew` alla volta):**
   - **A. Library + Discover + Impostazioni + nav:** `LibraryScreen`, `PlaylistRow`, `FavoritesEntry`, `DiscoverPanel`/`DiscoverScreen`, `NewPlaylistSheet`, `AddLinkSheet`, `SettingsScreen` (lingua, tema, stream, yt-dlp, downloads), `PyusicNavBar`. Dipende dal core `discover`, `ytdlp_update`, `localplaylist`; fino ad allora dati finti.
   - **B. Player + Mini player + Coda + Notifica:** `MiniPlayer`, `NowPlayingScreen`, `SeekBar`, `PlayerControls`, `QueuePanel` (drag), `SleepTimerSheet`, `StreamModeSheet`, vettori della notifica e `NotificationProvider`. Indipendente dal resto salvo `TrackRow` (coda) e `AddToPlaylistSheet`.
   - **C. Playlist + Ricerca + righe brano:** `PlaylistScreen`, `SearchScreen` (cronologia persistente), `TrackRow`, `TrackMenu`, `SwipeActionRow`, `SelectionBar`, `FilterField`, `AddToPlaylistSheet`, `DownloadStateText`. Dipende da `localplaylist` (Add to playlist) e `download` (stato).
3. **Dopo il core `download` (onda 4):** `DownloadsScreen`, bottone `[ ↓ Download ]`, `DownloadNotification`, glifi `↧ ↓ ◌` nelle righe.
4. **Rifinitura (onda 6):** swipe, TalkBack (customActions, ordine focus), font scale 200%, "riduci animazioni", verifica dei 6 temi a vista (`android-verify`), controllo `test_android_lint` (nessuna emoji, nessun colore fisso, allowlist glifi).

Cosa è indipendente: Library/Discover/Impostazioni (A), Player/Coda/Notifica (B), Playlist/Ricerca/Riga brano (C) non condividono file se i contratti dell'onda 1 sono fermi. Cose seriali: tema e primitive (0) prima di tutto; `strings_*.xml` per area (nessun conflitto); `AppGraph.kt`, `PyusicApp.kt`, `PyusicRoot.kt` (navigazione), manifest e `build.gradle.kts` li tocca solo l'agente principale in integrazione.

## 13. Punti aperti da decidere con l'utente

**Decisioni dell'utente (2026-12-05):** 1 = `◆`/`◇`; 2 = correzioni di palette accettate, 6 temi come in 5; 4 = Settings come 4ª voce della barra; 5 = 14 sp. Gli altri punti seguono la proposta di questo documento (3 solo scelta manuale; 6 sheet in-window; 7 implementazione propria, nessuna nuova dipendenza; 8 vettori propri; 9 "End of track" dopo; 10 solo 20 brani, senza "Not interested"; 11 solo l'impostazione Wi-Fi only; 12 portrait; 13 quadrato centrale; 14, 15 rimandati). Cambiabili.

1. **Glifo del preferito:** `◆`/`◇` (scelta di questo documento) oppure `[*]`/`[ ]` come nel piano (3 caratteri, più "terminale" ma più largo). `★` non è nel font.
2. **Correzioni di contrasto alla palette:** su Android `dark_foreground` e `selection` (e in Gruvbox/Nord/Latte altri colori) si discostano dalla palette originale per rispettare 4,5:1. Va bene? Il giallo `#fabd2f` come accento di Gruvbox (al posto dell'arancione)? Il Latte, con i colori semantici molto scuri, è accettabile come tema chiaro o preferisci un altro tema chiaro (es. Solarized Light, Gruvbox light)?
3. **Tema "segui il sistema":** aggiungere `[ ] Follow system light/dark` (Mocha ↔ Latte) o solo scelta manuale?
4. **Settings come 4ª voce di navigazione** (scelta di questo documento) oppure dentro `⋮` della Library (3 voci in nav, bersagli più larghi).
5. **Dimensione base 14 sp (≈ 44 colonne)** va bene per leggere a distanza di braccio? Alternativa 15 sp (≈ 41 colonne, titoli più corti).
6. **Sheet in-window (`PyusicSheet`) invece di `ModalBottomSheet`:** conferma. Più lavoro (gestione di Indietro, IME, focus) ma niente finestra che copre la snackbar.
7. **Trascinamento della coda:** libreria `sh.calvin.reorderable` (nuova dipendenza) o implementazione propria in `LazyColumn`.
8. **Notifica:** vettori propri per prev/play/pause/next e small icon `>_`: ok, oppure icone predefinite di Media3 (non coerenti con la TUI)?
9. **Timer "End of track"**: richiede un'estensione di `PlayerController`; includerlo ora o dopo?
10. **Discover:** serve *Not interested* (nasconde un brano) e la riga `Based on: …` (richiede che il core restituisca i semi)? 20 brani o 10?
11. **Download su rete mobile:** `Use mobile data once` per voce o un'impostazione `Wi-Fi only` con eccezione manuale basta?
12. **Landscape e tablet:** bloccare in portrait nella v2?
13. **Copertina:** con `maxresdefault` si mostra il quadrato centrale (taglia ai lati un po' di 16:9) oppure l'immagine 16:9 intera in un riquadro largo? Per i brani "Topic" già quadrati nessun taglio.
14. **Importare un tema dal PC:** proposta futura, leggere un `colors.toml` di Omarchy da file/appunti per creare un 7° tema "Custom" (non richiesto ora).
15. **Nav con badge Downloads** (`Downloads·2`) va bene come unico indicatore globale di attività?

## 14. Storico: design v1 (2026-12-04, superato)

La v1 (Material 3 sobrio, sfondo `#101114`, accento verde menta `#7FD1B9`, preferito = stella gialla, font di sistema Roboto, `NavigationBar` M3 con icone, forme da 4 a 28 dp, copertina con angoli da 12 dp, icone `material-icons-extended`) è sostituita da questa v2 per le voci 6-7 della Fase 3b. Restano valide e già implementate (`com.pyusic.app.ui`): shell con bottom nav + mini player + Now Playing espandibile + snackbar; Library con aggiunta URL e rimozione con Annulla; Playlist/Preferiti con cache, filtro, banner offline, morti, swipe e long-press; Search con errore/riprova; Now Playing con seek, shuffle/repeat, preferito, radio, timer, qualità stream; coda con rimozione e "sposta su/giù". Deviazioni di implementazione v1 ancora vere: coda come pannello nella stessa finestra (non `ModalBottomSheet`); transizione mini → player come slide; cronologia ricerche solo in memoria; `PlaybackService.onAddMediaItems` legge la modalità stream una volta per batch. Le specifiche v1 su matrice stati riga, accessibilità e chiavi `LazyColumn` (`"$id#$index"`) sono state riprese e aggiornate sopra.

## Appendice A — Script del contrasto (eseguito) e risultato

Script Python 3 senza dipendenze (calcola i rapporti WCAG 2.x; dove una coppia non passa, schiarisce/scurisce il colore di testo di piccoli passi di luminosità HLS fino a 4,5:1; per `selection` sposta la selezione verso lo sfondo finché `foreground` e `accent` superano 4,5:1). Eseguito con `python3 contrast.py`; l'output è quello della sezione 5.2.

```python
import colorsys, json
KEYS="background dark_background lighter_background foreground dark_foreground accent muted selection red yellow green magenta cyan blue".split()
T={
"Catppuccin Mocha":dict(mode="dark",background="#1e1e2e",dark_background="#181825",lighter_background="#313244",foreground="#cdd6f4",dark_foreground="#7f849c",accent="#89b4fa",muted="#585b70",selection="#45475a",red="#f38ba8",yellow="#f9e2af",green="#a6e3a1",magenta="#f5c2e7",cyan="#94e2d5",blue="#89b4fa"),
"Tokyo Night":dict(mode="dark",background="#1a1b26",dark_background="#16161e",lighter_background="#292e42",foreground="#c0caf5",dark_foreground="#565f89",accent="#7aa2f7",muted="#414868",selection="#33467c",red="#f7768e",yellow="#e0af68",green="#9ece6a",magenta="#bb9af7",cyan="#7dcfff",blue="#7aa2f7"),
"Gruvbox":dict(mode="dark",background="#282828",dark_background="#1d2021",lighter_background="#3c3836",foreground="#ebdbb2",dark_foreground="#a89984",accent="#fabd2f",muted="#665c54",selection="#504945",red="#fb4934",yellow="#fabd2f",green="#b8bb26",magenta="#d3869b",cyan="#8ec07c",blue="#83a598"),
"Nord":dict(mode="dark",background="#2e3440",dark_background="#272c36",lighter_background="#3b4252",foreground="#d8dee9",dark_foreground="#7b88a1",accent="#88c0d0",muted="#4c566a",selection="#434c5e",red="#bf616a",yellow="#ebcb8b",green="#a3be8c",magenta="#b48ead",cyan="#8fbcbb",blue="#81a1c1"),
"Rose Pine":dict(mode="dark",background="#191724",dark_background="#14121f",lighter_background="#26233a",foreground="#e0def4",dark_foreground="#908caa",accent="#c4a7e7",muted="#6e6a86",selection="#403d52",red="#eb6f92",yellow="#f6c177",green="#8dbf9d",magenta="#ebbcba",cyan="#9ccfd8",blue="#5b9bb5"),
"Catppuccin Latte":dict(mode="light",background="#eff1f5",dark_background="#e6e9ef",lighter_background="#ccd0da",foreground="#4c4f69",dark_foreground="#6c6f85",accent="#1e66f5",muted="#9ca0b0",selection="#bcc0cc",red="#d20f39",yellow="#df8e1d",green="#40a02b",magenta="#ea76cb",cyan="#179299",blue="#1e66f5"),
}
def rgb(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16)/255 for i in (0,2,4))
def hexs(c): return '#%02x%02x%02x'%tuple(round(max(0,min(1,v))*255) for v in c)
def lum(h):
    f=lambda v: v/12.92 if v<=0.03928 else ((v+0.055)/1.055)**2.4
    r,g,b=map(f,rgb(h)); return .2126*r+.7152*g+.0722*b
def cr(a,b):
    la,lb=lum(a),lum(b); 
    if la<lb: la,lb=lb,la
    return (la+.05)/(lb+.05)
def shift(h,mode,step=0.01):
    r,g,b=rgb(h); hh,l,s=colorsys.rgb_to_hls(r,g,b)
    l=min(1,l+step) if mode=="dark" else max(0,l-step)
    return hexs(colorsys.hls_to_rgb(hh,l,s))
BG=["background","dark_background","lighter_background"]
# (key, backgrounds, minimum)
REQ=[("foreground",BG+["selection"],4.5),("dark_foreground",BG,4.5),("accent",BG+["selection"],4.5)]+\
    [(k,BG,4.5) for k in "red yellow green magenta cyan blue".split()]
def check(p,fix=False):
    changes=[]
    for k,bgs,m in REQ:
        bgs=[b for b in bgs if b!="selection"]; n=0
        while min(cr(p[k],p[b]) for b in bgs)<m and n<60:
            if not fix: break
            p[k]=shift(p[k],p["mode"]); n+=1
    inv="light" if p["mode"]=="dark" else "dark"   # move selection toward the background, away from the text
    n=0
    while min(cr(p[k],p["selection"]) for k in ("foreground","accent"))<4.5 and n<60:
        p["selection"]=shift(p["selection"],inv); n+=1
    return p
def on_accent(p):
    c=max(("background","dark_background"),key=lambda k:cr(p[k],p["accent"])); return c
def table(p):
    rows=[]
    for k,bgs,m in REQ:
        for b in bgs: rows.append((k,b,cr(p[k],p[b]),m))
    return rows
out=[]
fixed={}
for name,p in T.items():
    orig=dict(p); q=check(dict(p),fix=True); fixed[name]=q
    print(f"\n=== {name} ({p['mode']}) ===")
    ch=[(k,orig[k],q[k]) for k in KEYS if orig[k]!=q[k]]
    fails=[(k,b,r) for k,b,r,m in table(orig) if r<m]
    print("originale: %d coppie sotto soglia: %s"%(len(fails),", ".join(f"{k}/{b[:4]}={r:.2f}" for k,b,r in fails) or "-"))
    print("correzioni:", ", ".join(f"{k} {a}->{b}" for k,a,b in ch) or "nessuna")
    # final table: min per role
    print(f"{'ruolo (testo >=4.5)':22}{'bg':>7}{'dark':>7}{'light':>7}{'sel':>7}")
    for k,bgs,m in REQ:
        v=[cr(q[k],q[b]) for b in bgs]
        cells="".join(f"{x:7.2f}" for x in v)+("       " if len(v)==3 else "")
        print(f"{k:22}{cells}  {'OK' if min(v)>=m else 'FAIL'}")
    oa=on_accent(q); print(f"on_accent = {oa} ({q[oa]}) su accent: {cr(q[oa],q['accent']):.2f}  {'OK' if cr(q[oa],q['accent'])>=4.5 else 'FAIL'}")
    fl=[(k,cr(q[oa],q[k])) for k in ("red","magenta","cyan")]
    print("on_accent su riempimenti M3: "+", ".join(f"{k}={v:.2f}" for k,v in fl)+"  "+("OK" if all(v>=4.5 for _,v in fl) else "FAIL"))
    comp=[cr(q['dark_foreground'],q[b]) for b in BG]
    print("componenti outline(dark_foreground) su bg/dark/light: "+"/".join(f"{x:.2f}" for x in comp)+"  (>=3 richiesto) "+("OK" if min(comp)>=3 else "FAIL"))
    ac=[cr(q['accent'],q[b]) for b in BG]
    print("componenti accent su bg/dark/light: "+"/".join(f"{x:.2f}" for x in ac)+" "+("OK" if min(ac)>=3 else "FAIL"))
    print(f"info (non richiesto): muted/bg={cr(q['muted'],q['background']):.2f} (solo cornici decorative), selection/bg={cr(q['selection'],q['background']):.2f}")
json.dump(fixed,open("fixed.json","w"),indent=1)
print("\n--- palette finali ---")
for n,q in fixed.items(): print(n, " ".join(f"{k}={q[k]}" for k in KEYS))
```
