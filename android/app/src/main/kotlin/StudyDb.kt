package com.bible.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Referencia canónica a un versículo; no depende de la edición, así sobrevive a las actualizaciones. */
data class Ref(val book: Int, val chapter: Int, val verse: Int) : Comparable<Ref> {
    override fun compareTo(other: Ref) = compareValuesBy(this, other, Ref::book, Ref::chapter, Ref::verse)
}

data class Bookmark(val ref: Ref, val createdAt: Long)
data class Note(val ref: Ref, val body: String, val updatedAt: Long)
data class DayActivity(val chapters: Int, val seconds: Int)
data class Position(val translationId: Int, val ref: Ref, val updatedAt: Long)

@Serializable data class BBookmark(val book: Int, val chapter: Int, val verse: Int, val createdAt: Long)
@Serializable data class BHighlight(val book: Int, val chapter: Int, val verse: Int, val color: Int, val updatedAt: Long)
@Serializable data class BNote(val book: Int, val chapter: Int, val verse: Int, val body: String, val updatedAt: Long)
@Serializable data class BRead(val book: Int, val chapter: Int, val readAt: Long)
@Serializable data class BActivity(val day: Long, val chapters: Int, val seconds: Int)
@Serializable data class BPosition(val translationId: Int, val book: Int, val chapter: Int, val verse: Int, val updatedAt: Long)

@Serializable
data class BackupFile(
    val app: String = "biblia",
    val format: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val bookmarks: List<BBookmark> = emptyList(),
    val highlights: List<BHighlight> = emptyList(),
    val notes: List<BNote> = emptyList(),
    val reads: List<BRead> = emptyList(),
    val activity: List<BActivity> = emptyList(),
    val positions: List<BPosition> = emptyList(),
    val settings: Settings? = null,
)

fun today(): Long = LocalDate.now().toEpochDay()

/**
 * Progreso y estudio del lector: marcadores, resaltados, notas, capítulos leídos,
 * actividad diaria y última posición. Entra en la copia de seguridad de Android.
 */
