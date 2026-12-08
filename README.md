# KYK TV

Player IPTV nativo per smartphone Android, Android TV e Google TV, con interfaccia in italiano. Richiede Android 8.0 o successivo e un account Xtream autorizzato con endpoint HTTP o HTTPS. Preferisci HTTPS se il provider lo offre. Con HTTP, credenziali e video viaggiano senza cifratura.

## APK debug

Dalla scheda [Actions](https://github.com/MakeITBetterSAGL/kyk-tv/actions/workflows/android.yml), apri l’esecuzione riuscita del branch `develop` e scarica l’artefatto **KYK-TV-0.2.0-debug**. Estrai e installa `app-debug.apk`, oppure collegati al dispositivo via ADB:

```sh
adb install -r app-debug.apk
```

Per compilare in locale servono JDK 17 e Android SDK 35. Su Windows usa `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

L’APK locale si trova in `app/build/outputs/apk/debug/app-debug.apk`.

## Versione 0.2.0

- Accesso Xtream e salvataggio locale cifrato con una chiave Android Keystore.
- Cataloghi Diretta, Film e Serie. Film e Serie si caricano all’apertura delle rispettive schede, con stagioni ed episodi nella scheda della serie.
- Impostazioni per nascondere categorie, attivare separatamente Film e Serie e mostrare il numero Xtream dei canali. Le preferenze si salvano per account su ogni dispositivo. I numeri sono nascosti per impostazione iniziale.
- Riproduzione a schermo intero. Tocca il video o usa il D-pad per far apparire i controlli. Per la diretta, in caso di errore, puoi ritentare o cambiare tra HLS e MPEG-TS.
- Rimozione delle credenziali quando esci dall’account.

La cache Room, i preferiti, l’EPG, la ricerca, la cronologia, «Continua a guardare», la riconnessione persistente e gli account multipli restano previsti per le prossime versioni.

## Prova su dispositivo

1. Apri KYK TV. Su TV verifica che compaia nel launcher e che il D-pad raggiunga i campi di accesso.
2. Accedi con un account autorizzato. Seleziona una categoria e avvia un canale live.
3. Usa Indietro per tornare al catalogo. Ripeti la riproduzione con un film e un episodio.
4. In Impostazioni, nascondi una categoria e controlla che i suoi contenuti spariscano anche da «Tutte le categorie». Disattiva Film e Serie separatamente e verifica che le relative schede spariscano.
5. Attiva «Mostra numero canale» e controlla i canali numerati dal provider. Riavvia l’app e verifica il ripristino delle impostazioni e dell’account.
