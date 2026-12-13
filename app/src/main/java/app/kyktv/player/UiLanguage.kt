package app.kyktv.player

import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow

internal enum class UiLanguage(val label: String, val tag: String) {
    IT("Italiano", "it"), EN("English", "en"), FR("Français", "fr"), DE("Deutsch", "de"), AF("Afrikaans", "af"),
    ES("Español", "es"), PT("Português", "pt"), AR("العربية", "ar"), EL("Ελληνικά", "el"),
    JA("日本語", "ja"), KO("한국어", "ko"), ZH("中文", "zh"), DA("Dansk", "da"),
    NB("Norsk bokmål", "nb"), FI("Suomi", "fi"), SV("Svenska", "sv");

    companion object {
        val displayOrder = listOf(EN, AF, AR, ZH, DA, FI, FR, DE, EL, IT, JA, KO, NB, PT, ES, SV)
    }
}

internal val LocalUiLanguage = staticCompositionLocalOf { UiLanguage.IT }

@Composable
internal fun ui(text: String): String = translate(text, LocalUiLanguage.current)

internal fun translate(text: String, language: UiLanguage): String {
    if (language == UiLanguage.IT) return text
    val index = language.ordinal - 1
    localizedLabels[text]?.getOrNull(index - 4)?.let { return it }
    translations[text]?.let { choices -> return choices.getOrNull(index) ?: choices.first() }
    newEnglishLabels[text]?.let { return it }
    if (text.startsWith("✓ ")) return "✓ ${translate(text.drop(2), language)}"
    for (prefix in listOf("Attivo · ", "Disattivo · ", "Stagione ", "Episodio ", "Cerca in ")) {
        if (text.startsWith(prefix)) {
            val word = prefix.trimEnd().removeSuffix(" ·")
            val suffix = text.removePrefix(prefix)
            val localizedSuffix = if (word == "Cerca in") translate(
                suffix.replaceFirstChar { it.uppercase() }, language
            ).lowercase() else translate(suffix, language)
            return translate(word, language) + prefix.removePrefix(word) + localizedSuffix
        }
    }
    return text
}

@Composable
internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    MaterialText(ui(text), modifier, color = color, style = style, maxLines = maxLines, overflow = overflow)
}

