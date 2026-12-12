# KYK TV

Player IPTV nativo per smartphone Android, Android TV e Google TV, con interfaccia in italiano. Richiede Android 8.0 o successivo e un account Xtream autorizzato con endpoint HTTP o HTTPS. Preferisci HTTPS se il provider lo offre. Con HTTP, credenziali e video viaggiano senza cifratura.

## APK debug

Dalla scheda [Actions](https://github.com/MakeITBetterSAGL/kyk-tv/actions/workflows/android.yml), apri l’esecuzione riuscita del branch `develop` e scarica l’artefatto **KYK-TV-0.10.0-debug**. Estrai e installa `app-debug.apk`, oppure collegati al dispositivo via ADB:

```sh
adb install -r app-debug.apk
```

Per compilare in locale servono JDK 17 e Android SDK 35. Su Windows usa `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

L’APK locale si trova in `app/build/outputs/apk/debug/app-debug.apk`.

## Versione 0.10.0

- Apri i controlli del player per vedere il titolo EPG in onda, la risoluzione video effettiva e i KB/s ricevuti.
- Film e Serie mostrano le locandine in tre colonne. I film aprono una scheda con i dati del provider prima della riproduzione.
- **Informazioni** mostra la versione installata e apre GitHub Actions per verificare e scaricare una build.

## Versione 0.9.0

- Le impostazioni si aprono in schermate dedicate. Gli interruttori sono sulla destra e il focus del telecomando è evidenziato.
- Una pressione prolungata nasconde una categoria. Puoi ripristinarla in **Gestione categorie**.
- Durante la diretta, con i controlli del player chiusi, Sinistra e Destra passano al canale adiacente nell’elenco aperto.
- In **Gestione provider → Gestisci dal telefono via QR**, mostra il codice sul dispositivo da configurare. Sul telefono apri KYK TV e usa lo scanner nella stessa sezione. Conferma la modifica sul ricevente.
- Per copiare le impostazioni, apri **Ricevi impostazioni via QR** al primo avvio del nuovo dispositivo. Dal dispositivo precedente apri lo scanner in Gestione provider e invia i dati. Su un dispositivo senza fotocamera è disponibile l’inserimento manuale del codice. Il trasferimento include il provider attivo e le preferenze di KYK TV, usa la rete locale e richiede conferma sul ricevente. Il codice scade dopo due minuti.

## Versione 0.8.0

- Le impostazioni si aprono a fisarmonica. **Posizione categorie** e **Lingua** sono voci principali. **Visualizzazione** permette di regolare separatamente la dimensione dell’interfaccia e quella dei caratteri.
- La barra del catalogo mostra il logo KYK TV. In modalità fisarmonica, Giù dall’intestazione porta al primo canale a sinistra. Giù dall’ultima riga apre la categoria successiva e mantiene visibile la sua intestazione.

- All’avvio compare il logo KYK TV. Dopo il primo caricamento riuscito, la Diretta si apre dal catalogo cifrato salvato sul dispositivo e si aggiorna in parallelo.
- Con **Visualizzazione → Posizione categorie → Fisarmonica** si vedono prima le sole categorie. Aprine una per vedere i canali. Premi Indietro o seleziona di nuovo il titolo per richiuderla.
- Su TV il menu dei preferiti compare al rilascio di una pressione prolungata di OK. Una pressione successiva conferma la voce scelta.
- **Nascondi canali per filtro** applica le regole ai nomi dei canali della Diretta per account. Un testo semplice cerca ovunque nel nome. `%` e `*` rappresentano qualsiasi sequenza. Ad esempio `%FHD%` nasconde le voci con FHD anche dalla ricerca e dalle varianti del player.

- La Diretta mostra tre canali per riga, con logo e nome affiancati. Tieni premuto il canale o il tasto OK del telecomando per aprire il menu e aggiungere o rimuovere il canale dai **Preferiti**.
- La **Guida TV (EPG)** carica la programmazione per canale fornita da Xtream. Nel menu puoi attivarla, aprirla e scegliere 4, 8 o 16 programmi. È accessibile anche dal player.
- **Visualizzazione** include il tema Intermedio, 14 palette, 10 caratteri di sistema e un interruttore per i loghi dei canali.
- Durante la riproduzione, **Risoluzione** mostra le varianti del canale e le tracce video disponibili. Il tasto Menu del telecomando apre la stessa scelta sui dispositivi che lo supportano.
- In **Visualizzazione** puoi posizionare le categorie a sinistra e scegliere italiano, inglese, francese, tedesco o afrikaans.
- Il raggruppamento usa nome, risoluzione nella categoria e identificativo EPG. Le varianti compatibili di categorie nascoste restano selezionabili nel player.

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

La cache di Film e Serie, la cronologia, «Continua a guardare», la riconnessione persistente e gli account multipli restano previsti per le prossime versioni.

## Prova su dispositivo

1. Apri KYK TV. Su TV verifica che compaia nel launcher e che il D-pad raggiunga i campi di accesso.
2. Accedi con un account autorizzato. Seleziona una categoria e avvia un canale live.
3. Usa Indietro per tornare al catalogo. Ripeti la riproduzione con un film e un episodio.
4. In Impostazioni, nascondi una categoria e controlla che i suoi contenuti spariscano anche da «Tutte le categorie». Disattiva Film e Serie separatamente e verifica che le relative schede spariscano.
5. In «Visualizzazione» prova i tre temi e le due posizioni delle categorie. Attiva «Mostra numero canale» e controlla i canali numerati dal provider.
6. In «Aggiornamento cataloghi» prova «Aggiorna ora» e imposta un intervallo. Riavvia l’app e verifica che le preferenze siano state salvate.
