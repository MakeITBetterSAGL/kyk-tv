package app.kyktv.player

import com.google.gson.annotations.SerializedName
import java.nio.ByteBuffer
import java.util.Base64

internal data class EpgResponse(@SerializedName("epg_listings") val listings: List<EpgEntry?>?)

internal data class EpgEntry(
    val title: String?,
    val description: String?,
    val start: String?,
    val end: String?,
    @SerializedName("start_timestamp") val startTimestamp: String?,
    @SerializedName(value = "stop_timestamp", alternate = ["end_timestamp"]) val endTimestamp: String?
) {
    fun program(): Program? {
        val name = decodeEpg(title)
        if (name.isBlank()) return null
        return Program(name, decodeEpg(description), start.orEmpty(), end.orEmpty(),
            epochSeconds(startTimestamp), epochSeconds(endTimestamp))
    }
}

internal data class Program(
    val title: String, val description: String, val start: String, val end: String,
    val startSeconds: Long?, val endSeconds: Long?
)

private fun epochSeconds(value: String?): Long? = value?.toLongOrNull()?.let {
    if (it >= 100_000_000_000L) it / 1000 else it
}?.takeIf { it in 1..253_402_300_799L }

private fun decodeEpg(value: String?): String {
    val text = value?.trim().orEmpty()
    if (text.isEmpty()) return text
    return runCatching {
        val bytes = Base64.getDecoder().decode(text.replace("\n", "").replace("\r", ""))
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            .takeIf { decoded -> decoded.isNotBlank() && decoded.none { it.isISOControl() && !it.isWhitespace() } }
    }.getOrNull() ?: text
}
