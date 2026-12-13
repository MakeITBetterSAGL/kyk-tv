package app.kyktv.player

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal data class PinRequest(val create: Boolean, val confirm: () -> Unit)

internal class CategoryPin(context: Context, private val account: String) {
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val key = "$account/category_pin"
    val configured get() = preferences.contains(key)

    fun locked(section: CatalogSection): Set<String> =
        preferences.getStringSet("$account/locked/${section.name}", emptySet()).orEmpty().toSet()

    fun setLocked(section: CatalogSection, ids: Set<String>) {
        preferences.edit().putStringSet("$account/locked/${section.name}", ids).apply()
    }

    fun set(pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val encoder = Base64.getEncoder()
        preferences.edit().putString(key, encoder.encodeToString(salt) + ":" + encoder.encodeToString(hash(pin, salt))).apply()
    }

    fun matches(pin: String): Boolean {
        val saved = preferences.getString(key, null) ?: return false
        if (!valid(saved)) return false
        val (salt, expected) = saved.split(':').map { Base64.getDecoder().decode(it) }
        return MessageDigest.isEqual(hash(pin, salt), expected)
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 150_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        fun valid(value: String): Boolean = runCatching {
            val parts = value.split(':').map { Base64.getDecoder().decode(it) }
            parts.size == 2 && parts[0].size == 16 && parts[1].size == 32
        }.getOrDefault(false)
    }
}

@Composable
internal fun PinDialog(tv: Boolean, protection: CategoryPin, create: Boolean, close: () -> Unit, confirm: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (create) "Imposta PIN" else "Inserisci PIN") },
        text = {
            Column {
                PinField(pin, "PIN") { pin = it; error = false }
                if (create) PinField(repeat, "Conferma PIN") { repeat = it; error = false }
                if (error) Text(if (create) "I PIN non coincidono." else "PIN errato.")
            }
        },
        confirmButton = {
            Action("Conferma", tv, {
                val entered = pin
                val confirmed = repeat
                scope.launch {
                    busy = true
                    val accepted = withContext(Dispatchers.Default) {
                        if (create) (entered == confirmed).also { if (it) protection.set(entered) }
                        else protection.matches(entered)
                    }
                    busy = false
                    if (accepted) confirm() else error = true
                }
            }, enabled = pin.length in 4..8 && !busy)
        },
        dismissButton = { Action("Annulla", tv, close) }
    )
}

@Composable
private fun PinField(value: String, label: String, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter { digit -> digit in '0'..'9' }.take(8)) },
        label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}
