package com.bible.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryBookIndex(vm: AppViewModel, onEditions: () -> Unit) {
    val s = LocalStrings.current
    var book by rememberSaveable { mutableIntStateOf(0) }
    val booksScroll = rememberLazyListState()
    val chaptersScroll = key(book) { rememberLazyListState() }
    val chapters = vm.available[book].orEmpty()
    val edition = vm.edition
    val backToBooks: (() -> Unit)? = if (book != 0) ({ book = 0 }) else null

    BackHandler(enabled = backToBooks != null) { book = 0 }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppTopBar(if (book == 0) s.tabLibrary else vm.bookName(book), onBack = backToBooks) {
                TextButton(onClick = onEditions) { Text(s.libraryEditions) }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                val columns = ((maxWidth.value + 4) / 50).toInt().coerceIn(3, 7)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = if (book == 0) booksScroll else chaptersScroll,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (edition != null) {
                        item {
                            Text(
                                edition.name,
                                modifier = Modifier.padding(bottom = 10.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (edition == null || (book != 0 && chapters.isEmpty())) {
                        item {
                            Text(
                                if (edition == null) s.noEditionBody else s.notInEdition,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (book == 0) {
                        indexHeading(s.oldTestament)
                        indexGrid(Canon.OT, columns) { id ->
                            IndexTile(
                                Canon.shortName(id, s.lang), vm.bookName(id),
                                available = !vm.available[id].isNullOrEmpty(), bookTile = true,
                                onClick = { book = id },
                            )
                        }
                        indexHeading(s.newTestament)
                        indexGrid(Canon.NT, columns) { id ->
                            IndexTile(
                                Canon.shortName(id, s.lang), vm.bookName(id),
                                available = !vm.available[id].isNullOrEmpty(), bookTile = true,
                                onClick = { book = id },
                            )
                        }
                    } else {
                        indexHeading(s.chaptersShort.replaceFirstChar { it.titlecase(s.locale) })
                        indexGrid(1..Canon.chapterCount(book), columns) { chapter ->
                            IndexTile(
                                chapter.toString(), "${vm.bookName(book)} $chapter",
                                available = chapter in chapters, bookTile = false,
                                selected = vm.book == book && vm.chapter == chapter,
                                onClick = { vm.openChapter(book, chapter) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.indexHeading(label: String) {
    item {
        Text(label, Modifier.padding(top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)
    }
}

private fun LazyListScope.indexGrid(values: IntRange, columns: Int, tile: @Composable (Int) -> Unit) {
    items(values.chunked(columns)) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (number in row) Box(Modifier.weight(1f)) { tile(number) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun IndexTile(
    label: String,
    description: String,
    available: Boolean,
    bookTile: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val s = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val highlighted = available && (bookTile || selected)
    Surface(
        onClick = onClick,
        enabled = true,
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = if (available) description else "$description. ${s.notInEdition}" },
        shape = RoundedCornerShape(3.dp),
        border = if (highlighted) null else BorderStroke(1.dp, colors.outlineVariant),
        color = when {
            highlighted -> colors.primary
            available -> colors.surface
            else -> colors.surfaceContainerLow
        },
        contentColor = when {
            highlighted -> colors.onPrimary
            available -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, Modifier.clearAndSetSemantics { }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
