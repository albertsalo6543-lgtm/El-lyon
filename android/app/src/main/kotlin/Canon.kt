package com.bible.app

/** Canon de 66 libros: capítulos y nombres por idioma de interfaz. El id del libro coincide con su número. */
object Canon {
    val chapters = intArrayOf(
        50, 40, 27, 36, 34, 24, 21, 4, 31, 24, 22, 25, 29, 36, 10, 13, 10, 42, 150, 31,
        12, 8, 66, 52, 5, 48, 12, 14, 3, 9, 1, 4, 7, 3, 3, 3, 2, 14, 4,
        28, 16, 24, 21, 28, 16, 16, 13, 6, 6, 4, 4, 5, 3, 6, 4, 3, 1, 13, 5, 5, 3, 5, 1, 1, 1, 22
    )
    val OT = 1..39
    val NT = 40..66
    val totalChapters: Int = chapters.sum()
    val otChapters: Int = OT.sumOf { chapters[it - 1] }
    val ntChapters: Int = NT.sumOf { chapters[it - 1] }

    fun chapterCount(book: Int): Int = chapters.getOrElse(book - 1) { 0 }

    private val verseCounts = arrayOf(
        intArrayOf(31,25,24,26,32,22,24,22,29,32,32,20,18,24,21,16,27,33,38,18,34,24,20,67,34,35,46,22,35,43,55,32,20,31,29,43,36,30,23,23,57,38,34,34,28,34,31,22,33,26),
        intArrayOf(22,25,22,31,23,30,25,32,35,29,10,51,22,31,27,36,16,27,25,26,36,31,33,18,40,37,21,43,46,38,18,35,23,35,35,38,29,31,43,38),
        intArrayOf(17,16,17,35,19,30,38,36,24,20,47,8,59,57,33,34,16,30,37,27,24,33,44,23,55,46,34),
        intArrayOf(54,34,51,49,31,27,89,26,23,36,35,16,33,45,41,50,13,32,22,29,35,41,30,25,18,65,23,31,40,16,54,42,56,29,34,13),
        intArrayOf(46,37,29,49,33,25,26,20,29,22,32,32,18,29,23,22,20,22,21,20,23,30,25,22,19,19,26,68,29,20,30,52,29,12),
        intArrayOf(18,24,17,24,15,27,26,35,27,43,23,24,33,15,63,10,18,28,51,9,45,34,16,33),
        intArrayOf(36,23,31,24,31,40,25,35,57,18,40,15,25,20,20,31,13,31,30,48,25),
        intArrayOf(22,23,18,22),
        intArrayOf(28,36,21,22,12,21,17,22,27,27,15,25,23,52,35,23,58,30,24,42,15,23,29,22,44,25,12,25,11,31,13),
        intArrayOf(27,32,39,12,25,23,29,18,13,19,27,31,39,33,37,23,29,33,43,26,22,51,39,25),
        intArrayOf(53,46,28,34,18,38,51,66,28,29,43,33,34,31,34,34,24,46,21,43,29,53),
        intArrayOf(18,25,27,44,27,33,20,29,37,36,21,21,25,29,38,20,41,37,37,21,26,20,37,20,30),
        intArrayOf(54,55,24,43,26,81,40,40,44,14,47,40,14,17,29,43,27,17,19,8,30,19,32,31,31,32,34,21,30),
        intArrayOf(17,18,17,22,14,42,22,18,31,19,23,16,22,15,19,14,19,34,11,37,20,12,21,27,28,23,9,27,36,27,21,33,25,33,27,23),
        intArrayOf(11,70,13,24,17,22,28,36,15,44),
        intArrayOf(11,20,32,23,19,19,73,18,38,39,36,47,31),
        intArrayOf(22,23,15,17,14,14,10,17,32,3),
        intArrayOf(22,13,26,21,27,30,21,22,35,22,20,25,28,22,35,22,16,21,29,29,34,30,17,25,6,14,23,28,25,31,40,22,33,37,16,33,24,41,30,24,34,17),
        intArrayOf(6,12,8,8,12,10,17,9,20,18,7,8,6,7,5,11,15,50,14,9,13,31,6,10,22,12,14,9,11,12,24,11,22,22,28,12,40,22,13,17,13,11,5,26,17,11,9,14,20,23,19,9,6,7,23,13,11,11,17,12,8,12,11,10,13,20,7,35,36,5,24,20,28,23,10,12,20,72,13,19,16,8,18,12,13,17,7,18,52,17,16,15,5,23,11,13,12,9,9,5,8,28,22,35,45,48,43,13,31,7,10,10,9,8,18,19,2,29,176,7,8,9,4,8,5,6,5,6,8,8,3,18,3,3,21,26,9,8,24,13,10,7,12,15,21,10,20,14,9,6),
        intArrayOf(33,22,35,27,23,35,27,36,18,32,31,28,25,35,33,33,28,24,29,30,31,29,35,34,28,28,27,28,27,33,31),
        intArrayOf(18,26,22,16,20,12,29,17,18,20,10,14),
        intArrayOf(17,17,11,16,16,13,13,14),
        intArrayOf(31,22,26,6,30,13,25,22,21,34,16,6,22,32,9,14,14,7,25,6,17,25,18,23,12,21,13,29,24,33,9,20,24,17,10,22,38,22,8,31,29,25,28,28,25,13,15,22,26,11,23,15,12,17,13,12,21,14,21,22,11,12,19,12,25,24),
        intArrayOf(19,37,25,31,31,30,34,22,26,25,23,17,27,22,21,21,27,23,15,18,14,30,40,10,38,24,22,17,32,24,40,44,26,22,19,32,21,28,18,16,18,22,13,30,5,28,7,47,39,46,64,34),
        intArrayOf(22,22,66,22,22),
        intArrayOf(28,10,27,17,17,14,27,18,11,22,25,28,23,23,8,63,24,32,14,49,32,31,49,27,17,21,36,26,21,26,18,32,33,31,15,38,28,23,29,49,26,20,27,31,25,24,23,35),
        intArrayOf(21,49,30,37,31,28,28,27,27,21,45,13),
        intArrayOf(11,23,5,19,15,11,16,14,17,15,12,14,16,9),
        intArrayOf(20,32,21),
        intArrayOf(15,16,15,13,27,14,17,14,15),
        intArrayOf(21),
        intArrayOf(17,10,10,11),
        intArrayOf(16,13,12,13,15,16,20),
        intArrayOf(15,13,19),
        intArrayOf(17,20,19),
        intArrayOf(18,15,20),
        intArrayOf(15,23),
        intArrayOf(21,13,10,14,11,15,14,23,17,12,17,14,9,21),
        intArrayOf(14,17,18,6),
        intArrayOf(25,23,17,25,48,34,29,34,38,42,30,50,58,36,39,28,27,35,30,34,46,46,39,51,46,75,66,20),
        intArrayOf(45,28,35,41,43,56,37,38,50,52,33,44,37,72,47,20),
        intArrayOf(80,52,38,44,39,49,50,56,62,42,54,59,35,35,32,31,37,43,48,47,38,71,56,53),
        intArrayOf(51,25,36,54,47,71,53,59,41,42,57,50,38,31,27,33,26,40,42,31,25),
        intArrayOf(26,47,26,37,42,15,60,40,43,48,30,25,52,28,41,40,34,28,41,38,40,30,35,27,27,32,44,31),
        intArrayOf(32,29,31,25,21,23,25,39,33,21,36,21,14,23,33,27),
        intArrayOf(31,16,23,21,13,20,40,13,27,33,34,31,13,40,58,24),
        intArrayOf(24,17,18,18,21,18,16,24,15,18,33,21,14),
        intArrayOf(24,21,29,31,26,18),
        intArrayOf(23,22,21,32,33,24),
        intArrayOf(30,30,21,23),
        intArrayOf(29,23,25,18),
        intArrayOf(10,20,13,18,28),
        intArrayOf(12,17,18),
        intArrayOf(20,15,16,16,25,21),
        intArrayOf(18,26,17,22),
        intArrayOf(16,15,15),
        intArrayOf(25),
        intArrayOf(14,18,19,16,14,20,28,13,28,39,40,29,25),
        intArrayOf(27,26,18,17,20),
        intArrayOf(25,25,22,19,14),
        intArrayOf(21,22,18),
        intArrayOf(10,29,24,21,21),
        intArrayOf(13),
        intArrayOf(14),
        intArrayOf(25),
        intArrayOf(20,29,22,11,14,17,17,13,21,11,19,17,18,20,8,21,18,24,21,15,27,21)
    )

