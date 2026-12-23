package com.bible.reader

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

@Composable
fun LibraryScreen(model: BibleModel) {
    val palette = model.palette
    Column(
        Modifier
            .fillMaxSize()
            .background(palette.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(28.dp))
        Text("Biblia", color = palette.ink, fontSize = 40.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
        Text("Texto original y traducción", color = palette.original, fontSize = 16.sp)
        model.notice?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = palette.accent, fontSize = 15.sp)
        }
        model.updateMessage?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = palette.accent, fontSize = 15.sp)
        }
        Spacer(Modifier.height(22.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (model.study.recent.isNotEmpty()) {
                item(key = "recent-title") {
                    Text("Reciente", color = palette.verse, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
                items(model.study.recent.take(5), key = { "recent-${it.translationId}-${it.bookId}-${it.chapter}" }) { place ->
                    PlaceRow(model, place, withVerse = false)
                }
            }
            if (model.study.bookmarks.isNotEmpty()) {
                item(key = "bookmark-title") {
                    Text("Separadores", color = palette.verse, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                }
                items(model.study.bookmarks.take(8), key = { "mark-${it.translationId}-${it.bookId}-${it.chapter}-${it.verse}" }) { place ->
                    PlaceRow(model, place, withVerse = true)
                }
            }
            item(key = "editions-title") {
                Text("Ediciones", color = palette.verse, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            }
            items(model.shelf(), key = { it.id }) { item ->
                val local = model.library[item.id]
                val state = model.busy[item.id]
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.width(64.dp).height(84.dp).background(palette.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(item.abbreviation.ifBlank { item.code }.take(4), color = palette.paper, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, color = palette.ink, fontSize = 18.sp)
                        Text(
                            buildString {
                                append(if (item.language == "ko") "Coreano" else item.language.ifBlank { "Edición" })
                                if (item.version > 0) append(" · versión ${item.version}")
                                append(sizeLabel(item.size))
                            },
                            color = palette.original,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        val label = when {
                            state != null -> state
                            local == null -> "Descargar"
                            item.version > local.version -> "Actualizar"
                            else -> "Abrir"
                        }
                        Text(
                            label,
                            color = palette.accent,
                            fontSize = 16.sp,
                            modifier = Modifier.clickable(enabled = state == null) {
                                if (local != null && item.version <= local.version) model.open(item.id)
                                else model.download(item)
                            }
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
            }
        }
        Text("Servidor", color = palette.original, fontSize = 13.sp)
        BasicTextField(
            value = model.apiBase,
            onValueChange = { model.apiBase = it },
            textStyle = TextStyle(color = palette.ink, fontSize = 16.sp),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            singleLine = true
        )
        Text(
            "Guardar",
            color = palette.accent,
            fontSize = 16.sp,
            modifier = Modifier.padding(bottom = 8.dp).clickable { model.saveServer() }
        )
        val context = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(bottom = 18.dp)) {
            if (model.termsUrl.isNotBlank()) {
                Text("Términos", color = palette.accent, fontSize = 14.sp, modifier = Modifier.clickable { openLink(context, model.termsUrl) })
            }
            if (model.privacyUrl.isNotBlank()) {
                Text("Privacidad", color = palette.accent, fontSize = 14.sp, modifier = Modifier.clickable { openLink(context, model.privacyUrl) })
            }
        }
    }
}

@Composable
private fun PlaceRow(model: BibleModel, place: Place, withVerse: Boolean) {
    val palette = model.palette
    val edition = model.library[place.translationId]
    val book = edition?.books?.firstOrNull { it.id == place.bookId }
    val name = book?.nameKo?.ifBlank { book.nameEn } ?: "Capítulo"
    val label = if (withVerse) "$name ${place.chapter}:${place.verse}" else "$name ${place.chapter}"
    Text(
        label,
        color = palette.ink,
        fontSize = 17.sp,
        modifier = Modifier.fillMaxWidth().clickable {
            if (edition != null) model.openAt(place.translationId, place.bookId, place.chapter, if (withVerse) place.verse else 0)
        }.padding(vertical = 8.dp)
    )
}

@Composable
fun ReaderScreen(model: BibleModel) {
    val palette = model.palette
    val pack = model.edition
    if (pack == null) {
        Column(Modifier.fillMaxSize().background(model.palette.paper).padding(24.dp)) {
            Text("La edición no está en el dispositivo.", color = model.palette.ink, fontSize = 18.sp)
            Text("Volver", color = model.palette.accent, modifier = Modifier.padding(top = 16.dp).clickable { model.close() }, fontSize = 16.sp)
        }
        return
    }
    val book = pack.books.firstOrNull { it.id == model.bookId }
    Box(Modifier.fillMaxSize().background(palette.paper)) {
        when {
            model.picker -> BookPicker(model)
            model.searching -> SearchScreen(model)
            else -> ChapterView(model, pack, book)
        }
        if (model.appearance) AppearanceSheet(model)
        model.note?.let { note -> NoteSheet(note, palette) { model.note = null } }
    }
}

@Composable
private fun ChapterView(model: BibleModel, pack: BiblePackage, book: PackageBook?) {
    val palette = model.palette
    val verses = pack.verses.filter { it.bookId == model.bookId && it.chapter == model.chapter }
        .sortedBy { it.verse }
    val listState = rememberLazyListState()
    LaunchedEffect(model.bookId, model.chapter, model.selectedVerse) {
        val selected = model.selectedVerse ?: return@LaunchedEffect
        val index = verses.indexOfFirst { it.verse == selected }
        if (index >= 0) listState.animateScrollToItem(index + 1)
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Cerrar", color = palette.accent, modifier = Modifier.clickable { model.close() }.padding(10.dp), fontSize = 16.sp)
            Text(
                "${book?.nameKo ?: ""} ${model.chapter}",
                color = palette.ink,
                fontSize = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clickable { model.picker = true }
            )
            Text("Aa", color = palette.accent, fontFamily = FontFamily.Serif, fontSize = 18.sp, modifier = Modifier.clickable { model.appearance = true }.padding(10.dp))
            Text("Buscar", color = palette.accent, fontSize = 16.sp, modifier = Modifier.clickable { model.searching = true }.padding(10.dp))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .pointerInput(model.bookId, model.chapter) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalX = 0f
                        var totalY = 0f
                        var horizontal = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val delta = change.positionChange()
                            totalX += delta.x
                            totalY += delta.y
                            if (!horizontal && abs(totalX) > 64f && abs(totalX) > abs(totalY) * 1.6f) horizontal = true
                            if (horizontal) change.consume()
                        }
                        if (horizontal && abs(totalX) > 140f) model.step(totalX < 0f)
                    }
                },
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)
        ) {
            item(key = "heading") {
                Text(book?.nameKo ?: "", color = palette.original, fontSize = 15.sp)
                Text(
                    model.chapter.toString(),
                    color = palette.ink,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Light,
                    fontSize = 64.sp,
                    lineHeight = 68.sp
                )
                if (verses.isEmpty()) {
                    Text("Este capítulo todavía no está en la edición.", color = palette.original, fontSize = 17.sp, modifier = Modifier.padding(bottom = 24.dp))
                }
            }
            items(verses, key = { it.verse }) { verse ->
                VerseBlock(verse, model)
            }
        }
        val selected = model.selectedVerse
        if (selected != null) {
            SelectionBar(model, selected)
        }
        Row(
            Modifier.fillMaxWidth().background(palette.chrome).navigationBarsPadding().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", color = palette.accent, fontSize = 32.sp, modifier = Modifier.clickable { model.step(false) }.padding(horizontal = 28.dp))
            Text("Libros", color = palette.accent, fontSize = 16.sp, modifier = Modifier.clickable { model.picker = true }.padding(12.dp))
            Text("›", color = palette.accent, fontSize = 32.sp, modifier = Modifier.clickable { model.step(true) }.padding(horizontal = 28.dp))
        }
    }
}

