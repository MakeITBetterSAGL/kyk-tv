# KYK TV

Player IPTV nativo per smartphone Android, Android TV e Google TV, con interfaccia in italiano. Richiede Android 8.0 o successivo e un account Xtream autorizzato con endpoint HTTP o HTTPS. Preferisci HTTPS se il provider lo offre. Con HTTP, credenziali e video viaggiano senza cifratura.

## APK debug

Dalla scheda [Actions](https://github.com/MakeITBetterSAGL/kyk-tv/actions/workflows/android.yml), apri l’esecuzione riuscita del branch `develop` e scarica l’artefatto **KYK-TV-0.1.0-debug**. Estrai e installa `app-debug.apk`, oppure collegati al dispositivo via ADB:

```sh
adb install -r app-debug.apk
```

Per compilare in locale servono JDK 17 e Android SDK 35. Su Windows usa `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

L’APK locale si trova in `app/build/outputs/apk/debug/app-debug.apk`.

## Versione 0.1.0

- Accesso Xtream e salvataggio locale cifrato con una chiave Android Keystore.
- Importazione delle categorie e dei canali live. Filtro per categoria con griglia touch e navigazione D-pad.
- Riproduzione HLS con Media3. In caso di errore, puoi ritentare o usare MPEG-TS.
- Rimozione delle credenziali quando esci dall’account.

La cache Room, i preferiti, l’EPG, la ricerca, il catalogo VOD e serie, la cronologia, «Continua a guardare», la selezione esplicita delle tracce, la riconnessione persistente e gli account multipli restano previsti per le prossime versioni.

## Prova su dispositivo

1. Apri KYK TV. Su TV verifica che compaia nel launcher e che il D-pad raggiunga i campi di accesso.
2. Accedi con un account autorizzato. Seleziona una categoria e avvia un canale live.
3. Verifica ritorno al catalogo, ripristino dell’account al riavvio e rimozione delle credenziali all’uscita.
