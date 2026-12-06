---
name: android-verify
description: Checklist di verifica su dispositivo per l'app Pyusic (riproduzione, notifica, chiusura dal task manager, lingua, copertine). Delega ad android-verify.
---
Lancia l'agente `android-verify` con la checklist pertinente alla modifica fatta:
- Riproduzione: avvio brano, pausa/ripresa, brano successivo, ripresa dopo riavvio.
- Notifica/widget: il tocco apre Now Playing (anche con app aperta); pulsanti funzionanti.
- Task manager: dopo lo swipe del task, `dumpsys media_session` non mostra più Pyusic e l'audio è fermo.
- Lingua: tutte le schermate coerenti in inglese; cambio a italiano senza riavvio manuale.
- Copertine: nitide (richiesta `maxresdefault`, ripiego su `hqdefault`), senza bande nere.
- Playlist locali / Discover: creazione, aggiunta, rimozione, nessun duplicato in Discover.
Si usa la copia della libreria del PC (mai l'originale).
