package app.kyktv.player

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal enum class PairingMode { PROVIDER, SETTINGS, SETTINGS_OFFER, FILTERS_OFFER }

internal class PairingAddress(val mode: PairingMode, val host: String, val port: Int, private val key: ByteArray) {
    fun encode(): String = "KYK1:${mode.name}:$host:$port:${codec.encodeToString(key)}"

    fun encrypt(text: String): ByteArray {
        val nonce = ByteArray(12).also(random::nextBytes)
        return nonce + cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(text.toByteArray(Charsets.UTF_8))
    }

    fun decrypt(bytes: ByteArray): JSONObject {
        require(bytes.size >= 28)
        val nonce = bytes.copyOfRange(0, 12)
        return JSONObject(cipher(Cipher.DECRYPT_MODE, nonce).doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8))
    }

    private fun cipher(operation: Int, nonce: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(operation, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(mode.name.toByteArray(Charsets.UTF_8))
    }

    companion object {
        private val codec = Base64.getUrlEncoder().withoutPadding()
        private val random = SecureRandom()

        fun create(mode: PairingMode, host: String, port: Int) =
            PairingAddress(mode, host, port, ByteArray(32).also(random::nextBytes))

        fun parse(text: String): PairingAddress {
            val parts = text.split(':')
            require(parts.size == 5 && parts[0] == "KYK1")
            val octets = parts[2].split('.').map { it.toIntOrNull() ?: -1 }
            require(octets.size == 4 && octets.all { it in 0..255 } &&
                (octets[0] == 10 || (octets[0] == 192 && octets[1] == 168) ||
                    (octets[0] == 172 && octets[1] in 16..31)))
            val port = parts[3].toInt()
            val key = Base64.getUrlDecoder().decode(parts[4])
            require(port in 1024..65535 && key.size == 32)
            return PairingAddress(PairingMode.valueOf(parts[1]), octets.joinToString("."), port, key)
        }
    }
}

internal class PairingReceiver(
    mode: PairingMode, private val receive: (JSONObject) -> Unit,
    private val host: String = localAddress(), private val offer: JSONObject? = null
) : NanoHTTPD(host, 0) {
    private val used = AtomicBoolean()
    private val expires = android.os.SystemClock.elapsedRealtime() + 120_000
    private val pairing by lazy { PairingAddress.create(mode, host, listeningPort) }
    val code: String get() = pairing.encode()

    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.POST || session.uri != "/pair" ||
            android.os.SystemClock.elapsedRealtime() >= expires || used.get()) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "")
        }
        return try {
            val length = session.headers["content-length"]?.toIntOrNull() ?: 0
            require(length in 28..262_144)
            val bytes = ByteArray(length)
            java.io.DataInputStream(session.inputStream).readFully(bytes)
            val data = pairing.decrypt(bytes)
            val pushedFilters = if (pairing.mode == PairingMode.FILTERS_OFFER) data.optJSONObject("filters") else null
            if (offer == null || pushedFilters != null) {
                require(used.compareAndSet(false, true))
                receive(pushedFilters ?: data)
                newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "")
            } else {
                require(data.optBoolean("receive"))
                val encrypted = pairing.encrypt(offer.toString())
                require(encrypted.size <= 262_144 && used.compareAndSet(false, true))
                receive(JSONObject())
                newFixedLengthResponse(Response.Status.OK, "application/octet-stream", encrypted.inputStream(), encrypted.size.toLong())
            }
        } catch (_: Exception) {
            newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "")
        }
    }
}

private fun localAddress(): String = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && !it.isLoopback }
    .flatMap { it.inetAddresses.toList() }
    .filterIsInstance<Inet4Address>().first { it.isSiteLocalAddress }.hostAddress.orEmpty()