@Composable
private fun SelectionBar(model: BibleModel, verse: Int) {
    val palette = model.palette
    val clipboard = LocalClipboardManager.current
    var copied by remember(verse) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(palette.chrome).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        listOf("amarillo", "azul", "verde").forEach { color ->
            val active = model.highlightColor(verse) == color
            Box(
                Modifier
                    .size(if (active) 26.dp else 22.dp)
                    .clip(CircleShape)
                    .background(swatch(color))
                    .then(if (active) Modifier.border(2.dp, palette.ink, CircleShape) else Modifier)
                    .clickable { model.highlight(verse, color) }
            )
        }
        Text(
            if (model.bookmarked(verse)) "Quitar" else "Separador",
            color = palette.accent,
            fontSize = 15.sp,
            modifier = Modifier.clickable { model.toggleBookmark(verse) }
        )
        Text(
            if (copied) "Copiado" else "Copiar",
            color = palette.accent,
            fontSize = 15.sp,
            modifier = Modifier.clickable {
                clipboard.setText(AnnotatedString(model.verseText(verse)))
                copied = true
            }
        )
    }
}

@Composable
private fun VerseBlock(verse: PackageVerse, model: BibleModel) {
    val palette = model.palette
    val selected = model.selectedVerse == verse.verse
    val marked = model.bookmarked(verse.verse)
    val wash = model.highlightColor(verse.verse)?.let { swatch(it, palette.dark) }
        ?: if (selected) palette.wash else palette.paper
    Row(
        Modifier
            .fillMaxWidth()
            .background(wash)
            .clickable { model.selectedVerse = if (selected) null else verse.verse }
            .padding(vertical = 8.dp)
    ) {
        Column(Modifier.width(32.dp).padding(top = 4.dp), horizontalAlignment = Alignment.End) {
            Text(
                verse.verse.toString(),
                color = palette.verse,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End
            )
            if (marked) {
                Text("●", color = palette.accent, fontSize = 10.sp, textAlign = TextAlign.End)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            if (verse.originalText.isNotBlank()) {
                Scripture(
                    verse.originalText,
                    fontSize = model.fontSp * 0.92f,
                    color = palette.original,
                    accent = palette.accent,
                    rtl = isHebrew(verse.originalText),
                    onNote = { number -> model.note = verse.footnotes.firstOrNull { it.number == number } }
                )
            }
            if (verse.text.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Scripture(
                    verse.text,
                    fontSize = model.fontSp,
                    color = palette.ink,
                    accent = palette.accent,
                    rtl = false,
                    onNote = { number -> model.note = verse.footnotes.firstOrNull { it.number == number } }
                )
            }
        }
    }
}

@Composable
private fun Scripture(
    raw: String,
    fontSize: Float,
    color: androidx.compose.ui.graphics.Color,
    accent: androidx.compose.ui.graphics.Color,
    rtl: Boolean,
    onNote: (Int) -> Unit
) {
    val annotated = remember(raw, fontSize, color, accent) {
        buildAnnotatedString {
            for (piece in pieces(raw)) {
                if (piece.note == null) append(piece.text)
                else {
                    pushStringAnnotation("fn", piece.note.toString())
                    withStyle(SpanStyle(color = accent, fontSize = (fontSize * 0.72f).sp, baselineShift = BaselineShift.Superscript)) {
                        append(piece.note.toString())
                    }
                    pop()
                }
            }
        }
    }
    ClickableText(
        text = annotated,
        style = TextStyle(
            color = color,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.6f).sp,
            textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr,
            textAlign = if (rtl) TextAlign.Right else TextAlign.Start
        ),
        onClick = { offset ->
            annotated.getStringAnnotations("fn", offset, offset).firstOrNull()?.let { onNote(it.item.toInt()) }
        }
    )
}

