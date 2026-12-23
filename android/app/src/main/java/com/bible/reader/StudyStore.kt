package com.bible.reader

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Place(
    val translationId: Int,
    val bookId: Int,
    val chapter: Int,
    val verse: Int = 0
)

@Serializable
data class StudyFile(
    val highlights: Map<String, String> = emptyMap(),
    val bookmarks: List<Place> = emptyList(),
    val recent: List<Place> = emptyList()
)

class StudyStore(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file = File(context.filesDir, "study.json")

    fun load(): StudyFile =
        if (!file.exists()) StudyFile()
        else runCatching { json.decodeFromString<StudyFile>(file.readText()) }.getOrDefault(StudyFile())

    fun save(study: StudyFile) {
        file.writeText(json.encodeToString(study))
    }
}

fun highlightKey(translationId: Int, bookId: Int, chapter: Int, verse: Int) =
    "$translationId:$bookId:$chapter:$verse"
