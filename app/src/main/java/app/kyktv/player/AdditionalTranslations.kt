package app.kyktv.player

// Column order: ES, PT, AR, EL, JA, KO, ZH, DA, NB, FI, SV.
internal val localizedLabels = """
Impostazioni|Configuración|Definições|الإعدادات|Ρυθμίσεις|設定|설정|设置|Indstillinger|Innstillinger|Asetukset|Inställningar
Diretta|En directo|Em direto|البث المباشر|Ζωντανά|ライブ|실시간|直播|Direkte|Direkte|Suora TV|Direkt
Film|Películas|Filmes|الأفلام|Ταινίες|映画|영화|电影|Film|Filmer|Elokuvat|Filmer
Serie|Series|Séries|المسلسلات|Σειρές|シリーズ|시리즈|剧集|Serier|Serier|Sarjat|Serier
Preferiti|Favoritos|Favoritos|المفضلة|Αγαπημένα|お気に入り|즐겨찾기|收藏|Favoritter|Favoritter|Suosikit|Favoriter
Cerca|Buscar|Pesquisar|بحث|Αναζήτηση|検索|검색|搜索|Søg|Søk|Hae|Sök
Lingua|Idioma|Idioma|اللغة|Γλώσσα|言語|언어|语言|Sprog|Språk|Kieli|Språk
Visualizzazione|Pantalla|Ecrã|العرض|Εμφάνιση|表示|화면|显示|Visning|Visning|Näyttö|Visning
Posizione categorie|Posición de categorías|Posição das categorias|موضع الفئات|Θέση κατηγοριών|カテゴリの位置|카테고리 위치|分类位置|Kategoriernes placering|Kategorienes plassering|Luokkien sijainti|Kategoriernas placering
Gestione categorie|Gestionar categorías|Gerir categorias|إدارة الفئات|Διαχείριση κατηγοριών|カテゴリ管理|카테고리 관리|管理分类|Administrer kategorier|Administrer kategorier|Luokkien hallinta|Hantera kategorier
Attivazione cataloghi|Activar catálogos|Ativar catálogos|تفعيل الكتالوجات|Ενεργοποίηση καταλόγων|カタログの有効化|카탈로그 활성화|启用目录|Aktivér kataloger|Aktiver kataloger|Ota luettelot käyttöön|Aktivera kataloger
Aggiornamento cataloghi|Actualizar catálogos|Atualizar catálogos|تحديث الكتالوجات|Ενημέρωση καταλόγων|カタログ更新|카탈로그 업데이트|更新目录|Opdatér kataloger|Oppdater kataloger|Päivitä luettelot|Uppdatera kataloger
Gestione provider|Gestionar proveedor|Gerir fornecedor|إدارة المزوّد|Διαχείριση παρόχου|プロバイダー管理|제공업체 관리|管理服务商|Administrer udbyder|Administrer leverandør|Palveluntarjoajan hallinta|Hantera leverantör
Riproduzione|Reproducción|Reprodução|التشغيل|Αναπαραγωγή|再生|재생|播放|Afspilning|Avspilling|Toisto|Uppspelning
Guida TV|Guía de TV|Guia TV|دليل التلفزيون|Οδηγός TV|番組表|TV 편성표|电视节目指南|TV-guide|TV-guide|TV-opas|TV-guide
Guida TV (EPG)|Guía de TV (EPG)|Guia TV (EPG)|دليل التلفزيون (EPG)|Οδηγός TV (EPG)|番組表 (EPG)|TV 편성표 (EPG)|电视节目指南 (EPG)|TV-guide (EPG)|TV-guide (EPG)|TV-opas (EPG)|TV-guide (EPG)
Filtri per nascondere i canali|Filtros para ocultar canales|Filtros para ocultar canais|مرشحات إخفاء القنوات|Φίλτρα απόκρυψης καναλιών|チャンネル非表示フィルター|채널 숨기기 필터|频道隐藏筛选器|Filtre til at skjule kanaler|Filtre for å skjule kanaler|Kanavien piilotussuodattimet|Filter för att dölja kanaler
Informazioni|Acerca de|Sobre|حول التطبيق|Σχετικά|アプリ情報|앱 정보|关于|Om|Om|Tietoja|Om
Tema|Tema|Tema|المظهر|Θέμα|テーマ|테마|主题|Tema|Tema|Teema|Tema
Colore del tema|Color del tema|Cor do tema|لون المظهر|Χρώμα θέματος|テーマの色|테마 색상|主题颜色|Temafarve|Temafarge|Teeman väri|Temafärg
Indietro|Atrás|Voltar|رجوع|Πίσω|戻る|뒤로|返回|Tilbage|Tilbake|Takaisin|Tillbaka
Chiudi|Cerrar|Fechar|إغلاق|Κλείσιμο|閉じる|닫기|关闭|Luk|Lukk|Sulje|Stäng
Annulla|Cancelar|Cancelar|إلغاء|Ακύρωση|キャンセル|취소|取消|Annuller|Avbryt|Peruuta|Avbryt
Conferma|Confirmar|Confirmar|تأكيد|Επιβεβαίωση|確認|확인|确认|Bekræft|Bekreft|Vahvista|Bekräfta
Riproduci|Reproducir|Reproduzir|تشغيل|Αναπαραγωγή|再生|재생|播放|Afspil|Spill av|Toista|Spela upp
Riprova|Reintentar|Tentar novamente|إعادة المحاولة|Δοκιμάστε ξανά|再試行|다시 시도|重试|Prøv igen|Prøv igjen|Yritä uudelleen|Försök igen
Mostra sottotitoli|Mostrar subtítulos|Mostrar legendas|إظهار الترجمة|Εμφάνιση υποτίτλων|字幕を表示|자막 표시|显示字幕|Vis undertekster|Vis undertekster|Näytä tekstitys|Visa undertexter
Sottotitoli|Subtítulos|Legendas|الترجمة|Υπότιτλοι|字幕|자막|字幕|Undertekster|Undertekster|Tekstitys|Undertexter
Disattiva|Desactivar|Desativar|إيقاف|Απενεργοποίηση|オフ|끄기|关闭|Slå fra|Slå av|Poista käytöstä|Stäng av
Automatica|Automático|Automático|تلقائي|Αυτόματα|自動|자동|自动|Automatisk|Automatisk|Automaattinen|Automatisk
Risoluzione|Resolución|Resolução|الدقة|Ανάλυση|解像度|해상도|分辨率|Opløsning|Oppløsning|Tarkkuus|Upplösning
Avvio|Inicio|Arranque|بدء التشغيل|Εκκίνηση|起動|시작|启动|Opstart|Oppstart|Käynnistys|Start
Blocco categorie|Bloqueo de categorías|Bloqueio de categorias|قفل الفئات|Κλείδωμα κατηγοριών|カテゴリロック|카테고리 잠금|分类锁定|Lås kategorier|Lås kategorier|Luokkien lukitus|Lås kategorier
Imposta PIN|Configurar PIN|Definir PIN|تعيين رمز PIN|Ορισμός PIN|PINを設定|PIN 설정|设置 PIN|Angiv PIN|Angi PIN|Aseta PIN|Ange PIN
Inserisci PIN|Introduce el PIN|Introduza o PIN|أدخل رمز PIN|Εισαγωγή PIN|PINを入力|PIN 입력|输入 PIN|Indtast PIN|Skriv inn PIN|Anna PIN|Ange PIN
Cambia PIN|Cambiar PIN|Alterar PIN|تغيير رمز PIN|Αλλαγή PIN|PINを変更|PIN 변경|更改 PIN|Skift PIN|Endre PIN|Vaihda PIN|Ändra PIN
Download|Descargas|Transferências|التنزيلات|Λήψεις|ダウンロード|다운로드|下载|Downloads|Nedlastinger|Lataukset|Nedladdningar
Scarica|Descargar|Transferir|تنزيل|Λήψη|ダウンロード|다운로드|下载|Download|Last ned|Lataa|Ladda ner
Scarica film|Descargar película|Transferir filme|تنزيل الفيلم|Λήψη ταινίας|映画をダウンロード|영화 다운로드|下载电影|Download film|Last ned film|Lataa elokuva|Ladda ner film
Scarica episodio|Descargar episodio|Transferir episódio|تنزيل الحلقة|Λήψη επεισοδίου|エピソードをダウンロード|에피소드 다운로드|下载单集|Download episode|Last ned episode|Lataa jakso|Ladda ner avsnitt
Scarica stagione|Descargar temporada|Transferir temporada|تنزيل الموسم|Λήψη σεζόν|シーズンをダウンロード|시즌 다운로드|下载整季|Download sæson|Last ned sesong|Lataa kausi|Ladda ner säsong
Scegli cartella|Elegir carpeta|Escolher pasta|اختيار مجلد|Επιλογή φακέλου|フォルダを選択|폴더 선택|选择文件夹|Vælg mappe|Velg mappe|Valitse kansio|Välj mapp
Modifica filtro|Editar filtro|Editar filtro|تعديل المرشح|Επεξεργασία φίλτρου|フィルターを編集|필터 수정|编辑筛选器|Rediger filter|Rediger filter|Muokkaa suodatinta|Redigera filter
Salva filtro|Guardar filtro|Guardar filtro|حفظ المرشح|Αποθήκευση φίλτρου|フィルターを保存|필터 저장|保存筛选器|Gem filter|Lagre filter|Tallenna suodatin|Spara filter
Scansiona codice QR|Escanear código QR|Ler código QR|مسح رمز QR|Σάρωση κωδικού QR|QRコードをスキャン|QR 코드 스캔|扫描二维码|Scan QR-kode|Skann QR-kode|Skannaa QR-koodi|Skanna QR-kod
Accedi|Iniciar sesión|Iniciar sessão|تسجيل الدخول|Σύνδεση|ログイン|로그인|登录|Log ind|Logg inn|Kirjaudu|Logga in
Accedi al tuo account Xtream|Inicia sesión en tu cuenta Xtream|Inicie sessão na sua conta Xtream|سجّل الدخول إلى حساب Xtream|Συνδεθείτε στον λογαριασμό Xtream|Xtreamアカウントにログイン|Xtream 계정에 로그인|登录 Xtream 账户|Log ind på din Xtream-konto|Logg inn på Xtream-kontoen din|Kirjaudu Xtream-tilillesi|Logga in på ditt Xtream-konto
Nome utente|Nombre de usuario|Nome de utilizador|اسم المستخدم|Όνομα χρήστη|ユーザー名|사용자 이름|用户名|Brugernavn|Brukernavn|Käyttäjänimi|Användarnamn
Password|Contraseña|Palavra-passe|كلمة المرور|Κωδικός πρόσβασης|パスワード|비밀번호|密码|Adgangskode|Passord|Salasana|Lösenord
Indirizzo del provider|Dirección del proveedor|Endereço do fornecedor|عنوان المزوّد|Διεύθυνση παρόχου|プロバイダーのアドレス|제공업체 주소|服务商地址|Udbyderens adresse|Leverandøradresse|Palveluntarjoajan osoite|Leverantörens adress
Scansiona QR delle impostazioni|Escanear QR de configuración|Ler QR das definições|مسح رمز QR للإعدادات|Σάρωση QR ρυθμίσεων|設定のQRコードをスキャン|설정 QR 코드 스캔|扫描设置二维码|Scan QR-kode til indstillinger|Skann QR-kode for innstillinger|Skannaa asetusten QR-koodi|Skanna QR-kod för inställningar
Mostra QR delle impostazioni|Mostrar QR de configuración|Mostrar QR das definições|عرض رمز QR للإعدادات|Εμφάνιση QR ρυθμίσεων|設定のQRコードを表示|설정 QR 코드 표시|显示设置二维码|Vis QR-kode til indstillinger|Vis QR-kode for innstillinger|Näytä asetusten QR-koodi|Visa QR-kod för inställningar
Ricevi impostazioni via QR|Recibir configuración por QR|Receber definições por QR|استلام الإعدادات برمز QR|Λήψη ρυθμίσεων μέσω QR|QRコードで設定を受信|QR로 설정 받기|通过二维码接收设置|Modtag indstillinger via QR|Motta innstillinger via QR|Vastaanota asetukset QR-koodilla|Ta emot inställningar via QR
Collega dispositivi|Vincular dispositivos|Ligar dispositivos|ربط الأجهزة|Σύνδεση συσκευών|デバイスを接続|기기 연결|连接设备|Forbind enheder|Koble til enheter|Yhdistä laitteet|Anslut enheter
Codice di collegamento|Código de vinculación|Código de emparelhamento|رمز الربط|Κωδικός σύνδεσης|接続コード|연결 코드|连接码|Parringskode|Paringskode|Yhdistämiskoodi|Parkopplingskod
Applica|Aplicar|Aplicar|تطبيق|Εφαρμογή|適用|적용|应用|Anvend|Bruk|Käytä|Verkställ
Episodi|Episodios|Episódios|الحلقات|Επεισόδια|エピソード|에피소드|单集|Episoder|Episoder|Jaksot|Avsnitt
Stagione|Temporada|Temporada|الموسم|Σεζόν|シーズン|시즌|季|Sæson|Sesong|Kausi|Säsong
Episodio|Episodio|Episódio|الحلقة|Επεισόδιο|エピソード|에피소드|集|Episode|Episode|Jakso|Avsnitt
Tutte|Todas|Todas|الكل|Όλα|すべて|모두|全部|Alle|Alle|Kaikki|Alla
Scuro|Oscuro|Escuro|داكن|Σκούρο|ダーク|어둡게|深色|Mørk|Mørk|Tumma|Mörkt
Chiaro|Claro|Claro|فاتح|Φωτεινό|ライト|밝게|浅色|Lys|Lys|Vaalea|Ljust
Sistema|Sistema|Sistema|النظام|Σύστημα|システム|시스템|跟随系统|System|System|Järjestelmä|System
Cartella dei download|Carpeta de descargas|Pasta de transferências|مجلد التنزيلات|Φάκελος λήψεων|ダウンロード先|다운로드 폴더|下载文件夹|Downloadmappe|Nedlastingsmappe|Latauskansio|Nedladdningsmapp
Download in corso…|Descargando…|A transferir…|جارٍ التنزيل…|Λήψη σε εξέλιξη…|ダウンロード中…|다운로드 중…|正在下载…|Downloader…|Laster ned…|Ladataan…|Laddar ner…
Aggiungi filtro|Añadir filtro|Adicionar filtro|إضافة مرشح|Προσθήκη φίλτρου|フィルターを追加|필터 추가|添加筛选器|Tilføj filter|Legg til filter|Lisää suodatin|Lägg till filter
Rimuovi filtro|Eliminar filtro|Remover filtro|إزالة المرشح|Κατάργηση φίλτρου|フィルターを削除|필터 삭제|移除筛选器|Fjern filter|Fjern filter|Poista suodatin|Ta bort filter
Impossibile riprodurre questo canale.|No se puede reproducir este canal.|Não foi possível reproduzir este canal.|تعذّر تشغيل هذه القناة.|Δεν είναι δυνατή η αναπαραγωγή αυτού του καναλιού.|このチャンネルを再生できません。|이 채널을 재생할 수 없습니다.|无法播放此频道。|Kanalen kan ikke afspilles.|Kanalen kan ikke spilles av.|Kanavaa ei voi toistaa.|Kanalen kan inte spelas upp.
""".trim().lineSequence().associate { row ->
    val columns = row.split('|')
    columns.first() to columns.drop(1)
}

