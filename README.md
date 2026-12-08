# KYK TV

Player IPTV nativo per smartphone Android, Android TV e Google TV, con interfaccia in italiano. Richiede Android 8.0 o successivo e un account Xtream autorizzato con endpoint HTTP o HTTPS. Preferisci HTTPS se il provider lo offre. Con HTTP, credenziali e video viaggiano senza cifratura.

## APK debug

Dalla scheda [Actions](https://github.com/MakeITBetterSAGL/kyk-tv/actions/workflows/android.yml), apri l’esecuzione riuscita del branch `develop` e scarica l’artefatto **KYK-TV-0.4.0-debug**. Estrai e installa `app-debug.apk`, oppure collegati al dispositivo via ADB:

```sh
adb install -r app-debug.apk
```

Per compilare in locale servono JDK 17 e Android SDK 35. Su Windows usa `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

L’APK locale si trova in `app/build/outputs/apk/debug/app-debug.apk`.

## Versione 0.4.0

- Accesso Xtream e salvataggio locale cifrato con una chiave Android Keystore.
- Cataloghi Diretta, Film e Serie. Film e Serie si caricano all’apertura delle rispettive schede, con stagioni ed episodi nella scheda della serie.
- **Attivazione cataloghi** per accendere o spegnere separatamente Film e Serie.
- **Gestione categorie** per scegliere le categorie visibili di Diretta, Film e Serie, anche tutte insieme.
- **Visualizzazione** per scegliere tema, palette blu, verde, gialla o rosa soft e scala di testo e interfaccia. Qui si impostano anche i numeri Xtream e la posizione delle categorie. Tema, palette e scala valgono per l’app. Le preferenze dei cataloghi valgono per l’account sul dispositivo.
- La ricerca filtra per nome nel catalogo selezionato e accetta anche il numero esatto di un canale.
- **Gestione provider Xtream** per verificare e sostituire l’account attivo o rimuoverlo.
- **Riproduzione** per raggruppare le varianti live con lo stesso nome base e suffissi riconosciuti come SD, HD, FHD o 4K. La qualità automatica usa la stima di banda di Media3. Il passaggio fra URL separati riapre il flusso e può causare un breve stacco.
- **Aggiornamento cataloghi** per aggiornare i cataloghi attivi su richiesta o automaticamente ogni 1, 6, 12 o 24 ore. L’aggiornamento automatico è eseguito mentre l’app è in primo piano e, per impostazione iniziale, è ogni 24 ore.
- Riproduzione a schermo intero. Tocca il video o usa il D-pad per far apparire i controlli. Per la diretta, in caso di errore, puoi ritentare o cambiare tra HLS e MPEG-TS.
- Rimozione delle credenziali quando esci dall’account.

La cache Room, i preferiti, l’EPG, la ricerca, la cronologia, «Continua a guardare», la riconnessione persistente e gli account multipli restano previsti per le prossime versioni.

## Prova su dispositivo

1. Apri KYK TV. Su TV verifica che compaia nel launcher e che il D-pad raggiunga i campi di accesso.
2. Accedi con un account autorizzato. Seleziona una categoria e avvia un canale live.
3. Usa Indietro per tornare al catalogo. Ripeti la riproduzione con un film e un episodio.
4. In Impostazioni, nascondi una categoria e controlla che i suoi contenuti spariscano anche da «Tutte le categorie». Disattiva Film e Serie separatamente e verifica che le relative schede spariscano.
5. In «Visualizzazione» prova i tre temi e le due posizioni delle categorie. Attiva «Mostra numero canale» e controlla i canali numerati dal provider.
6. In «Aggiornamento cataloghi» prova «Aggiorna ora» e imposta un intervallo. Riavvia l’app e verifica che le preferenze siano state salvate.
