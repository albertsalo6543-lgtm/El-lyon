package com.bible.reader

import kotlinx.serialization.Serializable

@Serializable
data class AppConfig(
    val minAppVersion: String = "",
    val forceUpdateMessage: String = "",
    val apiBaseUrl: String = "",
    val termsUrl: String = "",
    val privacyUrl: String = ""
)

@Serializable
data class RemoteTranslation(
    val id: Int,
    val code: String,
    val name: String,
    val abbreviation: String = "",
    val version: Int = 0,
    val language: String = "",
    val hasOriginalText: Boolean = true,
    val checksum: String = "",
    val size: Long = 0
)

@Serializable
data class PackageBook(
    val id: Int,
    val number: Int = 0,
    val testament: String = "",
    val abbreviation: String = "",
    val nameEn: String = "",
    val nameKo: String = "",
    val chaptersCount: Int = 1
)

@Serializable
data class PackageFootnote(
    val number: Int,
    val anchor: String = "translation",
    val content: String = "",
    val lang: String = "ko",
    val position: Int = 0
)

@Serializable
data class PackageVerse(
    val bookId: Int,
    val bookNumber: Int = 0,
    val chapter: Int,
    val verse: Int,
    val originalText: String = "",
    val text: String = "",
    val footnotes: List<PackageFootnote> = emptyList()
)

@Serializable
data class BiblePackage(
    val translationId: Int,
    val code: String,
    val name: String,
    val abbreviation: String = "",
    val language: String = "",
    val version: Int,
    val hasOriginalText: Boolean = true,
    val originalLanguage: String? = null,
    val books: List<PackageBook> = emptyList(),
    val verses: List<PackageVerse> = emptyList()
)

@Serializable
data class PackageDelete(
    val bookId: Int,
    val bookNumber: Int = 0,
    val chapter: Int,
    val verse: Int
)

@Serializable
data class DeltaPackage(
    val translationId: Int = 0,
    val fromVersion: Int = 0,
    val toVersion: Int = 0,
    val upserts: List<PackageVerse> = emptyList(),
    val deletes: List<PackageDelete> = emptyList()
)

fun applyDelta(pack: BiblePackage, delta: DeltaPackage): BiblePackage {
    val verses = pack.verses.toMutableList()
    for (delete in delta.deletes) {
        verses.removeAll { it.bookId == delete.bookId && it.chapter == delete.chapter && it.verse == delete.verse }
    }
    for (upsert in delta.upserts) {
        val index = verses.indexOfFirst { it.bookId == upsert.bookId && it.chapter == upsert.chapter && it.verse == upsert.verse }
        if (index >= 0) verses[index] = upsert else verses.add(upsert)
    }
    verses.sortWith(compareBy({ it.bookNumber }, { it.chapter }, { it.verse }))
    return pack.copy(version = delta.toVersion, verses = verses)
}

private val marker = Regex("\\{\\{fn:(\\d+)\\}\\}")

const val APP_VERSION = "1.0"

fun isOlderVersion(current: String, required: String): Boolean {
    if (required.isBlank()) return false
    val left = current.split('.').map { it.toIntOrNull() ?: 0 }
    val right = required.split('.').map { it.toIntOrNull() ?: 0 }
    val count = maxOf(left.size, right.size)
    for (index in 0 until count) {
        val actual = left.getOrElse(index) { 0 }
        val needed = right.getOrElse(index) { 0 }
        if (actual < needed) return true
        if (actual > needed) return false
    }
    return false
}

fun plain(value: String): String = marker.replace(value, "")

data class ScripturePiece(val text: String, val note: Int?)

fun pieces(value: String): List<ScripturePiece> {
    val result = mutableListOf<ScripturePiece>()
    var cursor = 0
    for (match in marker.findAll(value)) {
        if (match.range.first > cursor) result.add(ScripturePiece(value.substring(cursor, match.range.first), null))
        result.add(ScripturePiece(match.groupValues[1], match.groupValues[1].toInt()))
        cursor = match.range.last + 1
    }
    if (cursor < value.length) result.add(ScripturePiece(value.substring(cursor), null))
    return result
}