internal suspend fun sendPairing(address: PairingAddress, payload: JSONObject) = withContext(Dispatchers.IO) {
    val bytes = address.encrypt(payload.toString())
    require(bytes.size <= 262_144)
    val request = Request.Builder().url("http://${address.host}:${address.port}/pair")
        .post(bytes.toRequestBody("application/octet-stream".toMediaType())).build()
    OkHttpClient.Builder().followRedirects(false).callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .build().newCall(request).execute().use { check(it.isSuccessful) }
}

internal suspend fun receiveSettings(address: PairingAddress): JSONObject = withContext(Dispatchers.IO) {
    require(address.mode in listOf(PairingMode.SETTINGS_OFFER, PairingMode.FILTERS_OFFER))
    val challenge = address.encrypt(JSONObject().put("receive", true).toString())
    val request = Request.Builder().url("http://${address.host}:${address.port}/pair")
        .post(challenge.toRequestBody("application/octet-stream".toMediaType())).build()
    OkHttpClient.Builder().followRedirects(false).callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .build().newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val body = requireNotNull(response.body)
            require(body.contentLength() in 28..262_144)
            address.decrypt(body.bytes())
        }
}

internal fun providerPayload(server: String, username: String, password: String): JSONObject {
    Account.create(server, username, password)
    return JSONObject().put("server", server).put("username", username).put("password", password)
}

internal fun exportSettings(context: Context, account: Account): JSONObject {
    val prefix = LibraryPreferences(context, account).accountKey + "/"
    return providerPayload(account.server.toString(), account.username, account.password)
        .put("appearance", preferencesJson(context, "appearance", ""))
        .put("library", preferencesJson(context, "library", prefix))
}

private fun preferencesJson(context: Context, name: String, prefix: String): JSONObject =
    JSONObject().apply {
        context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
            if (key.startsWith(prefix) && !(name == "appearance" && key == "beta_updates")) put(key.removePrefix(prefix), if (value is Set<*>) JSONArray(value) else value)
        }
    }

internal fun importSettings(context: Context, account: Account, payload: JSONObject) {
    val prefix = LibraryPreferences(context, account).accountKey + "/"
    val appearance = setOf("theme", "color", "size", "text_size", "language", "font")
    val libraryStrings = setOf("layout", "refresh", "quality", "category_pin", "live_category_order", "live_buffer_profile")
    val librarySets = CatalogSection.entries.map { it.name }.toSet() + setOf("channel_filters", "channel_text_filters", "disabled_channel_filters", "known_live_categories") + CatalogSection.entries.map { "locked/${it.name}" }
    val columnKeys = CatalogSection.entries.map { "columns/${it.name}" }.toSet()
    val libraryFlags = CatalogSection.entries.map { "${it.name}/enabled" }.toSet() +
        setOf("channel_numbers", "channel_logos", "epg_enabled", "group_channels", "subtitles", "thin_buttons")
    for ((name, base) in listOf("appearance" to "", "library" to prefix)) {
        val values = payload.optJSONObject(name) ?: continue
        val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
        val keys = if (name == "appearance") appearance + "launch_on_boot" else libraryStrings + librarySets + libraryFlags + columnKeys + "epg_limit"
        keys.forEach { editor.remove(base + it) }
        for (key in values.keys()) {
            val target = base + key
            val option = values.get(key)
            when {
                name == "appearance" && key in appearance && option is String -> editor.putString(target, option)
                name == "appearance" && key == "launch_on_boot" && option is Boolean -> editor.putBoolean(target, option)
                name != "library" -> Unit
                key in libraryStrings && option is String && (key != "category_pin" || CategoryPin.valid(option)) -> editor.putString(target, option)
                key in libraryFlags && option is Boolean -> editor.putBoolean(target, option)
                key in columnKeys && option is Int && option in 1..6 -> editor.putInt(target, option)
                key == "epg_limit" && option is Int && option in listOf(4, 8, 16) -> editor.putInt(target, option)
                key in librarySets && option is JSONArray ->
                    editor.putStringSet(target, List(option.length()) { option.optString(it) }.toSet())
            }
        }
        check(editor.commit())
    }
}