@Composable
private fun BookPicker(model: BibleModel) {
    val palette = model.palette
    val books = model.edition?.books.orEmpty().sortedBy { it.number }
    var chosen by remember { mutableStateOf<PackageBook?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (chosen == null) "Cerrar" else "Libros",
                color = palette.accent,
                modifier = Modifier.clickable { if (chosen == null) model.picker = false else chosen = null }.padding(12.dp)
            )
            Text(chosen?.nameKo ?: "Libros", color = palette.ink, fontSize = 18.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Spacer(Modifier.width(64.dp))
        }
        if (chosen == null) {
            LazyColumn(Modifier.fillMaxSize()) {
                val groups = listOf("OT" to "Antiguo Testamento", "NT" to "Nuevo Testamento")
                groups.forEach { (code, title) ->
                    item(key = title) {
                        Text(title, color = palette.verse, fontSize = 15.sp, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp))
                    }
                    items(books.filter { it.testament == code }, key = { it.id }) { book ->
                        val here = book.id == model.bookId
                        Text(
                            book.nameKo.ifBlank { book.nameEn },
                            color = if (here) palette.accent else palette.ink,
                            fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 18.sp,
                            modifier = Modifier.fillMaxWidth().clickable { chosen = book }.padding(horizontal = 22.dp, vertical = 13.dp)
                        )
                    }
                }
            }
        } else {
            val book = chosen!!
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items((1..book.chaptersCount.coerceAtLeast(1)).toList()) { number ->
                    val here = book.id == model.bookId && number == model.chapter
                    Box(
                        Modifier.height(52.dp).background(if (here) palette.wash else palette.paper).clickable { model.go(book.id, number) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(number.toString(), color = if (here) palette.accent else palette.ink, fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(model: BibleModel) {
    val palette = model.palette
    val books = model.edition?.books.orEmpty().associateBy { it.id }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Cerrar", color = palette.accent, modifier = Modifier.clickable { model.searching = false; model.query = "" }.padding(end = 12.dp))
            BasicTextField(
                value = model.query,
                onValueChange = { model.query = it },
                textStyle = TextStyle(color = palette.ink, fontSize = 18.sp),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.weight(1f),
                singleLine = true,
                decorationBox = { inner ->
                    if (model.query.isEmpty()) Text("Buscar en esta edición", color = palette.original, fontSize = 18.sp)
                    inner()
                }
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(model.hits(), key = { "${it.bookId}-${it.chapter}-${it.verse}" }) { verse ->
                val name = books[verse.bookId]?.nameKo ?: ""
                Column(
                    Modifier.fillMaxWidth().clickable { model.go(verse.bookId, verse.chapter); model.selectedVerse = verse.verse }.padding(vertical = 12.dp)
                ) {
                    Text("$name ${verse.chapter}:${verse.verse}", color = palette.verse, fontSize = 14.sp)
                    Text(plain(verse.originalText), color = palette.original, fontSize = 15.sp, maxLines = 1)
                    Text(plain(verse.text), color = palette.ink, fontSize = 16.sp, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun AppearanceSheet(model: BibleModel) {
    val palette = model.palette
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f)).clickable { model.appearance = false })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(palette.paper).navigationBarsPadding().padding(22.dp)
        ) {
            Text("Lectura", color = palette.ink, fontSize = 18.sp)
            Slider(value = model.fontSp, onValueChange = { model.setFont(it) }, valueRange = 16f..30f)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                listOf("claro" to "Claro", "sepia" to "Sepia", "noche" to "Noche").forEach { (id, label) ->
                    Text(
                        label,
                        color = if (model.themeName == id) palette.accent else palette.original,
                        fontSize = 16.sp,
                        modifier = Modifier.clickable { model.setTheme(id) }.padding(vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteSheet(note: PackageFootnote, palette: ReadPalette, onClose: () -> Unit) {
    val rtl = note.lang == "he" || isHebrew(note.content)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f)).clickable { onClose() })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 360.dp).background(palette.paper).navigationBarsPadding().verticalScroll(rememberScrollState()).padding(22.dp)
        ) {
            Text("Nota ${note.number}", color = palette.verse, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                note.content,
                color = palette.ink,
                fontSize = 18.sp,
                lineHeight = 28.sp,
                textAlign = if (rtl) TextAlign.Right else TextAlign.Start
            )
        }
    }
}

private fun isHebrew(text: String): Boolean = text.any { it in '\u0590'..'\u05FF' || it in '\u0700'..'\u074F' }

private fun swatch(name: String, dark: Boolean = false): Color = when (name) {
    "amarillo" -> if (dark) Color(0xFF5C5330) else Color(0xFFF6E7A8)
    "azul" -> if (dark) Color(0xFF24384A) else Color(0xFFD6E6F2)
    "verde" -> if (dark) Color(0xFF24382C) else Color(0xFFD7EBD4)
    else -> Color.Transparent
}

private fun openLink(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private fun sizeLabel(size: Long): String = when {
    size <= 0L -> ""
    size < 1024 * 1024 -> " · ${size / 1024} KB"
    else -> " · ${size / (1024 * 1024)} MB"
}
