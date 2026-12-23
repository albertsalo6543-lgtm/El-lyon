package com.bible.reader

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BibleModel(app: Application) : AndroidViewModel(app) {
    private val store = LibraryStore(app)
    private val studyStore = StudyStore(app)

    var apiBase by mutableStateOf(store.apiBase)
    var translations by mutableStateOf<List<RemoteTranslation>>(emptyList())
    var library by mutableStateOf(store.loadLocal())
    var busy by mutableStateOf<Map<Int, String>>(emptyMap())
    var notice by mutableStateOf<String?>(null)
    var updateMessage by mutableStateOf<String?>(null)
    var termsUrl by mutableStateOf("")
    var privacyUrl by mutableStateOf("")
    var study by mutableStateOf(studyStore.load())
    var openId by mutableIntStateOf(0)
    var bookId by mutableIntStateOf(0)
    var chapter by mutableIntStateOf(1)
    var fontSp by mutableFloatStateOf(store.fontSp)
    var themeName by mutableStateOf(store.themeName)
    var picker by mutableStateOf(false)
    var appearance by mutableStateOf(false)
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    var selectedVerse by mutableStateOf<Int?>(null)
    var note by mutableStateOf<PackageFootnote?>(null)

    val edition: BiblePackage? get() = library[openId]
    val palette: ReadPalette get() = paletteFor(themeName)

    init { refresh() }

    fun saveServer() {
        store.apiBase = apiBase
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            notice = null
            val result = withContext(Dispatchers.IO) { runCatching { store.translations() } }
            result.onSuccess { translations = it }
                .onFailure { notice = "No se alcanzó el servidor. Revise la dirección." }
            val config = withContext(Dispatchers.IO) { runCatching { store.config() }.getOrNull() }
            if (config != null && isOlderVersion(APP_VERSION, config.minAppVersion)) {
                updateMessage = config.forceUpdateMessage.ifBlank { "Hay una versión nueva de la aplicación." }
            } else if (config != null) {
                updateMessage = null
            }
            termsUrl = config?.termsUrl.orEmpty()
            privacyUrl = config?.privacyUrl.orEmpty()
            withContext(Dispatchers.IO) { runCatching { store.checkIn() } }
        }
    }

    fun download(remote: RemoteTranslation) {
        if (busy.containsKey(remote.id)) return
        viewModelScope.launch {
            busy = busy + (remote.id to "Descargando")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    store.download(remote) { seconds ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            busy = busy + (remote.id to "En espera · ${seconds}s")
                        }
                    }
                }
            }
            busy = busy - remote.id
            result.onSuccess {
                library = library + (it.translationId to it)
                notice = null
            }.onFailure {
                notice = it.message ?: "No se pudo descargar."
            }
        }
    }

    fun open(id: Int) {
        val pack = library[id] ?: return
        openId = id
        val saved = store.place(id)
        val first = pack.verses.minWithOrNull(compareBy({ it.bookNumber }, { it.chapter }, { it.verse }))
        if (saved != null && pack.books.any { it.id == saved.first }) {
            bookId = saved.first
            chapter = saved.second
        } else if (first != null) {
            bookId = first.bookId
            chapter = first.chapter
        } else {
            bookId = pack.books.firstOrNull()?.id ?: 0
            chapter = 1
        }
        picker = false
        searching = false
        selectedVerse = null
        note = null
        rememberHere(0)
    }

    fun close() {
        openId = 0
        picker = false
        appearance = false
        searching = false
        note = null
    }

    fun go(book: Int, chapterNumber: Int) {
        bookId = book
        chapter = chapterNumber
        selectedVerse = null
        note = null
        picker = false
        searching = false
        if (openId != 0) store.savePlace(openId, book, chapterNumber)
        rememberHere(0)
    }

    fun openAt(id: Int, book: Int, chapterNumber: Int, verse: Int) {
        open(id)
        go(book, chapterNumber)
        if (verse > 0) selectedVerse = verse
    }

    fun highlightColor(verse: Int): String? =
        study.highlights[highlightKey(openId, bookId, chapter, verse)]

    fun bookmarked(verse: Int): Boolean =
        study.bookmarks.any { it.translationId == openId && it.bookId == bookId && it.chapter == chapter && it.verse == verse }

    fun highlight(verse: Int, color: String) {
        val key = highlightKey(openId, bookId, chapter, verse)
        val next = study.highlights.toMutableMap()
        if (color.isBlank() || next[key] == color) next.remove(key) else next[key] = color
        study = study.copy(highlights = next)
        studyStore.save(study)
    }

    fun toggleBookmark(verse: Int) {
        val place = Place(openId, bookId, chapter, verse)
        val next = study.bookmarks.filterNot {
            it.translationId == place.translationId && it.bookId == place.bookId && it.chapter == place.chapter && it.verse == place.verse
        }
        study = if (next.size == study.bookmarks.size) study.copy(bookmarks = listOf(place) + study.bookmarks) else study.copy(bookmarks = next)
        studyStore.save(study)
    }

    fun verseText(verse: Int): String {
        val item = edition?.verses?.firstOrNull { it.bookId == bookId && it.chapter == chapter && it.verse == verse } ?: return ""
        val name = edition?.books?.firstOrNull { it.id == bookId }?.nameKo.orEmpty()
        return buildString {
            append(name).append(' ').append(chapter).append(':').append(verse)
            val original = plain(item.originalText)
            val translation = plain(item.text)
            if (original.isNotBlank()) append("\n").append(original)
            if (translation.isNotBlank()) append("\n").append(translation)
        }
    }

    private fun rememberHere(verse: Int) {
        if (openId == 0 || bookId == 0 || chapter == 0) return
        val place = Place(openId, bookId, chapter, verse)
        val next = listOf(place) + study.recent.filterNot {
            it.translationId == place.translationId && it.bookId == place.bookId && it.chapter == place.chapter
        }
        study = study.copy(recent = next.take(8))
        studyStore.save(study)
    }

    fun step(forward: Boolean) {
        val pack = edition ?: return
        val books = pack.books.sortedBy { it.number }
        val index = books.indexOfFirst { it.id == bookId }
        if (index < 0) return
        val current = books[index]
        if (forward) {
            if (chapter < current.chaptersCount) go(current.id, chapter + 1)
            else if (index + 1 < books.size) go(books[index + 1].id, 1)
        } else if (chapter > 1) {
            go(current.id, chapter - 1)
        } else if (index > 0) {
            val previous = books[index - 1]
            go(previous.id, previous.chaptersCount.coerceAtLeast(1))
        }
    }

    fun setFont(value: Float) {
        fontSp = value
        store.fontSp = value
    }

    fun setTheme(name: String) {
        themeName = name
        store.themeName = name
    }

    fun hits(): List<PackageVerse> {
        val pack = edition ?: return emptyList()
        val term = query.trim()
        if (term.length < 2) return emptyList()
        return pack.verses.filter {
            plain(it.originalText).contains(term, ignoreCase = true) ||
                plain(it.text).contains(term, ignoreCase = true)
        }.take(80)
    }

    fun shelf(): List<RemoteTranslation> {
        val remoteIds = translations.map { it.id }.toSet()
        val saved = library.values.filter { it.translationId !in remoteIds }.map { pack ->
            RemoteTranslation(
                id = pack.translationId,
                code = pack.code,
                name = pack.name,
                abbreviation = pack.abbreviation,
                version = pack.version,
                language = pack.language,
                hasOriginalText = pack.hasOriginalText,
                checksum = store.checksum(pack.translationId)
            )
        }
        return translations + saved
    }
}