    fun expectedVerses(book: Int, chapter: Int): Int = verseCounts.getOrNull(book - 1)?.getOrNull(chapter - 1) ?: 0

    private val es = listOf(
        "Génesis", "Éxodo", "Levítico", "Números", "Deuteronomio", "Josué", "Jueces", "Rut", "1 Samuel", "2 Samuel",
        "1 Reyes", "2 Reyes", "1 Crónicas", "2 Crónicas", "Esdras", "Nehemías", "Ester", "Job", "Salmos", "Proverbios",
        "Eclesiastés", "Cantares", "Isaías", "Jeremías", "Lamentaciones", "Ezequiel", "Daniel", "Oseas", "Joel", "Amós",
        "Abdías", "Jonás", "Miqueas", "Nahúm", "Habacuc", "Sofonías", "Hageo", "Zacarías", "Malaquías",
        "Mateo", "Marcos", "Lucas", "Juan", "Hechos", "Romanos", "1 Corintios", "2 Corintios", "Gálatas", "Efesios",
        "Filipenses", "Colosenses", "1 Tesalonicenses", "2 Tesalonicenses", "1 Timoteo", "2 Timoteo", "Tito", "Filemón",
        "Hebreos", "Santiago", "1 Pedro", "2 Pedro", "1 Juan", "2 Juan", "3 Juan", "Judas", "Apocalipsis"
    )
    private val en = listOf(
        "Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy", "Joshua", "Judges", "Ruth", "1 Samuel", "2 Samuel",
        "1 Kings", "2 Kings", "1 Chronicles", "2 Chronicles", "Ezra", "Nehemiah", "Esther", "Job", "Psalms", "Proverbs",
        "Ecclesiastes", "Song of Songs", "Isaiah", "Jeremiah", "Lamentations", "Ezekiel", "Daniel", "Hosea", "Joel", "Amos",
        "Obadiah", "Jonah", "Micah", "Nahum", "Habakkuk", "Zephaniah", "Haggai", "Zechariah", "Malachi",
        "Matthew", "Mark", "Luke", "John", "Acts", "Romans", "1 Corinthians", "2 Corinthians", "Galatians", "Ephesians",
        "Philippians", "Colossians", "1 Thessalonians", "2 Thessalonians", "1 Timothy", "2 Timothy", "Titus", "Philemon",
        "Hebrews", "James", "1 Peter", "2 Peter", "1 John", "2 John", "3 John", "Jude", "Revelation"
    )
    private val ko = listOf(
        "창세기", "출애굽기", "레위기", "민수기", "신명기", "여호수아", "사사기", "룻기", "사무엘상", "사무엘하",
        "열왕기상", "열왕기하", "역대상", "역대하", "에스라", "느헤미야", "에스더", "욥기", "시편", "잠언",
        "전도서", "아가", "이사야", "예레미야", "예레미야애가", "에스겔", "다니엘", "호세아", "요엘", "아모스",
        "오바댜", "요나", "미가", "나훔", "하박국", "스바냐", "학개", "스가랴", "말라기",
        "마태복음", "마가복음", "누가복음", "요한복음", "사도행전", "로마서", "고린도전서", "고린도후서", "갈라디아서", "에베소서",
        "빌립보서", "골로새서", "데살로니가전서", "데살로니가후서", "디모데전서", "디모데후서", "디도서", "빌레몬서",
        "히브리서", "야고보서", "베드로전서", "베드로후서", "요한일서", "요한이서", "요한삼서", "유다서", "요한계시록"
    )

