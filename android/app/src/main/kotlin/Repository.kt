package com.bible.app

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.decodeFromStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

enum class Phase { Queued, Downloading, Verifying, Installing, Done, Failed }

data class DownloadState(val phase: Phase, val progress: Float = -1f, val error: String? = null)

class CorruptPackageException(message: String) : IOException(message)
class NoSpaceException(val neededBytes: Long) : IOException("Not enough space")

class Repository(private val context: Context) {
    val prefs = Prefs(context)
    val content = ContentDb(context)
    val study = StudyDb(context)
    val api = Api()


    @OptIn(ExperimentalSerializationApi::class)
    suspend fun installBundledEditions() = withContext(Dispatchers.IO) {
        if (context.assets.list("bundled").isNullOrEmpty()) return@withContext
        val items = context.assets.open("bundled/catalog.json").use {
            AppJson.decodeFromStream<List<CatalogItem>>(it)
        }
        val paused = prefs.load().pausedAutomaticEditions
        for (item in items) {
            val installed = content.edition(item.id)
            if (item.id in paused || (installed != null && installed.version > item.version)) continue
            if (installed != null && installed.version == item.version && installed.checksum.equals(item.checksum, true)) continue
            val bytes = context.assets.open("bundled/${item.id}.bin").use { it.readBytes() }
            val checksum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (!checksum.equals(item.checksum, true)) throw CorruptPackageException("Invalid bundled checksum")
            val pkg = GZIPInputStream(bytes.inputStream()).use { AppJson.decodeFromStream<BiblePackage>(it) }
            if (pkg.translationId != item.id || pkg.version != item.version)
                throw CorruptPackageException("Invalid bundled edition")
            ensureSpace(bytes.size.toLong())
            content.install(pkg, item, checksum, bytes.size.toLong())
        }
    }

    /**
     * Instala o actualiza una edición. Primero intenta el delta; si el servidor pide la descarga completa
     * o el delta no cuadra, baja el paquete entero. Nada se escribe en la base hasta verificar el SHA-256,
     * así un corte, un archivo dañado o la falta de espacio dejan intacta la última edición válida.
     */
    suspend fun installOrUpdate(item: CatalogItem, report: (DownloadState) -> Unit) = withContext(Dispatchers.IO) {
        report(DownloadState(Phase.Queued))
        val manifest = retrying { api.manifest(item.id) }
        val existing = content.edition(item.id)
        if (existing != null && (existing.version > manifest.version ||
            (existing.version == manifest.version && existing.checksum.equals(manifest.checksum, true)))) {
            report(DownloadState(Phase.Done, 1f))
            return@withContext
        }
        ensureSpace(maxOf(manifest.size, item.size))

        if (existing != null && existing.checksum.isNotBlank() && existing.version in 1 until manifest.version) {
            try {
                if (applyDelta(item.id, existing.version, manifest, report)) {
                    report(DownloadState(Phase.Done, 1f))
                    return@withContext
                }
            } catch (e: ApiException) {
                if (!(e.fullRefresh || e.code == 404 || e.code == 409 || e.code == 400)) throw e
            } catch (_: CorruptPackageException) {
            } catch (_: SerializationException) {
            } catch (_: java.util.zip.ZipException) {
            }
        }
        downloadFull(item, manifest, report)
        report(DownloadState(Phase.Done, 1f))
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun downloadFull(item: CatalogItem, manifest: Manifest, report: (DownloadState) -> Unit) {
        val tmp = File(context.cacheDir, "package-${item.id}.part")
        tmp.delete()
        try {
            var lastPct = -1
            report(DownloadState(Phase.Downloading, 0f))
            val result = retrying {
                api.download("/translations/${item.id}/package", tmp) { read, total ->
                    val size = if (total > 0) total else manifest.size
                    if (size > 0) {
                        val pct = (read * 100 / size).toInt().coerceIn(0, 100)
                        if (pct != lastPct) { lastPct = pct; report(DownloadState(Phase.Downloading, pct / 100f)) }
                    }
                }
            }
            report(DownloadState(Phase.Verifying))
            val ok = result.sha256.equals(manifest.checksum, true) &&
                (result.headerChecksum == null || result.sha256.equals(result.headerChecksum, true))
            if (!ok) throw CorruptPackageException("Checksum mismatch")

            report(DownloadState(Phase.Installing))
            val pkg = try {
                GZIPInputStream(tmp.inputStream().buffered()).use { AppJson.decodeFromStream<BiblePackage>(it) }
            } catch (e: SerializationException) {
                throw CorruptPackageException(e.message ?: "Invalid package")
            } catch (e: java.util.zip.ZipException) {
                throw CorruptPackageException(e.message ?: "Invalid package")
            }
            if (pkg.translationId != item.id || pkg.version != manifest.version) {
                throw CorruptPackageException("Unexpected translation or version")
            }
            content.install(pkg, item, result.sha256, result.bytes)
        } finally {
            tmp.delete()
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun applyDelta(id: Int, since: Int, manifest: Manifest, report: (DownloadState) -> Unit): Boolean {
        val tmp = File(context.cacheDir, "delta-$id.part")
        tmp.delete()
        try {
            report(DownloadState(Phase.Downloading))
            val result = retrying { api.download("/translations/$id/delta?since=$since", tmp) { _, _ -> } }
            report(DownloadState(Phase.Verifying))
            if (result.headerChecksum != null && !result.sha256.equals(result.headerChecksum, true))
                throw CorruptPackageException("Delta checksum mismatch")
            val delta = GZIPInputStream(tmp.inputStream().buffered()).use { AppJson.decodeFromStream<DeltaPackage>(it) }
            if (delta.translationId != id || delta.fromVersion != since || delta.toVersion != manifest.version) return false
            report(DownloadState(Phase.Installing))
            return content.applyDelta(delta, manifest.checksum, manifest.size)
        } finally {
            tmp.delete()
        }
    }

    private fun ensureSpace(packageBytes: Long) {
        val needed = packageBytes * 10 + 25L * 1024 * 1024
        val free = StatFs(context.filesDir.path).availableBytes
        if (free < needed) throw NoSpaceException(needed)
    }

    /** Reintenta cuando el servidor responde 503 con Retry-After (cola de descargas llena). */
    private suspend fun <T> retrying(times: Int = 3, block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: ApiException) {
                attempt++
                if (e.code != 503 || attempt >= times) throw e
                delay(e.retryAfter.coerceIn(2, 30) * 1000L)
            }
        }
    }
}