class StudyDb(context: Context) : SQLiteOpenHelper(context, "study.db", null, 1) {
    // Sin WAL a propósito: la copia automática de Android guarda solo study.db, así que cada cambio
    // tiene que quedar escrito en ese archivo y no en un -wal aparte.

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bookmarks(book INTEGER, chapter INTEGER, verse INTEGER, created_at INTEGER, PRIMARY KEY(book, chapter, verse))")
        db.execSQL("CREATE TABLE highlights(book INTEGER, chapter INTEGER, verse INTEGER, color INTEGER, updated_at INTEGER, PRIMARY KEY(book, chapter, verse))")
        db.execSQL("CREATE TABLE notes(book INTEGER, chapter INTEGER, verse INTEGER, body TEXT, updated_at INTEGER, PRIMARY KEY(book, chapter, verse))")
        db.execSQL("CREATE TABLE reads(book INTEGER, chapter INTEGER, read_at INTEGER, PRIMARY KEY(book, chapter))")
        db.execSQL("CREATE TABLE activity(day INTEGER PRIMARY KEY, chapters INTEGER NOT NULL DEFAULT 0, seconds INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE positions(translation_id INTEGER PRIMARY KEY, book INTEGER, chapter INTEGER, verse INTEGER, updated_at INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun refArgs(r: Ref) = arrayOf(r.book.toString(), r.chapter.toString(), r.verse.toString())
    private val refWhere = "book=? AND chapter=? AND verse=?"

    // ---------- Marcadores, resaltados, notas ----------

    fun bookmarks(): List<Bookmark> = readableDatabase.rawQuery(
        "SELECT book, chapter, verse, created_at FROM bookmarks ORDER BY created_at DESC", null
    ).use { c -> buildList { while (c.moveToNext()) add(Bookmark(Ref(c.getInt(0), c.getInt(1), c.getInt(2)), c.getLong(3))) } }

    fun setBookmark(ref: Ref, on: Boolean) {
        if (on) writableDatabase.insertWithOnConflict("bookmarks", null, ContentValues().apply {
            put("book", ref.book); put("chapter", ref.chapter); put("verse", ref.verse); put("created_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_IGNORE)
        else writableDatabase.delete("bookmarks", refWhere, refArgs(ref))
    }

    fun highlights(): Map<Ref, Int> = readableDatabase.rawQuery(
        "SELECT book, chapter, verse, color FROM highlights", null
    ).use { c -> buildMap { while (c.moveToNext()) put(Ref(c.getInt(0), c.getInt(1), c.getInt(2)), c.getInt(3)) } }

    fun setHighlight(ref: Ref, color: Int?) {
        if (color == null) writableDatabase.delete("highlights", refWhere, refArgs(ref))
        else writableDatabase.insertWithOnConflict("highlights", null, ContentValues().apply {
            put("book", ref.book); put("chapter", ref.chapter); put("verse", ref.verse)
            put("color", color); put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun notes(): Map<Ref, Note> = readableDatabase.rawQuery(
        "SELECT book, chapter, verse, body, updated_at FROM notes ORDER BY updated_at DESC", null
    ).use { c ->
        buildMap {
            while (c.moveToNext()) {
                val r = Ref(c.getInt(0), c.getInt(1), c.getInt(2))
                put(r, Note(r, c.getString(3), c.getLong(4)))
            }
        }
    }

    fun setNote(ref: Ref, body: String) {
        if (body.isBlank()) writableDatabase.delete("notes", refWhere, refArgs(ref))
        else writableDatabase.insertWithOnConflict("notes", null, ContentValues().apply {
            put("book", ref.book); put("chapter", ref.chapter); put("verse", ref.verse)
            put("body", body.trim()); put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- Progreso ----------

    /** Claves Canon.key(libro, capítulo) de los capítulos leídos. */
    fun reads(): Set<Int> = readableDatabase.rawQuery("SELECT book, chapter FROM reads", null).use { c ->
        buildSet { while (c.moveToNext()) add(Canon.key(c.getInt(0), c.getInt(1))) }
    }

    /** Marca o desmarca un capítulo. Devuelve true si cambió algo. */
    fun setRead(book: Int, chapter: Int, read: Boolean): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val changed = if (read) {
                val row = db.insertWithOnConflict("reads", null, ContentValues().apply {
                    put("book", book); put("chapter", chapter); put("read_at", System.currentTimeMillis())
                }, SQLiteDatabase.CONFLICT_IGNORE)
                if (row != -1L) {
                    db.execSQL("INSERT OR IGNORE INTO activity(day, chapters, seconds) VALUES(?, 0, 0)", arrayOf(today()))
                    db.execSQL("UPDATE activity SET chapters = chapters + 1 WHERE day=?", arrayOf(today()))
                    true
                } else false
            } else {
                db.delete("reads", "book=? AND chapter=?", arrayOf(book.toString(), chapter.toString())) > 0
            }
            db.setTransactionSuccessful()
            return changed
        } finally {
            db.endTransaction()
        }
    }

    fun setBookRead(book: Int, read: Boolean) {
        for (ch in 1..Canon.chapterCount(book)) setRead(book, ch, read)
    }

    fun addSeconds(seconds: Int) {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO activity(day, chapters, seconds) VALUES(?, 0, 0)", arrayOf(today()))
        db.execSQL("UPDATE activity SET seconds = seconds + ? WHERE day=?", arrayOf(seconds, today()))
    }

    fun activity(): Map<Long, DayActivity> = readableDatabase.rawQuery(
        "SELECT day, chapters, seconds FROM activity", null
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), DayActivity(c.getInt(1), c.getInt(2))) } }

    fun savePosition(tid: Int, ref: Ref) {
        writableDatabase.insertWithOnConflict("positions", null, ContentValues().apply {
            put("translation_id", tid); put("book", ref.book); put("chapter", ref.chapter); put("verse", ref.verse)
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun positions(): List<Position> = readableDatabase.rawQuery(
        "SELECT translation_id, book, chapter, verse, updated_at FROM positions ORDER BY updated_at DESC", null
    ).use { c -> buildList { while (c.moveToNext()) add(Position(c.getInt(0), Ref(c.getInt(1), c.getInt(2), c.getInt(3)), c.getLong(4))) } }

    fun resetProgress() {
        val db = writableDatabase
        db.delete("reads", null, null)
        db.delete("activity", null, null)
    }

    // ---------- Copia de seguridad ----------

    fun export(settings: Settings): BackupFile {
        val db = readableDatabase
        return BackupFile(
            bookmarks = bookmarks().map { BBookmark(it.ref.book, it.ref.chapter, it.ref.verse, it.createdAt) },
            highlights = db.rawQuery("SELECT book, chapter, verse, color, updated_at FROM highlights", null).use { c ->
                buildList { while (c.moveToNext()) add(BHighlight(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getLong(4))) }
            },
            notes = notes().values.map { BNote(it.ref.book, it.ref.chapter, it.ref.verse, it.body, it.updatedAt) },
            reads = db.rawQuery("SELECT book, chapter, read_at FROM reads", null).use { c ->
                buildList { while (c.moveToNext()) add(BRead(c.getInt(0), c.getInt(1), c.getLong(2))) }
            },
            activity = activity().map { (day, a) -> BActivity(day, a.chapters, a.seconds) },
            positions = positions().map { BPosition(it.translationId, it.ref.book, it.ref.chapter, it.ref.verse, it.updatedAt) },
            settings = settings,
        )
    }

    /** Une la copia con lo que ya hay: nunca borra datos locales. */
    fun import(backup: BackupFile) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (b in backup.bookmarks) db.execSQL(
                "INSERT OR IGNORE INTO bookmarks VALUES(?,?,?,?)", arrayOf(b.book, b.chapter, b.verse, b.createdAt)
            )
            // Sin UPSERT: Android 8 trae SQLite 3.18. Se reemplaza solo si la copia es más reciente.
            for (h in backup.highlights) db.execSQL(
                "INSERT OR REPLACE INTO highlights SELECT ?,?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM highlights WHERE book=? AND chapter=? AND verse=? AND updated_at >= ?)",
                arrayOf(h.book, h.chapter, h.verse, h.color, h.updatedAt, h.book, h.chapter, h.verse, h.updatedAt)
            )
            for (n in backup.notes) db.execSQL(
                "INSERT OR REPLACE INTO notes SELECT ?,?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM notes WHERE book=? AND chapter=? AND verse=? AND updated_at >= ?)",
                arrayOf(n.book, n.chapter, n.verse, n.body, n.updatedAt, n.book, n.chapter, n.verse, n.updatedAt)
            )
            for (r in backup.reads) db.execSQL("INSERT OR IGNORE INTO reads VALUES(?,?,?)", arrayOf(r.book, r.chapter, r.readAt))
            for (a in backup.activity) {
                db.execSQL("INSERT OR IGNORE INTO activity(day, chapters, seconds) VALUES(?, 0, 0)", arrayOf(a.day))
                db.execSQL(
                    "UPDATE activity SET chapters = max(chapters, ?), seconds = max(seconds, ?) WHERE day=?",
                    arrayOf(a.chapters, a.seconds, a.day)
                )
            }
            for (p in backup.positions) db.execSQL(
                "INSERT OR REPLACE INTO positions SELECT ?,?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM positions WHERE translation_id=? AND updated_at >= ?)",
                arrayOf(p.translationId, p.book, p.chapter, p.verse, p.updatedAt, p.translationId, p.updatedAt)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
