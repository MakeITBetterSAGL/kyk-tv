package app.kyktv.player

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class ReleaseAsset(val tag: String, val url: HttpUrl, val size: Long, val digest: String, val buildCode: Long)
internal class UpdateFailure(val description: String) : Exception()

internal object AppUpdate {
    private const val maxApkBytes = 150L * 1024 * 1024
    private val client = OkHttpClient.Builder().followSslRedirects(false).build()

    suspend fun download(context: Context, asset: ReleaseAsset, progress: (TransferProgress) -> Unit) = withContext(Dispatchers.IO) {
        if (asset.size !in 1..maxApkBytes) throw UpdateFailure("Dimensione dell’aggiornamento non valida.")
        val target = apkFile(context)
        val directory = requireNotNull(target.parentFile)
        check(directory.isDirectory || directory.mkdirs())
        val temp = File.createTempFile("download-", ".apk", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val request = Request.Builder().url(asset.url).build()
            client.newCall(request).execute().use { response ->
                if (response.code != 200) throw UpdateFailure("GitHub ha risposto con errore HTTP ${response.code}.")
                val body = requireNotNull(response.body)
                var bytes = 0L
                val meter = TransferMeter()
                temp.outputStream().use { output ->
                    val source = body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > asset.size) throw UpdateFailure("Dimensione dell’aggiornamento non valida.")
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        meter.sample(bytes, asset.size)?.let(progress)
                    }
                }
                if (bytes != asset.size) throw UpdateFailure("Download dell’aggiornamento incompleto.")
            }
            if (asset.digest.isNotEmpty() && !digest.digest().joinToString("") { "%02x".format(it) }.equals(asset.digest, true)) {
                throw UpdateFailure("La verifica di integrità dell’aggiornamento è fallita.")
            }
            currentCoroutineContext().ensureActive()
            verify(context, temp, asset.buildCode)
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
    }

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))

    fun install(context: Context) {
        val apk = apkFile(context)
        check(apk.isFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("KYK TV", uri)
        context.startActivity(intent)
    }

    private fun apkFile(context: Context) = File(context.cacheDir, "updates/kyk-tv-update.apk")

    @Suppress("DEPRECATION")
    private fun verify(context: Context, file: File, expectedBuild: Long) {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = manager.getPackageInfo(context.packageName, flags)
        val archive = manager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw UpdateFailure("Il file scaricato non è un APK Android valido.")
        if (archive.packageName != context.packageName) {
            throw UpdateFailure("Il pacchetto dell’aggiornamento non appartiene a KYK TV.")
        }
        var installedSigners = signers(installed)
        var archiveSigners = signers(archive)
        if (Build.VERSION.SDK_INT >= 28 && installedSigners.isEmpty()) {
            installedSigners = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                .signatures.orEmpty().toSet()
        }
        if (Build.VERSION.SDK_INT >= 28 && archiveSigners.isEmpty()) {
            archiveSigners = manager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
                ?.signatures.orEmpty().toSet()
        }
        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            throw UpdateFailure("Android non ha restituito i certificati necessari per verificare l’aggiornamento.")
        }
        if (archiveSigners != installedSigners) {
            throw UpdateFailure("La copia installata e l’aggiornamento usano certificati diversi.")
        }
        val archiveBuild = PackageInfoCompat.getLongVersionCode(archive)
        if (archiveBuild != expectedBuild) throw UpdateFailure("Il codice di build dell’APK non corrisponde alla release.")
        if (archiveBuild <= PackageInfoCompat.getLongVersionCode(installed)) {
            throw UpdateFailure("L’APK scaricato non è più recente della versione installata.")
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<android.content.pm.Signature> =
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners.orEmpty().toSet()
        else info.signatures.orEmpty().toSet()
}
