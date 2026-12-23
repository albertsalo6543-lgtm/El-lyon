package com.bible.app

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var colorFilter by rememberSaveable { mutableStateOf(-1) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    val refs: List<Ref> = when (tab) {
        0 -> vm.bookmarks.map { it.ref }
        1 -> vm.highlights.filter { colorFilter < 0 || it.value == colorFilter }.keys.sorted()
        else -> vm.notes.values.sortedByDescending { it.updatedAt }.map { it.ref }
    }
    val verses by produceState(emptyMap<Ref, Verse>(), refs, vm.edition) { value = vm.versesFor(refs) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                AppTopBar(s.tabStudy) {
                    IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Filled.Search, s.search) }
                }
                TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("${s.bookmarks} (${vm.bookmarks.size})") })
                    Tab(tab == 1, { tab = 1 }, text = { Text("${s.highlights} (${vm.highlights.size})") })
                    Tab(tab == 2, { tab = 2 }, text = { Text("${s.notes} (${vm.notes.size})") })
                }
            }
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (tab == 1 && vm.highlights.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = colorFilter < 0, onClick = { colorFilter = -1 }, label = { Text(s.all) })
                    HighlightColors.indices.forEach { i ->
                        FilterChip(
                            selected = colorFilter == i, onClick = { colorFilter = i },
                            label = { Box(Modifier.size(16.dp).clip(CircleShape).background(HighlightColors[i])) },
                        )
                    }
                }
            }
            if (refs.isEmpty()) {
                when (tab) {
                    0 -> EmptyState(Icons.Filled.Bookmark, s.noBookmarksTitle, s.studyEmptyBody)
                    1 -> EmptyState(Icons.Filled.Highlight, s.noHighlightsTitle, s.studyEmptyBody)
                    else -> EmptyState(Icons.Filled.EditNote, s.noNotesTitle, s.studyEmptyBody)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(refs, key = { "${it.book}:${it.chapter}:${it.verse}" }) { ref ->
                        val v = verses[ref]
                        val highlight = vm.highlights[ref]
                        val note = vm.notes[ref]
                        Card(
                            Modifier.fillMaxWidth().clickable { vm.open(ref) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        ) {
                            Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
                                if (highlight != null) {
                                    Box(
                                        Modifier.padding(top = 4.dp).width(4.dp).height(40.dp).clip(CircleShape)
                                            .background(HighlightColors.getOrElse(highlight) { HighlightColors[0] })
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(vm.refLabel(listOf(ref)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        v?.let { cleanVerseText(it.text) } ?: s.notInEdition,
                                        fontFamily = FontFamily.Serif, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    if (tab == 2 && note != null) {
                                        Spacer(Modifier.height(8.dp))
                                        Row(verticalAlignment = Alignment.Top) {
                                            Icon(Icons.Filled.EditNote, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                                            Spacer(Modifier.width(6.dp))
                                            Text(note.body, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Text(
                                            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(note.updatedAt)),
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                when (tab) {
                                    0 -> IconButton(onClick = { vm.removeBookmark(ref) }) { Icon(Icons.Filled.Delete, s.delete) }
                                    1 -> IconButton(onClick = { vm.setHighlight(listOf(ref), null) }) { Icon(Icons.Filled.Delete, s.delete) }
                                    else -> IconButton(onClick = { editing = "${ref.book}:${ref.chapter}:${ref.verse}" }) {
                                        Icon(Icons.Filled.EditNote, s.edit)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (b, c, v) ->
        val ref = Ref(b, c, v)
        NoteDialog(
            title = vm.refLabel(listOf(ref)),
            initial = vm.notes[ref]?.body.orEmpty(),
            onDismiss = { editing = null },
            onSave = { vm.saveNote(ref, it); editing = null },
        )
    }
}
