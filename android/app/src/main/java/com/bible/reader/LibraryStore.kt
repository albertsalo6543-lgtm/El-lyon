package com.bible.reader

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

class LibraryStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(360, TimeUnit.SECONDS)
        .build()
    private val prefs = context.getSharedPreferences("bible_reader", Context.MODE_PRIVATE)

    var apiBase: String
        get() = prefs.getString("api", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_API_BASE
        set(value) { prefs.edit().putString("api", value.trim().trimEnd('/')).apply() }

    private companion object {
        const val DEFAULT_API_BASE = "https://biblek.siteapps.net"
    }

    var fontSp: Float
        get() = prefs.getFloat("font", 20f)
        set(value) { prefs.edit().putFloat("font", value).apply() }

    var themeName: String
        get() = prefs.getString("theme", "claro") ?: "claro"
        set(value) { prefs.edit().putString("theme", value).apply() }

    fun place(id: Int): Pair<Int, Int>? {
        val book = prefs.getInt("book-$id", 0)
        val chapter = prefs.getInt("chapter-$id", 0)
        return if (book == 0 || chapter == 0) null else book to chapter
    }

    fun savePlace(id: Int, bookId: Int, chapter: Int) {
        prefs.edit().putInt("book-$id", bookId).putInt("chapter-$id", chapter).apply()
    }

    fun checksum(id: Int): String = prefs.getString("sum-$id", "") ?: ""

    private fun rememberChecksum(id: Int, checksum: String) {
        if (checksum.isNotBlank()) prefs.edit().putString("sum-$id", checksum).apply()
    }

    fun loadLocal(): Map<Int, BiblePackage> {
        val dir = File(context.filesDir, "editions")
        if (!dir.exists()) return emptyMap()
        return dir.listFiles { file -> file.extension == "json" }.orEmpty().mapNotNull { file ->
            runCatching { json.decodeFromString<BiblePackage>(file.readText()) }.getOrNull()
        }.associateBy { it.translationId }
    }

    fun translations(): List<RemoteTranslation> {
        val body = get("${apiBase.trimEnd('/')}/api/v1/translations") { }
        return json.decodeFromString(body)
    }

    fun config(): AppConfig = json.decodeFromString(get("${apiBase.trimEnd('/')}/api/v1/app/config") { })

    fun checkIn() {
        val payload = buildString {
            append("{\"token\":\"").append(installId()).append("\",")
            append("\"platform\":\"android\",")
            append("\"appVersion\":\"").append(APP_VERSION).append("\",")
            append("\"locale\":\"").append(java.util.Locale.getDefault().toLanguageTag()).append("\"}")
        }
        val request = Request.Builder()
            .url("${apiBase.trimEnd('/')}/api/v1/devices")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code != 200) error("El dispositivo no quedó registrado.")
        }
    }

    private fun installId(): String {
        val existing = prefs.getString("install", null)
        if (!existing.isNullOrBlank()) return existing
        val created = "install:" + java.util.UUID.randomUUID()
        prefs.edit().putString("install", created).apply()
        return created
    }

    fun download(remote: RemoteTranslation, onWait: (Long) -> Unit): BiblePackage {
        val base = apiBase.trimEnd('/')
        val current = loadLocal()[remote.id]
        val savedSum = checksum(remote.id)
        if (current != null && remote.version <= current.version &&
            (remote.checksum.isBlank() || savedSum.isBlank() || remote.checksum.equals(savedSum, ignoreCase = true))
        ) {
            if (remote.checksum.isNotBlank()) rememberChecksum(current.translationId, remote.checksum)
            return current
        }

        if (current != null && remote.version > current.version) {
            val delta = request("$base/api/v1/translations/${remote.id}/delta?since=${current.version}", null, onWait)
            if (delta.code == 200) {
                val updated = runCatching {
                    applyDelta(current, json.decodeFromString<DeltaPackage>(ungzip(delta.body)))
                }.getOrNull()
                if (updated != null) {
                    write(updated)
                    rememberChecksum(updated.translationId, remote.checksum.ifBlank { delta.checksum })
                    return updated
                }
            }
        }

        val etag = if (current != null && savedSum.isNotBlank()) "\"$savedSum\"" else null
        val response = request("$base/api/v1/translations/${remote.id}/package", etag, onWait)
        if (response.code == 304 && current != null) {
            rememberChecksum(current.translationId, remote.checksum.ifBlank { savedSum })
            return current
        }
        if (response.code != 200) error("La descarga respondió ${response.code}.")
        val pack = json.decodeFromString<BiblePackage>(ungzip(response.body))
        write(pack)
        rememberChecksum(pack.translationId, response.checksum.ifBlank { remote.checksum })
        return pack
    }

    private data class HttpResult(val code: Int, val body: ByteArray, val checksum: String)

    private fun request(url: String, etag: String?, onWait: (Long) -> Unit): HttpResult {
        var attempt = 0
        while (true) {
            val call = Request.Builder().url(url).apply {
                if (!etag.isNullOrBlank()) header("If-None-Match", etag)
            }.build()
            client.newCall(call).execute().use { response ->
                if (response.code == 503) {
                    val seconds = response.header("Retry-After")?.toLongOrNull() ?: 15L
                    attempt++
                    if (attempt >= 8) error("La cola de descarga no dio turno.")
                    onWait(seconds)
                    Thread.sleep(seconds * 1000)
                    return@use
                }
                return HttpResult(response.code, response.body?.bytes() ?: byteArrayOf(), response.header("X-Checksum-Sha256").orEmpty())
            }
        }
    }

    private fun get(url: String, onWait: (Long) -> Unit): String {
        val result = request(url, null, onWait)
        if (result.code != 200) error("El servidor respondió ${result.code}.")
        return result.body.toString(Charsets.UTF_8)
    }

    private fun ungzip(bytes: ByteArray): String =
        runCatching {
            GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse { bytes.toString(Charsets.UTF_8) }

    private fun write(pack: BiblePackage) {
        val dir = File(context.filesDir, "editions").apply { mkdirs() }
        File(dir, "${pack.translationId}.json").writeText(json.encodeToString(pack))
    }
}
