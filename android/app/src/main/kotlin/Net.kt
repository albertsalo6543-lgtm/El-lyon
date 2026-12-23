package com.bible.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable
data class CatalogItem(
    val id: Int,
    val code: String = "",
    val name: String = "",
    val abbreviation: String = "",
    val version: Int = 0,
    val publishedAt: String? = null,
    val hasOriginalText: Boolean = false,
    val originalLanguage: String? = null,
    val license: String? = null,
    val language: String = "",
    val checksum: String = "",
    val size: Long = 0,
    val autoDownload: Boolean = false,
)

@Serializable
data class Manifest(
    val translationId: Int,
    val code: String = "",
    val version: Int,
    val size: Long = 0,
    val checksum: String = "",
    val publishedAt: String? = null,
    val hasOriginalText: Boolean = false,
    val originalLanguage: String? = null,
)

@Serializable
data class AppConfig(
    val minAppVersion: String = "",
    val forceUpdateMessage: String = "",
    val termsUrl: String = "",
    val privacyUrl: String = "",
)

@Serializable
data class PkgBook(
    val id: Int,
    val number: Int = 0,
    val testament: String = "",
    val abbreviation: String = "",
    val nameEn: String = "",
    val nameKo: String = "",
    val chaptersCount: Int = 0,
)

@Serializable
data class PkgFootnote(
    val number: Int,
    val anchor: String = "translation",
    val content: String = "",
    val lang: String = "",
    val position: Int = 0,
)

@Serializable
data class RedTextSpan(val anchor: String = "translation", val start: Int = 0, val length: Int = 0)

@Serializable
data class PkgVerse(
    val bookId: Int,
    val bookNumber: Int = 0,
    val chapter: Int,
    val verse: Int,
    val verseEnd: Int = 0,
    val originalText: String = "",
    val redText: List<RedTextSpan> = emptyList(),
    val text: String = "",
    val footnotes: List<PkgFootnote> = emptyList(),
)

@Serializable
data class BiblePackage(
    val translationId: Int,
    val code: String = "",
    val name: String = "",
    val abbreviation: String = "",
    val language: String = "",
    val version: Int = 0,
    val hasOriginalText: Boolean = false,
    val originalLanguage: String? = null,
    val license: String? = null,
    val books: List<PkgBook> = emptyList(),
    val verses: List<PkgVerse> = emptyList(),
)

@Serializable
data class PkgDelete(val bookId: Int, val bookNumber: Int = 0, val chapter: Int, val verse: Int)

@Serializable
data class DeltaPackage(
    val translationId: Int,
    val fromVersion: Int,
    val toVersion: Int,
    val upserts: List<PkgVerse> = emptyList(),
    val deletes: List<PkgDelete> = emptyList(),
)

class ApiException(
    message: String,
    val code: Int = 0,
    val retryAfter: Int = 0,
    val fullRefresh: Boolean = false,
) : IOException(message)

data class DownloadResult(val sha256: String, val headerChecksum: String?, val bytes: Long)

/** Cliente de la API pública /api/v1. */
class Api {
    private companion object {
        const val BASE_URL = "https://biblek.siteapps.net/api/v1"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(false)
        .build()

    private fun execute(path: String, archive: Boolean = false): Response {
        val request = Request.Builder().url(BASE_URL + path)
        if (archive) {
            request.header("Accept", "application/gzip").header("Accept-Encoding", "identity")
        } else {
            request.header("Accept", "application/json")
        }
        val response = client.newCall(request.build()).execute()
        if (!response.isSuccessful) {
            val body = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
            val code = response.code
            val retry = response.header("Retry-After")?.toIntOrNull() ?: 0
            response.close()
            val obj = runCatching { AppJson.parseToJsonElement(body).jsonObject }.getOrNull()
            val message = obj?.get("error")?.jsonPrimitive?.content ?: "HTTP $code"
            val full = obj?.get("fullRefresh")?.jsonPrimitive?.content == "true"
            throw ApiException(message, code, retry, full)
        }
        return response
    }

    private suspend fun text(path: String): String = withContext(Dispatchers.IO) {
        execute(path).use { it.body?.string() ?: throw ApiException("Empty response") }
    }

    suspend fun catalogJson(): String = text("/translations")
    fun parseCatalog(json: String): List<CatalogItem> = AppJson.decodeFromString(json)
    suspend fun manifest(id: Int): Manifest = AppJson.decodeFromString(text("/translations/$id/manifest"))
    suspend fun config(): AppConfig = AppJson.decodeFromString(text("/app/config"))

    /** Descarga a un archivo calculando SHA-256 mientras llega. */
    suspend fun download(path: String, dest: File, onProgress: (Long, Long) -> Unit): DownloadResult =
        withContext(Dispatchers.IO) {
            execute(path, archive = true).use { response ->
                val body = response.body ?: throw ApiException("Empty response")
                val total = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var read = 0L
                body.byteStream().use { input ->
                    dest.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            read += n
                            onProgress(read, total)
                        }
                    }
                }
                DownloadResult(digest.digest().toHex(), response.header("X-Checksum-Sha256"), read)
            }
        }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
