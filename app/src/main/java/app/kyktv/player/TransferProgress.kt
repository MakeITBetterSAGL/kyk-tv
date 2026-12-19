package app.kyktv.player

import androidx.compose.runtime.Composable
import java.util.Locale

internal data class TransferProgress(val bytes: Long = 0L, val total: Long = -1L, val bytesPerSecond: Double = 0.0) {
    val fraction: Float? get() = if (total > 0) (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
}

internal class TransferMeter(initialBytes: Long = 0L) {
    private var lastTime = System.nanoTime() / 1_000_000
    private var lastBytes = initialBytes

    fun sample(bytes: Long, total: Long): TransferProgress? {
        val now = System.nanoTime() / 1_000_000
        val elapsed = now - lastTime
        if (elapsed < 500L && (total <= 0 || bytes != total)) return null
        val rate = (bytes - lastBytes) * 1000.0 / elapsed.coerceAtLeast(1L)
        lastTime = now
        lastBytes = bytes
        return TransferProgress(bytes, total, rate)
    }
}

@Composable
internal fun transferLabel(progress: TransferProgress): String {
    val locale = Locale.forLanguageTag(LocalUiLanguage.current.tag)
    fun mb(bytes: Long) = String.format(locale, "%.1f", bytes / 1_000_000.0)
    val amount = if (progress.total > 0) "${mb(progress.bytes)} / ${mb(progress.total)} MB" else "${mb(progress.bytes)} MB"
    val speed = if (progress.bytesPerSecond >= 1_000_000.0) String.format(locale, "%.2f MB/s", progress.bytesPerSecond / 1_000_000.0)
        else String.format(locale, "%.0f kB/s", progress.bytesPerSecond / 1_000.0)
    return listOfNotNull(progress.fraction?.let { "${(100 * it).toInt()}%" }, amount, speed).joinToString(" · ")
}
