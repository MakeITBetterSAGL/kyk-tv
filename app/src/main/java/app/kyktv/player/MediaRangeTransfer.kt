package app.kyktv.player

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal val singleRange = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

internal suspend fun copyMediaResponse(
    client: OkHttpClient,
    request: Request,
    first: Response,
    write: (ByteArray, Int) -> Unit,
    progress: (Long, Long) -> Unit,
    initialOffset: Long = 0L,
    initialTotal: Long = -1L
) {
    val buffer = ByteArray(64 * 1024)
    var response = first
    var offset = initialOffset
    var expectedTotal = initialTotal
    val strongTag = first.header("ETag")?.takeUnless { it.startsWith("W/") }
    val validator = request.header("If-Range") ?: strongTag ?: first.header("Last-Modified")

    while (true) {
        response.use { part ->
            val body = requireNotNull(part.body)
            val length = body.contentLength()
            val expectedPart = when (part.code) {
                200 -> {
                    if (offset != 0L) throw DownloadProblem("Il provider ha interrotto il download a intervalli.")
                    expectedTotal = length
                    length
                }
                206 -> {
                    val range = part.header("Content-Range")?.let(singleRange::matchEntire)
                    val start = range?.groupValues?.get(1)?.toLongOrNull()
                    val end = range?.groupValues?.get(2)?.toLongOrNull()
                    val total = range?.groupValues?.get(3)?.toLongOrNull()
                    if (strongTag != null && part.header("ETag")?.let { it != strongTag } == true) {
                        throw DownloadProblem("Il file è cambiato durante il download.")
                    }
                    if (start != offset || end == null || total == null || end < offset || end >= total ||
                        (expectedTotal >= 0 && total != expectedTotal) ||
                        part.header("Content-Encoding")?.equals("identity", ignoreCase = true) == false ||
                        body.contentType()?.type == "multipart") {
                        throw DownloadProblem("Il provider ha restituito un intervallo di byte non valido.")
                    }
                    expectedTotal = total
                    (end - offset + 1).also {
                        if (length >= 0 && length != it) throw DownloadProblem("Il trasferimento è incompleto.")
                    }
                }
                else -> throw DownloadProblem("Il provider ha risposto con errore HTTP ${part.code}.")
            }
            var received = 0L
            val source = body.byteStream()
            while (true) {
                currentCoroutineContext().ensureActive()
                val size = source.read(buffer)
                if (size < 0) break
                received += size
                if (expectedPart >= 0 && received > expectedPart) throw DownloadProblem("Il provider ha inviato più dati del previsto.")
                write(buffer, size)
                progress(offset + received, expectedTotal)
            }
            if (received == 0L || (expectedPart >= 0 && received != expectedPart)) {
                throw DownloadProblem("Il trasferimento è incompleto.")
            }
            offset += received
        }
        if (expectedTotal < 0 || offset == expectedTotal) return
        currentCoroutineContext().ensureActive()
        val next = request.newBuilder().header("Range", "bytes=$offset-")
        validator?.let { next.header("If-Range", it) }
        response = client.newCall(next.build()).execute()
    }
}
