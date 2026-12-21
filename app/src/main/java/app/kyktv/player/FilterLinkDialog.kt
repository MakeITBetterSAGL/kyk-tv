package app.kyktv.player

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun FilterLinkDialog(tv: Boolean, account: Account, close: () -> Unit, apply: (JSONObject) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context, account) { LibraryPreferences(context, account) }
    val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    var code by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf("") }
    var peer by remember { mutableStateOf<PairingAddress?>(null) }
    var incoming by remember { mutableStateOf<JSONObject?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }

    fun link(value: String) {
        peer = runCatching { PairingAddress.parse(value.trim()) }.getOrNull()?.takeIf { it.mode == PairingMode.FILTERS_OFFER }
        if (peer != null) code = null
        message = if (peer == null) "Codice di collegamento non valido." else null
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(::link) }
    DisposableEffect(prefs, generation, peer) {
        val receiver = if (peer != null) null else runCatching {
            PairingReceiver(PairingMode.FILTERS_OFFER, { data ->
                Handler(Looper.getMainLooper()).post {
                    code = null
                    finished = true
                    if (data.length() == 0) message = "Filtri inviati. Conferma sull’altro dispositivo."
                    else incoming = data
                }
            }, offer = prefs.exportChannelFilters()).also {
                it.start(5_000, true)
                code = it.code
            }
        }.getOrElse {
            message = "Connessione di rete locale non disponibile."
            null
        }
        onDispose { receiver?.stop() }
    }
    LaunchedEffect(code) {
        if (code != null) {
            delay(120_000)
            code = null
            message = "Codice scaduto."
        }
    }

    fun transfer(send: Boolean) {
        val target = peer ?: return
        busy = true
        scope.launch {
            try {
                if (send) {
                    sendPairing(target, JSONObject().put("filters", prefs.exportChannelFilters()))
                    message = "Filtri inviati. Conferma sull’altro dispositivo."
                } else incoming = receiveSettings(target)
                finished = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Trasferimento non riuscito. Controlla la rete locale e il codice."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Collega dispositivi") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    incoming != null -> Text("La copia sostituirà le regole di Filtri canali e Nascondi testi dai canali su questo dispositivo.")
                    finished -> Unit
                    peer != null -> {
                        Text("Scegli quale dispositivo riceve entrambi gli elenchi.")
                        Action("Invia da qui all’altro dispositivo", tv, { transfer(true) }, enabled = !busy)
                        Action("Ricevi qui dall’altro dispositivo", tv, { transfer(false) }, enabled = !busy)
                        Action("Cambia collegamento", tv, { message = null; peer = null }, enabled = !busy)
                    }
                    else -> {
                        Text("Apri Collega dispositivi anche sull’altro dispositivo, sulla stessa rete locale.")
                        if (hasCamera) Action("Scansiona codice QR", tv, {
                            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))
                        })
                        code?.let { value ->
                            val bitmap = remember(value) { pairingQr(value) }
                            Image(bitmap.asImageBitmap(), "Codice QR", Modifier.size(200.dp))
                            androidx.compose.foundation.text.selection.SelectionContainer { Text(value) }
                        } ?: Action("Genera un nuovo codice", tv, { message = null; generation++ })
                        RemoteTextField(tv, manual, { manual = it.take(120) }, singleLine = true,
                            label = { Text("Codice dell’altro dispositivo") })
                        Action("Collega con codice", tv, { link(manual) }, enabled = manual.isNotBlank())
                    }
                }
                message?.let { Text(it) }
            }
        },
        confirmButton = {
            incoming?.let { data ->
                Action("Applica", tv, {
                    if (runCatching { apply(data) }.isSuccess) close()
                    else message = "Impossibile applicare i filtri ricevuti."
                })
            }
        },
        dismissButton = { Action("Chiudi", tv, close) }
    )
}
