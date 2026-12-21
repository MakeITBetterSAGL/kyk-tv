package app.kyktv.player

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal enum class TransferPage { RECEIVE_PROVIDER, RECEIVE_SETTINGS, SEND, OFFER_SETTINGS, SCAN_SETTINGS, OFFER_FILTERS, SCAN_FILTERS }
internal val LocalTransfer = staticCompositionLocalOf<(TransferPage) -> Unit> { {} }

@Composable
internal fun PairingDialog(
    page: TransferPage, tv: Boolean, account: Account?, close: () -> Unit,
    apply: (PairingMode, JSONObject) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasCamera = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
    val mode = if (page == TransferPage.RECEIVE_SETTINGS) PairingMode.SETTINGS else PairingMode.PROVIDER
    var code by remember { mutableStateOf<String?>(null) }
    var received by remember { mutableStateOf<JSONObject?>(null) }
    var address by remember { mutableStateOf<PairingAddress?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var server by remember { mutableStateOf(account?.server?.toString().orEmpty()) }
    var user by remember { mutableStateOf(account?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val filterTransfer = page == TransferPage.OFFER_FILTERS || page == TransferPage.SCAN_FILTERS
    val offerMode = if (filterTransfer) PairingMode.FILTERS_OFFER else PairingMode.SETTINGS_OFFER
    val scanningSettings = page == TransferPage.SCAN_SETTINGS || page == TransferPage.SCAN_FILTERS
    val offering = page == TransferPage.OFFER_SETTINGS || page == TransferPage.OFFER_FILTERS
    var manualCode by remember { mutableStateOf("") }
    fun useCode(value: String) {
        address = runCatching { PairingAddress.parse(value.trim()) }.getOrNull()
        val target = address
        message = if (target == null || (if (scanningSettings) target.mode != offerMode else target.mode !in listOf(PairingMode.PROVIDER, PairingMode.SETTINGS))) {
            address = null
            "Codice QR non valido."
        } else null
        if (scanningSettings && target != null && address != null) {
            sending = true
            scope.launch {
                try {
                    received = receiveSettings(target)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "Ricezione non riuscita. Verifica la rete locale e riapri il codice."
                } finally {
                    sending = false
                    address = null
                }
            }
        }
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents
        if (text != null) {
            useCode(text)
        }
    }
    DisposableEffect(page) {
        val receiver = if (page == TransferPage.SEND || scanningSettings) null else runCatching {
            val payload = when (page) {
                TransferPage.OFFER_FILTERS -> LibraryPreferences(context, requireNotNull(account)).exportChannelFilters()
                TransferPage.OFFER_SETTINGS -> exportSettings(context, requireNotNull(account))
                else -> null
            }
            PairingReceiver(if (offering) offerMode else mode, { data ->
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (offering) {
                        code = null
                        message = "Dati inviati. Conferma sul dispositivo ricevente."
                    } else received = data
                }
            }, offer = payload).also {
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
            kotlinx.coroutines.delay(120_000)
            code = null
            if (received == null) message = "Codice scaduto. Riapri questa schermata."
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Collega dispositivi") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (scanningSettings && received == null) {
                    if (hasCamera) Action("Scansiona codice QR", tv, {
                        message = null
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))
                    }, enabled = !sending)
                    OutlinedTextField(manualCode, { manualCode = it.take(120) }, label = { Text("Codice di collegamento") },
                        singleLine = true)
                    Action("Collega", tv, { useCode(manualCode) }, enabled = manualCode.isNotBlank() && !sending)
                } else if (page == TransferPage.SEND) {
                    if (address == null) {
                        if (hasCamera) Action("Scansiona codice QR", tv, {
                            message = null
                            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))
                        })
                        if (!hasCamera || tv) {
                            OutlinedTextField(manualCode, { manualCode = it.take(120) }, label = { Text("Codice di collegamento") },
                                singleLine = true)
                            Action("Collega", tv, { useCode(manualCode) }, enabled = manualCode.isNotBlank())
                        }
                    } else if (address?.mode == PairingMode.PROVIDER) {
                        OutlinedTextField(server, { server = it }, label = { Text("Indirizzo del provider") }, singleLine = true)
                        OutlinedTextField(user, { user = it }, label = { Text("Nome utente") }, singleLine = true)
                        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation())
                    } else {
                        Text(if (account == null) "Accedi sul telefono per inviare le impostazioni."
                            else "Invia il provider attivo e le impostazioni a questo dispositivo.")
                    }
                } else if (received != null) {
                    Text(if (filterTransfer) "La copia sostituirà entrambi gli elenchi dei filtri su questo dispositivo."
                        else if (received?.optBoolean("remove") == true) "Richiesta di rimozione del provider. Conferma per applicarla."
                        else if (received?.optString("server")?.startsWith("http://", ignoreCase = true) == true)
                            "Il provider usa HTTP. Le credenziali possono transitare senza cifratura verso il provider. Conferma solo se ti fidi della rete."
                        else "Dati ricevuti. Conferma per applicarli.")
                } else {
                    Text(if (filterTransfer) "Sull’altro dispositivo, sulla stessa rete locale, scegli Ricevi filtri. Scansiona il QR oppure digita il codice di collegamento."
                        else if (offering) "Scansiona il codice dal nuovo dispositivo sulla stessa rete locale. Il trasferimento include le credenziali del provider."
                        else "Apri KYK TV sul telefono e scansiona il codice sulla stessa rete locale.")
                    code?.let { value ->
                        val bitmap = remember(value) { pairingQr(value) }
                        Image(bitmap.asImageBitmap(), contentDescription = "Codice QR", modifier = Modifier.size(240.dp))
                        if (mode == PairingMode.SETTINGS || offering) {
                            Text("Codice di collegamento")
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(value)
                            }
                        }
                    }
                }
                message?.let { Text(it) }
            }
        },
        confirmButton = {
            val target = address
            val data = received
            if (data != null) {
                Action("Applica", tv, {
                    val receivedMode = if (filterTransfer) PairingMode.FILTERS_OFFER
                        else if (scanningSettings) PairingMode.SETTINGS else mode
                    if (runCatching { apply(receivedMode, data) }.isSuccess) close()
                    else message = "Impossibile applicare i dati ricevuti."
                })
            } else if (!scanningSettings && target != null && (target.mode == PairingMode.PROVIDER || account != null)) {
                Action("Invia", tv, {
                    scope.launch {
                        sending = true
                        try {
                            val payload = if (target.mode == PairingMode.SETTINGS) exportSettings(context, requireNotNull(account))
                                else providerPayload(server, user, password)
                            sendPairing(target, payload)
                            address = null
                            password = ""
                            message = "Dati inviati. Conferma sul dispositivo ricevente."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            message = "Invio non riuscito. Verifica i dati e la rete locale."
                        } finally {
                            sending = false
                        }
                    }
                }, enabled = !sending)
            }
        },
        dismissButton = {
            val target = address
            if (target?.mode == PairingMode.PROVIDER && !sending) {
                Action("Rimuovi provider", tv, {
                    scope.launch {
                        sending = true
                        try {
                            sendPairing(target, JSONObject().put("remove", true))
                            address = null
                            message = "Richiesta inviata. Conferma sul dispositivo ricevente."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            message = "Invio non riuscito. Verifica i dati e la rete locale."
                        } finally {
                            sending = false
                        }
                    }
                })
            } else Action("Chiudi", tv, close)
        }
    )
}

private fun pairingQr(value: String): Bitmap {
    val size = 360
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { index ->
        if (matrix[index % size, index / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