private val translations = mapOf(
    "Episodi" to listOf("Episodes", "Épisodes", "Folgen", "Episodes"),
    "Verifica aggiornamenti" to listOf("Check for updates", "Vérifier les mises à jour", "Auf Updates prüfen", "Soek vir opdaterings"),
    "Aggiornamento disponibile" to listOf("Update available", "Mise à jour disponible", "Update verfügbar", "Opdatering beskikbaar"),
    "Hai già la versione più recente." to listOf("You have the latest version.", "Vous avez la dernière version.", "Du hast die neueste Version.", "Jy het die jongste weergawe."),
    "Impossibile verificare gli aggiornamenti." to listOf("Unable to check for updates.", "Impossible de vérifier les mises à jour.", "Updates können nicht geprüft werden.", "Kan nie vir opdaterings soek nie."),
    "Scarica da GitHub" to listOf("Download from GitHub", "Télécharger depuis GitHub", "Von GitHub herunterladen", "Laai van GitHub af"),
    "Informazioni" to listOf("About", "À propos", "Info", "Meer oor"),
    "Riproduci" to listOf("Play", "Lire", "Abspielen", "Speel"),
    "Guarda trailer" to listOf("Watch trailer", "Voir la bande-annonce", "Trailer ansehen", "Kyk lokprent"),
    "Descrizione" to listOf("Description", "Description", "Beschreibung", "Beskrywing"),
    "Trama" to listOf("Plot", "Synopsis", "Handlung", "Intrige"),
    "Recensioni" to listOf("Reviews", "Avis", "Rezensionen", "Resensies"),
    "Valutazione" to listOf("Rating", "Note", "Bewertung", "Gradering"),
    "Trailer non disponibile." to listOf("Trailer unavailable.", "Bande-annonce indisponible.", "Trailer nicht verfügbar.", "Lokprent nie beskikbaar nie."),
    "Impossibile caricare la scheda del film." to listOf("Unable to load movie details.", "Impossible de charger la fiche du film.", "Filmdetails konnten nicht geladen werden.", "Kon nie rolprentbesonderhede laai nie."),
    "Nessuna recensione fornita dal provider." to listOf("The provider supplied no reviews.", "Aucun avis fourni par le fournisseur.", "Der Anbieter hat keine Rezensionen geliefert.", "Die verskaffer het geen resensies verskaf nie."),
    "Trama e descrizione non disponibili." to listOf("Plot and description unavailable.", "Synopsis et description indisponibles.", "Handlung und Beschreibung nicht verfügbar.", "Intrige en beskrywing nie beskikbaar nie."),
    "Nessuna app disponibile per aprire il link." to listOf("No app can open this link.", "Aucune application ne peut ouvrir ce lien.", "Keine App kann diesen Link öffnen.", "Geen toepassing kan dié skakel oopmaak nie."),
    "Versione" to listOf("Version", "Version", "Version", "Weergawe"),
    "Player per Android e Android TV" to listOf("Player for Android and Android TV", "Lecteur pour Android et Android TV", "Player für Android und Android TV", "Speler vir Android en Android TV"),
    "Verifica e scarica aggiornamenti" to listOf("Check and download updates", "Vérifier et télécharger les mises à jour", "Updates prüfen und herunterladen", "Soek en laai opdaterings af"),
    "Gli aggiornamenti sono disponibili su GitHub Actions con un account autorizzato." to listOf("Updates are available on GitHub Actions with an authorized account.", "Les mises à jour sont disponibles sur GitHub Actions avec un compte autorisé.", "Updates sind über GitHub Actions mit einem berechtigten Konto verfügbar.", "Opdaterings is beskikbaar op GitHub Actions met ’n gemagtigde rekening."),
    "Dimensione interfaccia" to listOf("Interface size", "Taille de l’interface", "Größe der Oberfläche", "Koppelvlakgrootte"),
    "Dimensione caratteri" to listOf("Text size", "Taille du texte", "Schriftgröße", "Teksgrootte"),
    "Attivazione loghi canali" to listOf("Channel logos", "Logos des chaînes", "Senderlogos", "Kanaallogo’s"),
    "Gestione provider" to listOf("Manage providers", "Gérer les fournisseurs", "Anbieter verwalten", "Bestuur verskaffers"),
    "Filtri per nascondere i canali" to listOf("Channel hiding filters", "Filtres de masquage des chaînes", "Filter zum Ausblenden von Sendern", "Filters om kanale te versteek"),
    "Fisarmonica" to listOf("Accordion", "Accordéon", "Aufklappbar", "Trekklavier"),
    "Nascondi canali per filtro" to listOf("Hide channels by filter", "Masquer les chaînes par filtre", "Sender per Filter ausblenden", "Versteek kanale met ’n filter"),
    "Aggiornamento non riuscito. Mostro il catalogo salvato." to listOf("Refresh failed. Showing the saved catalog.", "Échec de la mise à jour. Le catalogue enregistré est affiché.", "Aktualisierung fehlgeschlagen. Der gespeicherte Katalog wird angezeigt.", "Opdatering het misluk. Wys die gestoorde katalogus."),
    "Un testo semplice cerca ovunque nel nome. % e * sostituiscono qualsiasi sequenza." to listOf("Plain text matches anywhere in the name. % and * match any sequence.", "Le texte simple correspond à toute partie du nom. % et * remplacent toute séquence.", "Klartext wird überall im Namen gesucht. % und * stehen für beliebige Zeichenfolgen.", "Gewone teks pas enige plek in die naam. % en * vervang enige reeks."),
    "Nome o filtro del canale" to listOf("Channel name or filter", "Nom ou filtre de chaîne", "Sendername oder Filter", "Kanaalnaam of filter"),
    "Aggiungi filtro" to listOf("Add filter", "Ajouter un filtre", "Filter hinzufügen", "Voeg filter by"),
    "Rimuovi filtro" to listOf("Remove filter", "Supprimer le filtre", "Filter entfernen", "Verwyder filter"),
    "Nessun filtro attivo." to listOf("No active filters.", "Aucun filtre actif.", "Keine aktiven Filter.", "Geen aktiewe filters nie."),
    "Intermedio" to listOf("Dim", "Intermédiaire", "Gedimmt", "Gedof"),
    "Indaco" to listOf("Indigo", "Indigo", "Indigo", "Indigo"),
    "Viola" to listOf("Purple", "Violet", "Violett", "Pers"),
    "Lavanda" to listOf("Lavender", "Lavande", "Lavendel", "Laventel"),
    "Petrolio" to listOf("Petrol blue", "Bleu pétrole", "Petrolblau", "Petrolblou"),
    "Turchese" to listOf("Turquoise", "Turquoise", "Türkis", "Turkoois"),
    "Menta" to listOf("Mint", "Menthe", "Minze", "Munt"),
    "Oliva" to listOf("Olive", "Olive", "Oliv", "Olyf"),
    "Ambra" to listOf("Amber", "Ambre", "Bernstein", "Amber"),
    "Corallo" to listOf("Coral", "Corail", "Koralle", "Koraal"),
    "Rame" to listOf("Copper", "Cuivre", "Kupfer", "Koper"),
    "Predefinito" to listOf("Default", "Par défaut", "Standard", "Verstek"),
    "Condensato" to listOf("Condensed", "Condensé", "Schmal", "Saamgepers"),
    "Medio" to listOf("Medium", "Moyen", "Mittel", "Medium"),
    "Leggero" to listOf("Light", "Léger", "Leicht", "Lig"),
    "Nero" to listOf("Heavy", "Très gras", "Fett", "Swaar"),
    "Con grazie" to listOf("Serif", "Avec empattements", "Mit Serifen", "Met serifs"),
    "Monospaziato" to listOf("Monospace", "Chasse fixe", "Festbreite", "Vaste breedte"),
    "Monospaziato con grazie" to listOf("Serif monospace", "Chasse fixe avec empattements", "Festbreite mit Serifen", "Vaste breedte met serifs"),
    "Maiuscoletto" to listOf("Small caps", "Petites capitales", "Kapitälchen", "Kleinhoofletters"),
    "Informale" to listOf("Casual", "Informel", "Locker", "Informeel"),
    "Carattere dell’interfaccia" to listOf("Interface font", "Police de l’interface", "Schriftart der Oberfläche", "Koppelvlaklettertipe"),
    "Mostra loghi dei canali" to listOf("Show channel logos", "Afficher les logos des chaînes", "Senderlogos anzeigen", "Wys kanaallogo’s"),
    "Guida TV (EPG)" to listOf("TV guide (EPG)", "Guide TV (EPG)", "TV-Programm (EPG)", "TV-gids (EPG)"),
    "Guida TV" to listOf("TV guide", "Guide TV", "TV-Programm", "TV-gids"),
    "Attiva guida TV" to listOf("Enable TV guide", "Activer le guide TV", "TV-Programm aktivieren", "Aktiveer TV-gids"),
    "Programmi per canale" to listOf("Programs per channel", "Programmes par chaîne", "Sendungen pro Sender", "Programme per kanaal"),
    "Apri guida TV" to listOf("Open TV guide", "Ouvrir le guide TV", "TV-Programm öffnen", "Maak TV-gids oop"),
    "Cerca un canale" to listOf("Find a channel", "Rechercher une chaîne", "Sender suchen", "Soek ’n kanaal"),
    "Impossibile caricare la guida TV." to listOf("Unable to load the TV guide.", "Impossible de charger le guide TV.", "TV-Programm kann nicht geladen werden.", "Kan nie die TV-gids laai nie."),
    "Nessun programma disponibile." to listOf("No programs available.", "Aucun programme disponible.", "Keine Sendungen verfügbar.", "Geen programme beskikbaar nie."),
    "In onda" to listOf("On now", "À l’antenne", "Läuft jetzt", "Nou op die lug"),
    "Senza categoria" to listOf("Uncategorized", "Sans catégorie", "Ohne Kategorie", "Sonder kategorie"),
    "Impostazioni" to listOf("Settings", "Paramètres", "Einstellungen", "Instellings"),
    "Cerca" to listOf("Search", "Rechercher", "Suchen", "Soek"),
    "Rimuovi dai preferiti" to listOf("Remove from favorites", "Retirer des favoris", "Aus Favoriten entfernen", "Verwyder uit gunstelinge"),
    "Aggiungi ai preferiti" to listOf("Add to favorites", "Ajouter aux favoris", "Zu Favoriten hinzufügen", "Voeg by gunstelinge"),
    "Preferiti" to listOf("Favorites", "Favoris", "Favoriten", "Gunstelinge"),
    "Risoluzione" to listOf("Resolution", "Résolution", "Auflösung", "Resolusie"),
    "Automatica" to listOf("Automatic", "Automatique", "Automatisch", "Outomaties"),
    "Indietro" to listOf("Back", "Retour", "Zurück", "Terug"),
    "Chiudi" to listOf("Close", "Fermer", "Schließen", "Maak toe"),
    "Riprova" to listOf("Retry", "Réessayer", "Erneut versuchen", "Probeer weer"),
    "Usa HLS" to listOf("Use HLS", "Utiliser HLS", "HLS verwenden", "Gebruik HLS"),
    "Usa MPEG-TS" to listOf("Use MPEG-TS", "Utiliser MPEG-TS", "MPEG-TS verwenden", "Gebruik MPEG-TS"),
    "Impossibile riprodurre questo contenuto." to listOf("Unable to play this content.", "Impossible de lire ce contenu.", "Dieser Inhalt kann nicht abgespielt werden.", "Kan nie hierdie inhoud speel nie."),
    "Diretta" to listOf("Live", "Direct", "Live", "Regstreeks"),
    "Film" to listOf("Movies", "Films", "Filme", "Rolprente"),
    "Serie" to listOf("Series", "Séries", "Serien", "Reekse"),
    "Tutte" to listOf("All", "Toutes", "Alle", "Almal"),
    "Accedi al tuo account Xtream" to listOf("Sign in to your Xtream account", "Connectez-vous à votre compte Xtream", "Bei deinem Xtream-Konto anmelden", "Meld by jou Xtream-rekening aan"),
    "Modifica provider Xtream" to listOf("Edit Xtream provider", "Modifier le fournisseur Xtream", "Xtream-Anbieter bearbeiten", "Wysig Xtream-verskaffer"),
    "Indirizzo del provider" to listOf("Provider address", "Adresse du fournisseur", "Anbieteradresse", "Verskafferadres"),
    "https:// oppure http://" to listOf("https:// or http://", "https:// ou http://", "https:// oder http://", "https:// of http://"),
    "Con HTTP, credenziali e video viaggiano senza cifratura." to listOf("With HTTP, credentials and video are transmitted unencrypted.", "Avec HTTP, les identifiants et la vidéo sont transmis sans chiffrement.", "Bei HTTP werden Zugangsdaten und Video unverschlüsselt übertragen.", "Met HTTP word aanmeldbesonderhede en video ongeënkripteer gestuur."),
    "Nome utente" to listOf("Username", "Nom d’utilisateur", "Benutzername", "Gebruikersnaam"),
    "Password" to listOf("Password", "Mot de passe", "Passwort", "Wagwoord"),
    "Verifica in corso…" to listOf("Checking…", "Vérification…", "Wird geprüft…", "Kontroleer tans…"),
    "Verifica e salva" to listOf("Check and save", "Vérifier et enregistrer", "Prüfen und speichern", "Kontroleer en stoor"),
    "Accedi" to listOf("Sign in", "Se connecter", "Anmelden", "Meld aan"),
    "Annulla" to listOf("Cancel", "Annuler", "Abbrechen", "Kanselleer"),
    "Account salvato" to listOf("Saved account", "Compte enregistré", "Gespeichertes Konto", "Gestoorde rekening"),
    "Rimuovi account" to listOf("Remove account", "Supprimer le compte", "Konto entfernen", "Verwyder rekening"),
    "Attivazione cataloghi" to listOf("Enable catalogs", "Activer les catalogues", "Kataloge aktivieren", "Aktiveer katalogusse"),
    "Gestione categorie" to listOf("Manage categories", "Gérer les catégories", "Kategorien verwalten", "Bestuur kategorieë"),
    "Visualizzazione" to listOf("Display", "Affichage", "Anzeige", "Vertoon"),
    "Aggiornamento cataloghi" to listOf("Catalog refresh", "Mise à jour des catalogues", "Kataloge aktualisieren", "Katalogusverversing"),
    "Gestione provider Xtream" to listOf("Manage Xtream provider", "Gérer le fournisseur Xtream", "Xtream-Anbieter verwalten", "Bestuur Xtream-verskaffer"),
    "Riproduzione" to listOf("Playback", "Lecture", "Wiedergabe", "Terugspeel"),
    "Cataloghi aggiornati." to listOf("Catalogs updated.", "Catalogues mis à jour.", "Kataloge aktualisiert.", "Katalogusse is bygewerk."),
    "Alcuni cataloghi non sono stati aggiornati. Puoi riprovare." to listOf("Some catalogs failed to update. Try again.", "Certains catalogues n’ont pas été mis à jour. Réessayez.", "Einige Kataloge wurden nicht aktualisiert. Versuche es erneut.", "Sommige katalogusse kon nie bygewerk word nie. Probeer weer."),
    "Uscire dall’account?" to listOf("Sign out?", "Se déconnecter ?", "Abmelden?", "Meld af?"),
    "Le credenziali salvate verranno rimosse da questo dispositivo." to listOf("Saved credentials will be removed from this device.", "Les identifiants enregistrés seront supprimés de cet appareil.", "Gespeicherte Zugangsdaten werden von diesem Gerät entfernt.", "Gestoorde aanmeldbesonderhede sal van hierdie toestel verwyder word."),
    "Esci" to listOf("Sign out", "Se déconnecter", "Abmelden", "Meld af"),
    "Impossibile salvare le credenziali su questo dispositivo." to listOf("Unable to save credentials on this device.", "Impossible d’enregistrer les identifiants sur cet appareil.", "Zugangsdaten können auf diesem Gerät nicht gespeichert werden.", "Kan nie aanmeldbesonderhede op hierdie toestel stoor nie."),
    "Impossibile caricare il catalogo." to listOf("Unable to load the catalog.", "Impossible de charger le catalogue.", "Katalog kann nicht geladen werden.", "Kan nie die katalogus laai nie."),
    "Nessun risultato." to listOf("No results.", "Aucun résultat.", "Keine Ergebnisse.", "Geen resultate nie."),
    "Nessun contenuto in questa categoria." to listOf("No content in this category.", "Aucun contenu dans cette catégorie.", "Keine Inhalte in dieser Kategorie.", "Geen inhoud in dié kategorie nie."),
    "Catalogo disattivato." to listOf("Catalog disabled.", "Catalogue désactivé.", "Katalog deaktiviert.", "Katalogus afgeskakel."),
    "Categorie non disponibili." to listOf("Categories unavailable.", "Catégories indisponibles.", "Kategorien nicht verfügbar.", "Kategorieë nie beskikbaar nie."),
    "Nessuna categoria disponibile." to listOf("No categories available.", "Aucune catégorie disponible.", "Keine Kategorien verfügbar.", "Geen kategorieë beskikbaar nie."),
    "Mostra tutte" to listOf("Show all", "Tout afficher", "Alle anzeigen", "Wys almal"),
    "Nascondi tutte" to listOf("Hide all", "Tout masquer", "Alle ausblenden", "Versteek almal"),
    "Mostra numero canale" to listOf("Show channel number", "Afficher le numéro de chaîne", "Sendernummer anzeigen", "Wys kanaalnommer"),
    "Tema" to listOf("Theme", "Thème", "Design", "Tema"),
    "Colore del tema" to listOf("Theme color", "Couleur du thème", "Designfarbe", "Temakleur"),
    "Dimensioni interfaccia" to listOf("Interface size", "Taille de l’interface", "Oberflächengröße", "Koppelvlakgrootte"),
    "Posizione categorie" to listOf("Category position", "Position des catégories", "Position der Kategorien", "Kategorieposisie"),
    "L’aggiornamento automatico avviene mentre KYK TV è aperta." to listOf("Automatic updates run while KYK TV is open.", "La mise à jour automatique se fait quand KYK TV est ouverte.", "Automatische Aktualisierungen laufen, solange KYK TV geöffnet ist.", "Outomatiese opdaterings loop terwyl KYK TV oop is."),
    "Aggiornamento in corso…" to listOf("Updating…", "Mise à jour…", "Wird aktualisiert…", "Werk tans by…"),
    "Aggiorna ora" to listOf("Update now", "Mettre à jour", "Jetzt aktualisieren", "Werk nou by"),
    "Modifica provider" to listOf("Edit provider", "Modifier le fournisseur", "Anbieter bearbeiten", "Wysig verskaffer"),
    "Rimuovi provider" to listOf("Remove provider", "Supprimer le fournisseur", "Anbieter entfernen", "Verwyder verskaffer"),
    "Raggruppa qualità dello stesso canale" to listOf("Group quality variants of the same channel", "Regrouper les qualités d’une même chaîne", "Qualitätsvarianten eines Senders gruppieren", "Groepeer gehaltevariante van dieselfde kanaal"),
    "Qualità predefinita della diretta" to listOf("Default live quality", "Qualité par défaut du direct", "Standardqualität für Live-TV", "Verstekgehalte vir regstreekse TV"),
    "Attivo" to listOf("On", "Activé", "Ein", "Aan"),
    "Disattivo" to listOf("Off", "Désactivé", "Aus", "Af"),
    "Impossibile caricare gli episodi." to listOf("Unable to load episodes.", "Impossible de charger les épisodes.", "Folgen können nicht geladen werden.", "Kan nie episodes laai nie."),
    "Nessun episodio disponibile." to listOf("No episodes available.", "Aucun épisode disponible.", "Keine Folgen verfügbar.", "Geen episodes beskikbaar nie."),
    "Stagione" to listOf("Season", "Saison", "Staffel", "Seisoen"),
    "Episodio" to listOf("Episode", "Épisode", "Folge", "Episode"),
    "Cerca in" to listOf("Search in", "Rechercher dans", "Suchen in", "Soek in"),
    "Scuro" to listOf("Dark", "Sombre", "Dunkel", "Donker"),
    "Chiaro" to listOf("Light", "Clair", "Hell", "Lig"),
    "Sistema" to listOf("System", "Système", "System", "Stelsel"),
    "Blu" to listOf("Blue", "Bleu", "Blau", "Blou"),
    "Verde" to listOf("Green", "Vert", "Grün", "Groen"),
    "Giallo" to listOf("Yellow", "Jaune", "Gelb", "Geel"),
    "Rosa soft" to listOf("Soft pink", "Rose doux", "Zartrosa", "Sagte pienk"),
    "Piccolo" to listOf("Small", "Petit", "Klein", "Klein"),
    "Compatto" to listOf("Compact", "Compact", "Kompakt", "Kompak"),
    "Normale" to listOf("Normal", "Normal", "Normal", "Normaal"),
    "Grande" to listOf("Large", "Grand", "Groß", "Groot"),
    "Orizzontali sopra" to listOf("Horizontal at the top", "Horizontales en haut", "Horizontal oben", "Horisontaal bo"),
    "Verticali a destra" to listOf("Vertical on the right", "Verticales à droite", "Vertikal rechts", "Vertikaal regs"),
    "Verticali a sinistra" to listOf("Vertical on the left", "Verticales à gauche", "Vertikal links", "Vertikaal links"),
    "Solo manuale" to listOf("Manual only", "Manuel uniquement", "Nur manuell", "Slegs handmatig"),
    "Ogni ora" to listOf("Every hour", "Toutes les heures", "Stündlich", "Elke uur"),
    "Ogni 6 ore" to listOf("Every 6 hours", "Toutes les 6 heures", "Alle 6 Stunden", "Elke 6 uur"),
    "Ogni 12 ore" to listOf("Every 12 hours", "Toutes les 12 heures", "Alle 12 Stunden", "Elke 12 uur"),
    "Ogni 24 ore" to listOf("Every 24 hours", "Toutes les 24 heures", "Alle 24 Stunden", "Elke 24 uur"),
    "Inserisci l’indirizzo HTTP o HTTPS del provider." to listOf("Enter the provider’s HTTP or HTTPS address.", "Saisissez l’adresse HTTP ou HTTPS du fournisseur.", "Gib die HTTP- oder HTTPS-Adresse des Anbieters ein.", "Voer die verskaffer se HTTP- of HTTPS-adres in."),
    "Inserisci nome utente e password." to listOf("Enter your username and password.", "Saisissez votre nom d’utilisateur et votre mot de passe.", "Gib Benutzername und Passwort ein.", "Voer jou gebruikersnaam en wagwoord in."),
    "Impossibile rimuovere l’account salvato. Riprova." to listOf("Unable to remove the saved account. Try again.", "Impossible de supprimer le compte enregistré. Réessayez.", "Gespeichertes Konto kann nicht entfernt werden. Versuche es erneut.", "Kan nie die gestoorde rekening verwyder nie. Probeer weer."),
    "Impossibile salvare il nuovo provider su questo dispositivo." to listOf("Unable to save the new provider on this device.", "Impossible d’enregistrer le nouveau fournisseur sur cet appareil.", "Der neue Anbieter kann auf diesem Gerät nicht gespeichert werden.", "Kan nie die nuwe verskaffer op dié toestel stoor nie."),
    "Accesso rifiutato. Controlla lo stato dell’account e le credenziali." to listOf("Sign-in rejected. Check the account status and credentials.", "Connexion refusée. Vérifiez l’état du compte et les identifiants.", "Anmeldung abgelehnt. Prüfe Kontostatus und Zugangsdaten.", "Aanmelding geweier. Kontroleer die rekeningstatus en aanmeldbesonderhede."),
    "Impossibile caricare i canali. Controlla l’indirizzo del provider e la connessione." to listOf("Unable to load channels. Check the provider address and connection.", "Impossible de charger les chaînes. Vérifiez l’adresse du fournisseur et la connexion.", "Sender können nicht geladen werden. Prüfe Anbieteradresse und Verbindung.", "Kan nie kanale laai nie. Kontroleer die verskafferadres en verbinding."),
    "Lingua" to listOf("Language", "Langue", "Sprache", "Taal")
)
