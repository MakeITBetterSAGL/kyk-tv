package app.kyktv.player

import java.io.File
import java.io.FileOutputStream
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class StagedMedia(val file: File, val mimeType: String)

internal suspend fun downloadMediaToStage(
    client: OkHttpClient, url: HttpUrl, target: File, progress: (TransferProgress) -> Unit
): StagedMedia {
    val directory = requireNotNull(target.parentFile)
    check(directory.isDirectory || directory.mkdirs())
    val partial = File(directory, "${target.name}.part")
    val ready = File(directory, "${target.name}.ready")
    val metadata = File(directory, "${target.name}.range")
    val saved = if (metadata.isFile) metadata.readLines() else emptyList()
    val mime = saved.getOrNull(2) ?: "application/octet-stream"
    if (ready.isFile) return StagedMedia(ready, mime)
    val total = saved.firstOrNull()?.toLongOrNull() ?: -1L
    val validator = saved.getOrNull(1)?.takeIf { it.isNotEmpty() }
    val offset = partial.length().takeIf { it > 0 && (total < 0 || it < total) } ?: 0L
    val base = Request.Builder().url(url).header("Accept-Encoding", "identity").build()

    fun request(start: Long) = base.newBuilder().header("Range", "bytes=$start-").apply {
        if (start > 0 && validator != null) header("If-Range", validator)
    }.build()

    fun compatible(response: Response): Boolean {
        val returnedValidator = response.header("ETag")?.takeUnless { it.startsWith("W/") } ?: response.header("Last-Modified")
        val range = response.header("Content-Range")?.let(singleRange::matchEntire)
        return response.code == 206 && range?.groupValues?.get(1)?.toLongOrNull() == offset &&
            (total < 0 || range?.groupValues?.get(3)?.toLongOrNull() == total) &&
            (validator == null || returnedValidator == null || returnedValidator == validator)
    }

    var start = offset
    var transferRequest = request(start)
    var response = client.newCall(transferRequest).execute()
    if (start > 0 && !compatible(response) && (response.isSuccessful || response.code == 416)) {
        start = 0L
        if (response.code != 200) {
            response.close()
            transferRequest = request(0L)
            response = client.newCall(transferRequest).execute()
        } else {
            transferRequest = request(0L)
        }
    }
    response.use { first ->
        if (!first.isSuccessful) throw DownloadProblem("Il provider ha risposto con errore HTTP ${first.code}.")
        val body = requireNotNull(first.body)
        val type = body.contentType()
        if (type?.type == "text" || type?.subtype in listOf("json", "xml", "vnd.apple.mpegurl", "x-mpegurl", "dash+xml")) {
            throw DownloadProblem("Il provider non ha restituito un file video scaricabile.")
        }
        val fullSize = if (first.code == 206) {
            first.header("Content-Range")?.let(singleRange::matchEntire)?.groupValues?.get(3)?.toLongOrNull() ?: -1L
        } else body.contentLength()
        val currentValidator = first.header("ETag")?.takeUnless { it.startsWith("W/") }
            ?: first.header("Last-Modified") ?: validator.takeIf { start > 0 }
        val currentMime = type?.toString() ?: mime
        FileOutputStream(partial, start > 0).use { output ->
            metadata.writeText("$fullSize\n${currentValidator.orEmpty()}\n$currentMime")
            val meter = TransferMeter(start)
            progress(TransferProgress(start, fullSize))
            copyMediaResponse(client, transferRequest, first, { data, count ->
                output.write(data, 0, count)
            }, { bytes, size -> meter.sample(bytes, size)?.let(progress) }, start, if (start > 0) total else -1L)
        }
        check(partial.renameTo(ready))
        return StagedMedia(ready, currentMime)
    }
}