    fun name(book: Int, lang: String): String {
        val list = when (lang) { "en" -> en; "ko" -> ko; else -> es }
        return list.getOrElse(book - 1) { "#$book" }
    }

    private val esShort = "Gé Éx Le Nú Dt Jos Jue Rut 1Sa 2Sa 1Re 2Re 1Cr 2Cr Esd Ne Est Job Sl Pr Ec Can Is Jer Lam Eze Da Os Joe Am Abd Jon Miq Na Hab Sof Ag Zac Mal Mt Mr Lu Jn Hch Ro 1Co 2Co Gál Ef Flp Col 1Te 2Te 1Ti 2Ti Tit Flm Heb Snt 1Pe 2Pe 1Jn 2Jn 3Jn Jud Ap".split(' ')
    private val enShort = "Ge Ex Le Nu De Jos Jdg Ru 1Sa 2Sa 1Ki 2Ki 1Ch 2Ch Ezr Ne Est Job Ps Pr Ec So Isa Jer La Eze Da Ho Joe Am Ob Jon Mic Na Hab Zep Hag Zec Mal Mt Mk Lu Jn Ac Ro 1Co 2Co Ga Eph Php Col 1Th 2Th 1Ti 2Ti Tit Phm Heb Jas 1Pe 2Pe 1Jn 2Jn 3Jn Jude Re".split(' ')
    private val koShort = "창 출 레 민 신 수 삿 룻 삼상 삼하 왕상 왕하 대상 대하 스 느 에 욥 시 잠 전 아 사 렘 애 겔 단 호 욜 암 옵 욘 미 나 합 습 학 슥 말 마 막 눅 요 행 롬 고전 고후 갈 엡 빌 골 살전 살후 딤전 딤후 딛 몬 히 약 벧전 벧후 요일 요이 요삼 유 계".split(' ')

    fun shortName(book: Int, lang: String): String =
        (when (lang) { "en" -> enShort; "ko" -> koShort; else -> esShort })
            .getOrElse(book - 1) { name(book, lang) }

    /** Clave compacta de capítulo: libro * 1000 + capítulo. */
    fun key(book: Int, chapter: Int) = book * 1000 + chapter
    fun bookOf(key: Int) = key / 1000
    fun chapterOf(key: Int) = key % 1000

    /** Todos los capítulos de los libros indicados, en orden canónico. */
    fun sequence(books: List<Int>): List<Int> = books.flatMap { b -> (1..chapterCount(b)).map { key(b, it) } }
}

/** Planes de lectura. El avance sale de los capítulos marcados como leídos. */
enum class ReadingPlan(val id: String, val books: List<Int>, val days: Int) {
    BIBLE_YEAR("bible365", (1..66).toList(), 365),
    NT_90("nt90", (40..66).toList(), 90),
    GOSPELS_30("gospels30", (40..43).toList(), 30),
    PSALMS_PROVERBS("psapro60", listOf(19, 20), 60);

    val sequence: List<Int> by lazy { Canon.sequence(books) }
    val perDay: Int get() = (sequence.size + days - 1) / days

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}
