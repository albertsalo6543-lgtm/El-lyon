package com.bible.app

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

enum class Screen(val isTab: Boolean) {
    Home(true), Library(true), Reader(true), Study(true), Progress(true), Search(false), Settings(false)
}

data class PlanStatus(
    val plan: ReadingPlan,
    val day: Int,
    val done: Int,
    val total: Int,
    val expected: Int,
    val today: List<Int>,
) {
    val behind: Int get() = (expected - done).coerceAtLeast(0)
    val finished: Boolean get() = done >= total
}

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)

    var settings by mutableStateOf(repo.prefs.load()); private set
    val strings: Strings get() = stringsFor(settings.uiLanguage)

    private val introPrefs = app.getSharedPreferences("first_run", 0)
    var introStage by mutableIntStateOf(maxOf(1, introPrefs.getInt("stage", 1)))
        private set

    fun advanceIntro(stage: Int) {
        introPrefs.edit().putInt("stage", stage).apply()
        introStage = stage
    }


    // ---------- Navegación ----------
    val stack = mutableStateListOf(Screen.Home)
    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun go(tab: Screen) {
        stack.clear()
        stack.add(Screen.Home)
        if (tab != Screen.Home) stack.add(tab)
    }

    fun push(screen: Screen) { if (current != screen) stack.add(screen) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    var message by mutableStateOf<String?>(null)

    // ---------- Catálogo y descargas ----------
    var catalog by mutableStateOf<List<CatalogItem>>(emptyList()); private set
    var catalogLoading by mutableStateOf(false); private set
    var catalogError by mutableStateOf<String?>(null); private set
    var catalogOnline by mutableStateOf(false); private set
    var editions by mutableStateOf<List<Edition>>(emptyList()); private set
    val downloads = mutableStateMapOf<Int, DownloadState>()
    private val jobs = HashMap<Int, Job>()

    var config by mutableStateOf<AppConfig?>(null); private set
    var updateRequired by mutableStateOf(false); private set
    var updateDismissed by mutableStateOf(false)
    val appVersion: String = runCatching {
        @Suppress("DEPRECATION")
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "0"

    // ---------- Lector ----------
    var edition by mutableStateOf<Edition?>(null); private set
    var books by mutableStateOf<List<BookInfo>>(emptyList()); private set
    var available by mutableStateOf<Map<Int, Set<Int>>>(emptyMap()); private set
    var book by mutableIntStateOf(43); private set
    var chapter by mutableIntStateOf(1); private set
    var verses by mutableStateOf<List<Verse>>(emptyList()); private set
    var focusVerse by mutableStateOf<Int?>(null)
    /** El lector debe desplazarse al versículo pedido (se apaga después de hacerlo). */
    var pendingScroll by mutableStateOf(false)
    var chapterLoading by mutableStateOf(false); private set
    var chapterOpenedAt = 0L; private set
    var hasPosition by mutableStateOf(false); private set
    var verseOfDay by mutableStateOf<Verse?>(null); private set

    // ---------- Estudio y progreso ----------
    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList()); private set
    var highlights by mutableStateOf<Map<Ref, Int>>(emptyMap()); private set
    var notes by mutableStateOf<Map<Ref, Note>>(emptyMap()); private set
    var reads by mutableStateOf<Set<Int>>(emptySet()); private set
    var activity by mutableStateOf<Map<Long, DayActivity>>(emptyMap()); private set
    val bookmarkSet: Set<Ref> get() = bookmarks.mapTo(HashSet()) { it.ref }

    // ---------- Búsqueda ----------
    var searchQuery by mutableStateOf(""); private set
    var searchScope by mutableIntStateOf(0); private set
    var searchOriginal by mutableStateOf(false); private set
    var searchResults by mutableStateOf<List<Verse>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    private var searchJob: Job? = null
    private var editionsLoaded = false

    init {
        viewModelScope.launch {
            try {
                repo.installBundledEditions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = describe(e)
            }
            reloadEditions()
            refreshStudy()
            restorePosition()
            editionsLoaded = true
            syncAutomaticEditions()
        }
        repo.prefs.cachedCatalog?.let { cached -> runCatching { catalog = repo.api.parseCatalog(cached) } }
        refreshCatalog()
        loadConfig()
    }

    fun updateSettings(block: (Settings) -> Settings) {
        val next = block(settings)
        settings = next
        repo.prefs.save(next)
    }

    // ================= Catálogo =================

    fun refreshCatalog() {
        if (catalogLoading) return
        viewModelScope.launch {
            catalogLoading = true
            catalogError = null
            try {
                val json = repo.api.catalogJson()
                catalog = repo.api.parseCatalog(json)
                repo.prefs.cachedCatalog = json
                catalogOnline = true
                if (config == null) loadConfig() else syncAutomaticEditions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                catalogOnline = false
                catalogError = describe(e)
            } finally {
                catalogLoading = false
            }
        }
    }

    private fun loadConfig() {
        viewModelScope.launch {
            try {
                val c = repo.api.config()
                config = c
                updateRequired = c.minAppVersion.isNotBlank() && isOlder(appVersion, c.minAppVersion)
                syncAutomaticEditions()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun syncAutomaticEditions() {
        if (!editionsLoaded || !catalogOnline || config == null || updateRequired) return
        val installedVersions = editions.associate { it.id to it.version }
        val invalidChecksums = editions.filter { it.checksum.isBlank() }.map { it.id }.toSet()
        catalog.filter {
            it.autoDownload && it.id !in settings.pausedAutomaticEditions &&
                (it.version > (installedVersions[it.id] ?: 0) ||
                    (it.id in invalidChecksums && it.version == installedVersions[it.id]))
        }.forEach { startDownload(it) }
    }

    fun download(item: CatalogItem) {
        if (item.id in settings.pausedAutomaticEditions) {
            updateSettings { it.copy(pausedAutomaticEditions = it.pausedAutomaticEditions - item.id) }
        }
        startDownload(item)
    }

    private fun startDownload(item: CatalogItem) {
        if (jobs[item.id]?.isActive == true) return
        downloads[item.id] = DownloadState(Phase.Queued)
        jobs[item.id] = viewModelScope.launch {
            try {
                repo.installOrUpdate(item) { state ->
                    viewModelScope.launch(Dispatchers.Main.immediate) {
                        if (downloads.containsKey(item.id)) downloads[item.id] = state
                    }
                }
                downloads.remove(item.id)
                reloadEditions()
                if (edition == null || edition?.id == item.id) selectEdition(item.id, navigate = false)
                message = strings.downloaded(item.name)
            } catch (e: CancellationException) {
                downloads.remove(item.id)
                throw e
            } catch (e: Exception) {
                downloads[item.id] = DownloadState(Phase.Failed, error = describe(e))
            }
        }
    }

    fun cancelDownload(id: Int) {
        pauseAutomaticEdition(id)
        jobs[id]?.cancel()
        downloads.remove(id)
    }

    fun dismissDownloadError(id: Int) { downloads.remove(id) }

    fun deleteEdition(id: Int) {
        pauseAutomaticEdition(id)
        viewModelScope.launch {
            jobs[id]?.cancelAndJoin()
            io { repo.content.delete(id) }
            reloadEditions()
            if (edition?.id == id) {
                edition = null
                verses = emptyList()
                val next = editions.firstOrNull()
                if (next != null) selectEdition(next.id, navigate = false)
                else updateSettings { it.copy(currentTranslation = -1) }
            }
        }
    }

    private fun pauseAutomaticEdition(id: Int) {
        if (catalog.any { it.id == id && it.autoDownload }) {
            updateSettings { it.copy(pausedAutomaticEditions = it.pausedAutomaticEditions + id) }
        }
    }

    private suspend fun reloadEditions() {
        editions = io { repo.content.editions() }
    }

    fun updateAvailable(e: Edition): CatalogItem? = catalog.firstOrNull { it.id == e.id && it.version > e.version }

    // ================= Lector =================

    private suspend fun restorePosition() {
        val list = editions
        if (list.isEmpty()) return
        val id = settings.currentTranslation.takeIf { wanted -> list.any { it.id == wanted } } ?: list.first().id
        loadEdition(id)
        val position = io { repo.study.positions() }.firstOrNull { it.translationId == id }
        hasPosition = position != null
        val saved = position?.ref?.takeIf { available[it.book]?.contains(it.chapter) == true }
        val start = saved ?: firstAvailable()?.let { Ref(Canon.bookOf(it), Canon.chapterOf(it), 1) }
        if (start != null) loadChapter(start.book, start.chapter, start.verse.takeIf { it > 1 })
    }

    private suspend fun loadEdition(id: Int) {
        val e = io { repo.content.edition(id) } ?: return
        edition = e
        books = io { repo.content.books(id) }
        available = io { repo.content.availableChapters(id) }
        verseOfDay = io { repo.content.dailyVerse(id, today()) }
        if (settings.currentTranslation != id) updateSettings { it.copy(currentTranslation = id) }
    }

    /** Cambia de edición conservando el pasaje si existe en la nueva. */
    fun selectEdition(id: Int, navigate: Boolean = true) {
        viewModelScope.launch {
            val keep = edition != null && verses.isNotEmpty()
            loadEdition(id)
            val target = if (keep && available[book]?.contains(chapter) == true) Canon.key(book, chapter)
            else io { repo.study.positions() }.firstOrNull { it.translationId == id }?.let { Canon.key(it.ref.book, it.ref.chapter) }
                ?.takeIf { available[Canon.bookOf(it)]?.contains(Canon.chapterOf(it)) == true }
                ?: firstAvailable()
            if (target != null) loadChapter(Canon.bookOf(target), Canon.chapterOf(target), null)
            if (navigate) go(Screen.Reader)
        }
    }

    private fun orderedChapters(): List<Int> =
        available.toSortedMap().flatMap { (b, chs) -> chs.sorted().map { Canon.key(b, it) } }

    private fun firstAvailable(): Int? = orderedChapters().firstOrNull()

    fun openChapter(book: Int, chapter: Int, verse: Int? = null) {
        viewModelScope.launch {
            loadChapter(book, chapter, verse)
            if (current != Screen.Reader) go(Screen.Reader)
        }
    }

    fun open(ref: Ref) = openChapter(ref.book, ref.chapter, ref.verse)

    fun continueReading() {
        if (edition == null) go(Screen.Library) else go(Screen.Reader)
    }

    private suspend fun loadChapter(book: Int, chapter: Int, verse: Int?) {
        val e = edition ?: return
        chapterLoading = true
        val list = io { repo.content.chapter(e.id, book, chapter) }
        this.book = book
        this.chapter = chapter
        val covered = list.flatMap { it.verse..maxOf(it.verse, it.verseEnd) }.toSet()
        val missing = if (list.isEmpty()) emptyList() else
            (1..Canon.expectedVerses(book, chapter)).filter { it !in covered }.map {
                Verse(book, chapter, it, "", "", emptyList())
            }
        verses = (list + missing).sortedBy { it.verse }
        focusVerse = verse
        pendingScroll = true
        chapterLoading = false
        chapterOpenedAt = System.currentTimeMillis()
        hasPosition = true
        val ref = Ref(book, chapter, verse ?: 1)
        io { repo.study.savePosition(e.id, ref) }
    }

    fun saveVisibleVerse(verse: Int) {
        val e = edition ?: return
        val ref = Ref(book, chapter, verse)
        viewModelScope.launch { io { repo.study.savePosition(e.id, ref) } }
    }

    val hasNext: Boolean get() = orderedChapters().let { list -> list.indexOf(Canon.key(book, chapter)).let { it >= 0 && it < list.lastIndex } }
    val hasPrevious: Boolean get() = orderedChapters().indexOf(Canon.key(book, chapter)) > 0

    fun nextChapter() {
        val list = orderedChapters()
        val i = list.indexOf(Canon.key(book, chapter))
        if (settings.autoMarkRead) setRead(book, chapter, true)
        if (i >= 0 && i < list.lastIndex) list[i + 1].let { openChapter(Canon.bookOf(it), Canon.chapterOf(it)) }
    }

    fun previousChapter() {
        val list = orderedChapters()
        val i = list.indexOf(Canon.key(book, chapter))
        if (i > 0) list[i - 1].let { openChapter(Canon.bookOf(it), Canon.chapterOf(it)) }
    }

    fun bookName(id: Int): String = uiBookName(id)

    fun uiBookName(id: Int): String = Canon.name(id, strings.lang)

    fun refLabel(refs: List<Ref>, ui: Boolean = false): String {
        if (refs.isEmpty()) return ""
        val sorted = refs.sorted()
        val first = sorted.first()
        val name = if (ui) uiBookName(first.book) else bookName(first.book)
        val sameChapter = sorted.all { it.book == first.book && it.chapter == first.chapter }
        if (!sameChapter) return "$name ${first.chapter}:${first.verse} …"
        val nums = sorted.map { it.verse }
        val parts = mutableListOf<String>()
        var start = nums.first()
        var prev = start
        for (n in nums.drop(1) + Int.MIN_VALUE) {
            if (n == prev + 1) { prev = n; continue }
            parts += if (start == prev) "$start" else "$start-$prev"
            start = n; prev = n
        }
        return "$name ${first.chapter}:${parts.joinToString(",")}"
    }

    fun shareText(refs: List<Ref>): String {
        val set = refs.toSet()
        val text = verses.filter { it.ref in set }.sortedBy { it.verse }
            .joinToString(" ") { cleanVerseText(it.text) }
        val abbr = edition?.shortName.orEmpty()
        return "“$text”\n— ${refLabel(refs)}${if (abbr.isNotBlank()) " ($abbr)" else ""}"
    }

    suspend fun versesFor(refs: Collection<Ref>): Map<Ref, Verse> {
        val e = edition ?: return emptyMap()
        return io { refs.mapNotNull { r -> repo.content.verse(e.id, r)?.let { r to it } }.toMap() }
    }

    // ================= Estudio =================

    private suspend fun refreshStudy() {
        bookmarks = io { repo.study.bookmarks() }
        highlights = io { repo.study.highlights() }
        notes = io { repo.study.notes() }
        reads = io { repo.study.reads() }
        activity = io { repo.study.activity() }
    }

    fun toggleBookmarks(refs: List<Ref>) {
        val current = bookmarkSet
        val add = !refs.all { it in current }
        viewModelScope.launch {
            io { refs.forEach { repo.study.setBookmark(it, add) } }
            bookmarks = io { repo.study.bookmarks() }
        }
    }

    fun removeBookmark(ref: Ref) {
        viewModelScope.launch {
            io { repo.study.setBookmark(ref, false) }
            bookmarks = io { repo.study.bookmarks() }
        }
    }

    fun setHighlight(refs: List<Ref>, color: Int?) {
        viewModelScope.launch {
            io { refs.forEach { repo.study.setHighlight(it, color) } }
            highlights = io { repo.study.highlights() }
        }
    }

    fun saveNote(ref: Ref, body: String) {
        viewModelScope.launch {
            io { repo.study.setNote(ref, body) }
            notes = io { repo.study.notes() }
        }
    }

    // ================= Progreso =================

    fun isRead(book: Int, chapter: Int) = Canon.key(book, chapter) in reads

    fun setRead(book: Int, chapter: Int, read: Boolean) {
        viewModelScope.launch {
            val changed = io { repo.study.setRead(book, chapter, read) }
            if (changed) {
                reads = io { repo.study.reads() }
                activity = io { repo.study.activity() }
                if (read) celebrateIfGoalReached()
            }
        }
    }

    fun setBookRead(book: Int, read: Boolean) {
        viewModelScope.launch {
            io { repo.study.setBookRead(book, read) }
            reads = io { repo.study.reads() }
            activity = io { repo.study.activity() }
        }
    }

    private fun celebrateIfGoalReached() {
        if (todayChapters == settings.dailyGoal) message = strings.goalReached
    }

    fun addReadingSeconds(seconds: Int) {
        viewModelScope.launch {
            io { repo.study.addSeconds(seconds) }
            activity = io { repo.study.activity() }
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            io { repo.study.resetProgress() }
            refreshStudy()
            updateSettings { it.copy(planId = null) }
        }
    }

    val todayChapters: Int get() = activity[today()]?.chapters ?: 0
    val todayMinutes: Int get() = (activity[today()]?.seconds ?: 0) / 60
    val totalMinutes: Int get() = activity.values.sumOf { it.seconds } / 60

    val streak: Int
        get() {
            val active = activity.filterValues { it.chapters > 0 }.keys
            var day = today()
            if (day !in active) day -= 1
            var count = 0
            while (day in active) { count++; day-- }
            return count
        }

    val bestStreak: Int
        get() {
            val days = activity.filterValues { it.chapters > 0 }.keys.sorted()
            var best = 0
            var run = 0
            var prev = Long.MIN_VALUE
            for (d in days) {
                run = if (d == prev + 1) run + 1 else 1
                best = maxOf(best, run)
                prev = d
            }
            return best
        }

    fun readCount(range: IntRange): Int = reads.count { Canon.bookOf(it) in range }
    fun readInBook(book: Int): Int = reads.count { Canon.bookOf(it) == book }

    val planStatus: PlanStatus?
        get() {
            val plan = ReadingPlan.byId(settings.planId) ?: return null
            val seq = plan.sequence
            val day = (today() - settings.planStartDay + 1).toInt().coerceAtLeast(1)
            val done = seq.count { it in reads }
            val expected = minOf(seq.size, day * plan.perDay)
            val assigned = seq.drop((day - 1) * plan.perDay).take(plan.perDay)
            val todayList = assigned.ifEmpty { seq.filter { it !in reads }.take(plan.perDay) }
            return PlanStatus(plan, day, done, seq.size, expected, todayList)
        }

    fun startPlan(plan: ReadingPlan) = updateSettings { it.copy(planId = plan.id, planStartDay = today()) }
    fun stopPlan() = updateSettings { it.copy(planId = null) }

    // ================= Búsqueda =================

    fun search(query: String) {
        searchQuery = query
        runSearch()
    }

    fun updateSearchScope(scope: Int) {
        searchScope = scope
        runSearch()
    }

    fun updateSearchOriginal(on: Boolean) {
        searchOriginal = on
        runSearch()
    }

    private fun runSearch() {
        searchJob?.cancel()
        val q = searchQuery.trim()
        val e = edition
        if (q.length < 2 || e == null) {
            searchResults = emptyList()
            searching = false
            return
        }
        val range = when (searchScope) { 1 -> Canon.OT; 2 -> Canon.NT; else -> 1..66 }
        searchJob = viewModelScope.launch {
            delay(300)
            searching = true
            try {
                searchResults = io { repo.content.search(e.id, q, searchOriginal, range) }
            } finally {
                searching = false
            }
        }
    }

    // ================= Copia de seguridad =================

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                io {
                    val json = AppJson.encodeToString(BackupFile.serializer(), repo.study.export(settings))
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("No output")
                }
                message = strings.backupSaved
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = strings.backupFailed
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val backup = io {
                    val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    } ?: throw IOException("No input")
                    val parsed = AppJson.decodeFromString(BackupFile.serializer(), text)
                    require(parsed.app == "biblia")
                    repo.study.import(parsed)
                    parsed
                }
                backup.settings?.let { s ->
                    updateSettings {
                        it.copy(
                            theme = s.theme, dynamicColor = s.dynamicColor, fontScale = s.fontScale, lineSpacing = s.lineSpacing,
                            showOriginal = s.showOriginal, showFootnotes = s.showFootnotes, showVerseNumbers = s.showVerseNumbers,
                            uiLanguage = s.uiLanguage, dailyGoal = s.dailyGoal, autoMarkRead = s.autoMarkRead,
                            planId = s.planId ?: it.planId,
                            planStartDay = if (s.planId != null) s.planStartDay else it.planStartDay,
                        )
                    }
                }
                refreshStudy()
                message = strings.backupRestored
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = strings.backupInvalid
            }
        }
    }

    // ================= Utilidades =================

    private fun describe(e: Throwable): String {
        val s = strings
        return when (e) {
            is NoSpaceException -> s.errNoSpace
            is CorruptPackageException -> s.errCorrupt
            is ApiException -> if (e.code == 503) s.errBusy else s.errServer(e.code)
            is IOException -> s.errNetwork
            else -> s.errServer(0)
        }
    }
}

/** Compara versiones tipo 1.2.10 numéricamente. */
fun isOlder(current: String, minimum: String): Boolean {
    fun parts(v: String) = v.trim().split('.', '-', ' ').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    val a = parts(current)
    val b = parts(minimum)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x < y
    }
    return false
}

private val footnoteMarker = Regex("""\{\{fn:\d+\}\}""")
fun cleanVerseText(text: String): String = text.replace(footnoteMarker, "").replace(Regex("\\s{2,}"), " ").trim()
