package com.bible.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.builtins.ListSerializer

data class Edition(
    val id: Int,
    val code: String,
    val name: String,
    val abbreviation: String,
    val language: String,
    val version: Int,
    val checksum: String,
    val size: Long,
    val hasOriginal: Boolean,
    val originalLanguage: String?,
    val license: String?,
    val installedAt: Long,
) {
    val shortName: String get() = abbreviation.ifBlank { code }
}

data class BookInfo(
    val id: Int,
    val number: Int,
    val testament: String,
    val abbreviation: String,
    val nameEn: String,
    val nameKo: String,
    val chapters: Int,
)

data class Verse(
    val bookId: Int,
    val chapter: Int,
    val verse: Int,
    val text: String,
    val original: String,
    val footnotes: List<PkgFootnote>,
    val verseEnd: Int = 0,
    val redText: List<RedTextSpan> = emptyList(),
) {
    val ref: Ref get() = Ref(bookId, chapter, verse)
}

private val redTextSerializer = ListSerializer(RedTextSpan.serializer())
private val footnoteListSerializer = ListSerializer(PkgFootnote.serializer())

/**
 * Ediciones descargadas. Es contenido que se puede volver a bajar, por eso vive aparte del
 * progreso del lector (study.db) y queda fuera de la copia de seguridad de Android.
 */
class ContentDb(context: Context) : SQLiteOpenHelper(context, "content.db", null, 3) {

    init { setWriteAheadLoggingEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE editions(
                id INTEGER PRIMARY KEY, code TEXT NOT NULL, name TEXT NOT NULL, abbreviation TEXT NOT NULL,
                language TEXT NOT NULL, version INTEGER NOT NULL, checksum TEXT NOT NULL, size INTEGER NOT NULL,
                has_original INTEGER NOT NULL, original_language TEXT, license TEXT, installed_at INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE books(
                translation_id INTEGER NOT NULL, id INTEGER NOT NULL, number INTEGER NOT NULL, testament TEXT NOT NULL,
                abbreviation TEXT NOT NULL, name_en TEXT NOT NULL, name_ko TEXT NOT NULL, chapters INTEGER NOT NULL,
                PRIMARY KEY(translation_id, id))"""
        )
        db.execSQL(
            """CREATE TABLE verses(
                translation_id INTEGER NOT NULL, book_id INTEGER NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL,
                text TEXT NOT NULL, original TEXT NOT NULL, notes TEXT NOT NULL, verse_end INTEGER NOT NULL DEFAULT 0, red_text TEXT NOT NULL DEFAULT '[]',
                PRIMARY KEY(translation_id, book_id, chapter, verse)) WITHOUT ROWID"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE verses ADD COLUMN verse_end INTEGER NOT NULL DEFAULT 0")
            // Older clients could download a package while omitting its new range metadata.
            db.execSQL("UPDATE editions SET checksum=''")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE verses ADD COLUMN red_text TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("UPDATE editions SET checksum=''")
        }
    }

    // ---------- Escritura (todo en una transacción: si falla, queda la edición anterior) ----------

    fun install(pkg: BiblePackage, item: CatalogItem?, checksum: String, size: Long) {
        val db = writableDatabase
        val id = pkg.translationId.toString()
        db.beginTransaction()
        try {
            db.delete("verses", "translation_id=?", arrayOf(id))
            db.delete("books", "translation_id=?", arrayOf(id))
            val values = ContentValues().apply {
                put("id", pkg.translationId)
                put("code", pkg.code.ifBlank { item?.code.orEmpty() })
                put("name", pkg.name.ifBlank { item?.name.orEmpty() })
                put("abbreviation", pkg.abbreviation.ifBlank { item?.abbreviation.orEmpty() })
                put("language", pkg.language.ifBlank { item?.language.orEmpty() })
                put("version", pkg.version)
                put("checksum", checksum)
                put("size", size)
                put("has_original", if (pkg.hasOriginalText) 1 else 0)
                put("original_language", pkg.originalLanguage)
                put("license", pkg.license ?: item?.license)
                put("installed_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("editions", null, values, SQLiteDatabase.CONFLICT_REPLACE)

            val books = db.compileStatement("INSERT OR REPLACE INTO books VALUES(?,?,?,?,?,?,?,?)")
            for (b in pkg.books) {
                books.clearBindings()
                books.bindLong(1, pkg.translationId.toLong())
                books.bindLong(2, b.id.toLong())
                books.bindLong(3, (if (b.number > 0) b.number else b.id).toLong())
                books.bindString(4, b.testament)
                books.bindString(5, b.abbreviation)
                books.bindString(6, b.nameEn)
                books.bindString(7, b.nameKo)
                books.bindLong(8, b.chaptersCount.toLong())
                books.executeInsert()
            }
            val verses = db.compileStatement("INSERT OR REPLACE INTO verses VALUES(?,?,?,?,?,?,?,?,?)")
            for (v in pkg.verses) bindVerse(verses, pkg.translationId, v)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Aplica un delta. Devuelve false si la edición local no está en la versión de origen. */
    fun applyDelta(delta: DeltaPackage, checksum: String, size: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = edition(delta.translationId) ?: return false
            if (current.version != delta.fromVersion) return false
            val upsert = db.compileStatement("INSERT OR REPLACE INTO verses VALUES(?,?,?,?,?,?,?,?,?)")
            for (v in delta.upserts) bindVerse(upsert, delta.translationId, v)
            for (d in delta.deletes) {
                db.delete(
                    "verses", "translation_id=? AND book_id=? AND chapter=? AND verse=?",
                    arrayOf(delta.translationId.toString(), d.bookId.toString(), d.chapter.toString(), d.verse.toString())
                )
            }
            val values = ContentValues().apply {
                put("version", delta.toVersion)
                put("checksum", checksum)
                put("size", size)
                put("installed_at", System.currentTimeMillis())
            }
            db.update("editions", values, "id=?", arrayOf(delta.translationId.toString()))
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    private fun bindVerse(st: android.database.sqlite.SQLiteStatement, tid: Int, v: PkgVerse) {
        st.clearBindings()
        st.bindLong(1, tid.toLong())
        st.bindLong(2, v.bookId.toLong())
        st.bindLong(3, v.chapter.toLong())
        st.bindLong(4, v.verse.toLong())
        st.bindString(5, v.text)
        st.bindString(6, v.originalText)
        st.bindString(7, if (v.footnotes.isEmpty()) "" else AppJson.encodeToString(footnoteListSerializer, v.footnotes))
        st.bindLong(8, v.verseEnd.toLong())
        st.bindString(9, AppJson.encodeToString(redTextSerializer, v.redText))
        st.executeInsert()
    }

    fun delete(id: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val args = arrayOf(id.toString())
            db.delete("verses", "translation_id=?", args)
            db.delete("books", "translation_id=?", args)
            db.delete("editions", "id=?", args)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- Lectura ----------

    fun editions(): List<Edition> = readableDatabase.rawQuery("SELECT * FROM editions ORDER BY name", null).use { c ->
        buildList { while (c.moveToNext()) add(readEdition(c)) }
    }

    fun edition(id: Int): Edition? =
        readableDatabase.rawQuery("SELECT * FROM editions WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) readEdition(c) else null
        }

    private fun readEdition(c: android.database.Cursor) = Edition(
        id = c.getInt(c.getColumnIndexOrThrow("id")),
        code = c.getString(c.getColumnIndexOrThrow("code")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        abbreviation = c.getString(c.getColumnIndexOrThrow("abbreviation")),
        language = c.getString(c.getColumnIndexOrThrow("language")),
        version = c.getInt(c.getColumnIndexOrThrow("version")),
        checksum = c.getString(c.getColumnIndexOrThrow("checksum")),
        size = c.getLong(c.getColumnIndexOrThrow("size")),
        hasOriginal = c.getInt(c.getColumnIndexOrThrow("has_original")) == 1,
        originalLanguage = c.getString(c.getColumnIndexOrThrow("original_language")),
        license = c.getString(c.getColumnIndexOrThrow("license")),
        installedAt = c.getLong(c.getColumnIndexOrThrow("installed_at")),
    )

    fun books(tid: Int): List<BookInfo> =
        readableDatabase.rawQuery("SELECT * FROM books WHERE translation_id=? ORDER BY number", arrayOf(tid.toString())).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    BookInfo(
                        id = c.getInt(1), number = c.getInt(2), testament = c.getString(3), abbreviation = c.getString(4),
                        nameEn = c.getString(5), nameKo = c.getString(6), chapters = c.getInt(7)
                    )
                )
            }
        }

    /** Capítulos que tienen texto en esta edición: libro -> capítulos. */
    fun availableChapters(tid: Int): Map<Int, Set<Int>> =
        readableDatabase.rawQuery(
            "SELECT book_id, chapter FROM verses WHERE translation_id=? GROUP BY book_id, chapter",
            arrayOf(tid.toString())
        ).use { c ->
            val map = HashMap<Int, MutableSet<Int>>()
            while (c.moveToNext()) map.getOrPut(c.getInt(0)) { sortedSetOf() }.add(c.getInt(1))
            map
        }

    fun chapter(tid: Int, book: Int, chapter: Int): List<Verse> = query(
        "SELECT book_id, chapter, verse, text, original, notes, verse_end, red_text FROM verses WHERE translation_id=? AND book_id=? AND chapter=? ORDER BY verse",
        arrayOf(tid.toString(), book.toString(), chapter.toString())
    )

    fun verse(tid: Int, ref: Ref): Verse? = query(
        "SELECT book_id, chapter, verse, text, original, notes, verse_end, red_text FROM verses WHERE translation_id=? AND book_id=? AND chapter=? AND verse<=? AND max(verse, verse_end)>=CAST(? AS INTEGER)",
        arrayOf(tid.toString(), ref.book.toString(), ref.chapter.toString(), ref.verse.toString(), ref.verse.toString())
    ).firstOrNull()

    fun search(tid: Int, text: String, includeOriginal: Boolean, books: IntRange, limit: Int = 500): List<Verse> {
        val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val originalClause = if (includeOriginal) " OR original LIKE ? ESCAPE '\\'" else ""
        val args = mutableListOf(tid.toString(), books.first.toString(), books.last.toString(), like)
        if (includeOriginal) args += like
        return query(
            "SELECT book_id, chapter, verse, text, original, notes, verse_end, red_text FROM verses " +
                "WHERE translation_id=? AND book_id BETWEEN ? AND ? AND (text LIKE ? ESCAPE '\\'$originalClause) " +
                "ORDER BY book_id, chapter, verse LIMIT $limit",
            args.toTypedArray()
        )
    }

    /** Un versículo distinto cada día, elegido de forma estable entre los disponibles. */
    fun dailyVerse(tid: Int, day: Long): Verse? {
        val count = readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM verses WHERE translation_id=? AND length(text) BETWEEN 40 AND 260",
            arrayOf(tid.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        if (count == 0L) return null
        val offset = ((day * 2654435761L) and 0x7fffffffL) % count
        return query(
            "SELECT book_id, chapter, verse, text, original, notes, verse_end, red_text FROM verses WHERE translation_id=? AND length(text) BETWEEN 40 AND 260 " +
                "ORDER BY book_id, chapter, verse LIMIT 1 OFFSET $offset",
            arrayOf(tid.toString())
        ).firstOrNull()
    }

    private fun query(sql: String, args: Array<String>): List<Verse> = readableDatabase.rawQuery(sql, args).use { c ->
        buildList {
            while (c.moveToNext()) {
                val notes = c.getString(5)
                add(
                    Verse(
                        bookId = c.getInt(0), chapter = c.getInt(1), verse = c.getInt(2),
                        text = c.getString(3), original = c.getString(4), verseEnd = c.getInt(6),
                        redText = runCatching { AppJson.decodeFromString(redTextSerializer, c.getString(7)) }.getOrDefault(emptyList()),
                        footnotes = if (notes.isNullOrBlank()) emptyList()
                        else runCatching { AppJson.decodeFromString(footnoteListSerializer, notes) }.getOrDefault(emptyList())
                    )
                )
            }
        }
    }
}
