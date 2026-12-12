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

internal enum class TransferPage { RECEIVE_PROVIDER, RECEIVE_SETTINGS, SEND }
internal val LocalTransfer = staticCompositionLocalOf<(TransferPage) -> Unit> { {} }

@Composable
internal fun PairingDialog(
    page: TransferPage, tv: Boolean, account: Account?, close: () -> Unit,
    apply: (PairingMode, JSONObject) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mode = if (page == TransferPage.RECEIVE_SETTINGS) PairingMode.SETTINGS else PairingMode.PROVIDER
    var code by remember { mutableStateOf<String?>(null) }
    var received by remember { mutableStateOf<JSONObject?>(null) }
    var address by remember { mutableStateOf<PairingAddress?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var server by remember { mutableStateOf(account?.server?.toString().orEmpty()) }
    var user by remember { mutableStateOf(account?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    fun useCode(value: String) {
        address = runCatching { PairingAddress.parse(value.trim()) }.getOrNull()
        message = if (address == null) "Codice QR non valido." else null
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents
        if (text != null) {
            useCode(text)
        }
    }
    DisposableEffect(page) {
        val receiver = if (page == TransferPage.SEND) null else runCatching {
            PairingReceiver(mode, { data ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { received = data }
            }).also {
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
                if (page == TransferPage.SEND) {
                    if (address == null) {
                        if (!tv) Action("Scansiona codice QR", tv, {
                            message = null
                            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))
                        })
                        if (tv) {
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
                    Text(if (received?.optBoolean("remove") == true) "Richiesta di rimozione del provider. Conferma per applicarla."
                        else "Dati ricevuti. Conferma per applicarli.")
                } else {
                    Text("Apri KYK TV sul telefono e scansiona il codice sulla stessa rete locale.")
                    code?.let { value ->
                        val bitmap = remember(value) { pairingQr(value) }
                        Image(bitmap.asImageBitmap(), contentDescription = "Codice QR", modifier = Modifier.size(240.dp))
                        if (mode == PairingMode.SETTINGS) {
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
                Action("Applica", tv, { apply(mode, data); close() })
            } else if (target != null && (target.mode == PairingMode.PROVIDER || account != null)) {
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
