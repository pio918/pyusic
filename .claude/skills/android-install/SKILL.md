---
name: android-install
description: Compila l'app Android in debug, la installa sul telefono collegato e la avvia. Usalo per vedere una modifica sul dispositivo.
---
1. `cd android && ./gradlew assembleDebug -q` (se manca `local.properties`: `echo "sdk.dir=$HOME/Android/Sdk" > local.properties`).
2. `ADB=~/Android/Sdk/platform-tools/adb; $ADB devices` — serve esattamente un dispositivo "device"; altrimenti chiedi all'utente di collegarlo/sbloccarlo.
3. `$ADB install -r app/build/outputs/apk/debug/app-debug.apk`.
4. `$ADB shell monkey -p com.pyusic.app -c android.intent.category.LAUNCHER 1`.
5. Riporta l'esito reale di ogni passo (errori di build inclusi), senza dichiarare successo se non è verificato.