internal val newEnglishLabels = """
Avvio|Startup
Apri KYK TV all’avvio|Open KYK TV at startup
Se Android impedisce l’apertura automatica, KYK TV può mostrare una notifica.|If Android blocks automatic opening, KYK TV can show a notification.
Blocco categorie|Category lock
Imposta PIN|Set PIN
Inserisci PIN|Enter PIN
Cambia PIN|Change PIN
Conferma PIN|Confirm PIN
PIN errato.|Incorrect PIN.
I PIN non coincidono.|The PINs do not match.
Sottotitoli|Subtitles
Mostra sottotitoli|Show subtitles
Disattiva|Off
Download|Downloads
Scarica|Download
Scarica film|Download movie
Scarica episodio|Download episode
Scarica stagione|Download season
Download in corso…|Downloading…
Cartella dei download|Download folder
Cartella interna di KYK TV|KYK TV folder
Scegli cartella|Choose folder
Usa cartella predefinita|Use default folder
Impossibile accedere alla cartella selezionata.|Cannot access the selected folder.
Alcuni download non sono riusciti.|Some downloads failed.
Annulla download|Cancel download
Modifica filtro|Edit filter
Salva filtro|Save filter
Conferma|Confirm
Mostra QR delle impostazioni|Show settings QR code
Scansiona QR delle impostazioni|Scan settings QR code
Ricezione non riuscita. Verifica la rete locale e riapri il codice.|Transfer failed. Check the local network and reopen the code.
Impossibile riprodurre questo canale.|Unable to play this channel.
""".trim().lineSequence().associate { row -> row.substringBefore('|') to row.substringAfter('|') }
