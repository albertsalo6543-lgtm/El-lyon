package com.bible.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatColorReset
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private val markerRegex = Regex("""\{\{fn:(\d+)\}\}""")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    val edition = vm.edition
    if (edition == null) {
        Scaffold(topBar = { AppTopBar(s.tabRead) }) { inner ->
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                EmptyState(
                    Icons.AutoMirrored.Filled.LibraryBooks, s.noEditionTitle, s.noEditionBody,
                    actionLabel = s.openLibrary, onAction = { vm.go(Screen.Library) },
                )
            }
        }
        return
    }

    val settings = vm.settings
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val chapterKey = Canon.key(vm.book, vm.chapter)
    var selected by remember(chapterKey) { mutableStateOf(setOf<Ref>()) }
    var showPicker by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }
    var editionMenu by remember { mutableStateOf(false) }
    var footnote by remember { mutableStateOf<PkgFootnote?>(null) }
    var noteFor by remember { mutableStateOf<Ref?>(null) }
    val context = LocalContext.current

    // Ir al versículo pedido cuando cambia el capítulo.
    LaunchedEffect(vm.verses, vm.pendingScroll) {
        if (vm.pendingScroll && vm.verses.isNotEmpty()) {
            val f = vm.focusVerse
            val index = if (f != null) vm.verses.indexOfFirst { f in it.verse..maxOf(it.verse, it.verseEnd) }.takeIf { it >= 0 }?.plus(1) ?: 0 else 0
            listState.scrollToItem(index)
            vm.pendingScroll = false
        }
    }

    // Guardar la posición mientras se lee.
    LaunchedEffect(listState, chapterKey) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collectLatest { index ->
                delay(1200)
                vm.verses.getOrNull((index - 1).coerceAtLeast(0))?.let { vm.saveVisibleVerse(it.verse) }
            }
    }

    // Marcar como leído al llegar al final, si el lector pasó un rato en el capítulo.
    val atEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 2 && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 1
        }
    }
    LaunchedEffect(atEnd, chapterKey) {
        if (atEnd && settings.autoMarkRead && vm.verses.isNotEmpty() && !vm.isRead(vm.book, vm.chapter)) {
            val elapsed = System.currentTimeMillis() - vm.chapterOpenedAt
            delay((20_000L - elapsed).coerceAtLeast(1_500L))
            vm.setRead(vm.book, vm.chapter, true)
        }
    }

    // Tiempo de lectura: suma mientras la pantalla está visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(15_000)
                vm.addReadingSeconds(15)
            }
        }
    }

    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val progress by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total <= 1) 0f else {
                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                (last + 1).toFloat() / total
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        Row(
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClickLabel = s.chooseBook) { showPicker = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("${vm.bookName(vm.book)} ${vm.chapter}", style = MaterialTheme.typography.titleLarge, maxLines = 1)
                                Text(edition.shortName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Filled.ExpandMore, null)
                        }
                    },
                    actions = {
                        if (vm.editions.size > 1) {
                            Box {
                                IconButton(onClick = { editionMenu = true }) { Icon(Icons.Filled.Translate, s.changeEdition) }
                                DropdownMenu(expanded = editionMenu, onDismissRequest = { editionMenu = false }) {
                                    vm.editions.forEach { e ->
                                        DropdownMenuItem(
                                            text = { Text(e.name) },
                                            onClick = { editionMenu = false; vm.selectEdition(e.id, navigate = false) },
                                            leadingIcon = if (e.id == edition.id) { { Icon(Icons.Filled.Check, null) } } else null,
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Filled.Search, s.search) }
                        IconButton(onClick = { showText = true }) { Icon(Icons.Filled.FormatSize, s.textSettings) }
                    },
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    trackColor = Color.Transparent,
                    drawStopIndicator = {},
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = selected.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                SelectionBar(
                    vm = vm,
                    selected = selected.toList(),
                    onClear = { selected = emptySet() },
                    onNote = { noteFor = it },
                    onCopy = {
                        val text = vm.shareText(selected.toList())
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText(vm.refLabel(selected.toList()), text))
                        vm.message = s.copied
                        selected = emptySet()
                    },
                    onShare = {
                        val text = vm.shareText(selected.toList())
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                        }, s.share))
                        selected = emptySet()
                    },
                )
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.TopCenter) {
            if (vm.verses.isEmpty() && !vm.chapterLoading) {
                EmptyState(
                    Icons.Filled.AutoStories, s.chapterMissingTitle, s.chapterMissingBody,
                    actionLabel = s.chooseBook, onAction = { showPicker = true },
                )
            } else {
                val highlights = vm.highlights
                val bookmarks = vm.bookmarkSet
                val notes = vm.notes
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    item(key = "header") { ChapterHeader(vm) }
                    items(vm.verses, key = { it.verse }) { v ->
                        val ref = v.ref
                        VerseRow(
                            verse = v,
                            settings = settings,
                            originalLanguage = edition.originalLanguage,
                            selected = ref in selected,
                            highlight = highlights[ref],
                            bookmarked = ref in bookmarks,
                            hasNote = notes.containsKey(ref),
                            focused = vm.focusVerse?.let { it in v.verse..maxOf(v.verse, v.verseEnd) } == true,
                            onClick = { if (v.text.isNotBlank()) selected = if (ref in selected) selected - ref else selected + ref },
                            onFootnote = { footnote = it },
                            onNote = { noteFor = ref },
                        )
                    }
                    item(key = "footer") { ChapterFooter(vm, edition) }
                }
            }
        }
    }

    if (showPicker) BookPickerSheet(vm) { showPicker = false }
    if (showText) TextSettingsSheet(vm) { showText = false }
    footnote?.let { fn ->
        AlertDialog(
            onDismissRequest = { footnote = null },
            title = { Text(s.footnote(fn.number)) },
            text = { Text(fn.content.ifBlank { s.notInEdition }, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { footnote = null }) { Text(s.close) } },
        )
    }
    noteFor?.let { ref ->
        NoteDialog(
            title = vm.refLabel(listOf(ref)),
            initial = vm.notes[ref]?.body.orEmpty(),
            onDismiss = { noteFor = null },
            onSave = { vm.saveNote(ref, it); noteFor = null; selected = emptySet() },
        )
    }
}

@Composable
private fun ChapterHeader(vm: AppViewModel) {
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp, start = 8.dp)) {
        Text(
            vm.bookName(vm.book).uppercase(), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${vm.chapter}", style = MaterialTheme.typography.displayMedium, fontFamily = FontFamily.Serif)
            if (vm.isRead(vm.book, vm.chapter)) {
                Spacer(Modifier.width(12.dp))
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(4.dp))
                        Text(s.markedRead, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun VerseRow(
    verse: Verse,
    settings: Settings,
    originalLanguage: String?,
    selected: Boolean,
    highlight: Int?,
    bookmarked: Boolean,
    hasNote: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
    onFootnote: (PkgFootnote) -> Unit,
    onNote: () -> Unit,
) {
    val s = LocalStrings.current
    val isSelected = selected
    val dark = LocalIsDark.current
    val colors = MaterialTheme.colorScheme
    val style = readingStyle(settings).copy(color = colors.onSurface)
    val background = when {
        selected -> colors.primary.copy(alpha = 0.16f)
        highlight != null -> highlightColor(highlight, dark)
        else -> Color.Transparent
    }
    val text = verseAnnotated(
        verse.text.ifBlank { s.notInEdition }, if (settings.showVerseNumbers) (if (verse.verseEnd > verse.verse) "${verse.verse}–${verse.verseEnd}" else verse.verse.toString()) else null, verse.footnotes,
        settings.showFootnotes, colors.primary, colors.tertiary, style.fontSize, onFootnote, verse.redText.filter { it.anchor == "translation" }, if (dark) Color(0xFFFF8A80) else Color(0xFFC62828),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(MaterialTheme.shapes.small)
            .background(background)
            .then(if (focused && !selected) Modifier.border(1.dp, colors.primary.copy(alpha = 0.4f), MaterialTheme.shapes.small) else Modifier)
            .clickable(onClickLabel = s.selectVerse, onClick = onClick)
            .semantics { this.selected = isSelected }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        if (settings.showOriginal && verse.original.isNotBlank()) {
            val rtl = isRtl(originalLanguage)
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Text(
                    verseAnnotated(verse.original, null, verse.footnotes, settings.showFootnotes, colors.primary, colors.tertiary, style.fontSize, onFootnote, verse.redText.filter { it.anchor == "original" }, if (dark) Color(0xFFFF8A80) else Color(0xFFC62828)),
                    style = style.copy(
                        fontSize = style.fontSize * 0.88f,
                        lineHeight = style.lineHeight * 0.92f,
                        fontStyle = if (rtl) FontStyle.Normal else FontStyle.Italic,
                        color = colors.onSurfaceVariant,
                        textDirection = if (rtl) TextDirection.Rtl else TextDirection.Content,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                )
            }
        }
        Text(text, style = style)
        if (bookmarked || hasNote) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (bookmarked) Icon(Icons.Filled.Bookmark, s.bookmarked, Modifier.size(16.dp), tint = colors.secondary)
                if (hasNote) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onNote).padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.EditNote, null, Modifier.size(16.dp), tint = colors.tertiary)
                        Spacer(Modifier.width(2.dp))
                        Text(s.note, style = MaterialTheme.typography.labelSmall, color = colors.tertiary)
                    }
                }
            }
        }
    }
}

internal fun verseAnnotated(
    text: String,
    number: String?,
    footnotes: List<PkgFootnote>,
    showFootnotes: Boolean,
    numberColor: Color,
    noteColor: Color,
    baseSize: TextUnit,
    onFootnote: (PkgFootnote) -> Unit,
    redText: List<RedTextSpan> = emptyList(),
    redColor: Color = Color(0xFFC62828),
): AnnotatedString = buildAnnotatedString {
    val small = SpanStyle(
        fontSize = baseSize * 0.6f, baselineShift = BaselineShift.Superscript,
        fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif,
    )
    if (number != null) {
        withStyle(small.copy(color = numberColor)) { append("$number") }
        append(" ")
    }
    fun appendStyled(start: Int, end: Int) {
        var cursor = start
        for (span in redText.sortedBy { it.start }) {
            val a = maxOf(cursor, span.start)
            val b = minOf(end, span.start + span.length)
            if (a >= b || a >= end) continue
            append(text.substring(cursor, a))
            withStyle(SpanStyle(color = redColor)) { append(text.substring(a, b)) }
            cursor = b
        }
        if (cursor < end) append(text.substring(cursor, end))
    }
    var last = 0
    for (m in markerRegex.findAll(text)) {
        appendStyled(last, m.range.first)
        val n = m.groupValues[1].toIntOrNull()
        val fn = footnotes.firstOrNull { it.number == n }
        if (showFootnotes && fn != null) {
            withLink(
                LinkAnnotation.Clickable(
                    tag = "fn$n",
                    styles = TextLinkStyles(small.copy(color = noteColor)),
                    linkInteractionListener = LinkInteractionListener { onFootnote(fn) },
                )
            ) {
                append("$n")
            }
        }
        last = m.range.last + 1
    }
    appendStyled(last, text.length)
}

@Composable
private fun ChapterFooter(vm: AppViewModel, edition: Edition) {
    val s = LocalStrings.current
    val read = vm.isRead(vm.book, vm.chapter)
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (read) {
            FilledTonalButton(onClick = { vm.setRead(vm.book, vm.chapter, false) }) {
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.markedRead)
            }
        } else {
            Button(onClick = { vm.setRead(vm.book, vm.chapter, true) }) {
                Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.markAsRead)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.previousChapter() }, enabled = vm.hasPrevious) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
                Text(s.previous)
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { vm.nextChapter() }, enabled = vm.hasNext) {
                Text(s.next)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
        edition.license?.takeIf { it.isNotBlank() }?.let {
            Text("${edition.name} · $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SelectionBar(
    vm: AppViewModel,
    selected: List<Ref>,
    onClear: () -> Unit,
    onNote: (Ref) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val s = LocalStrings.current
    val allBookmarked = selected.all { it in vm.bookmarkSet }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(vm.refLabel(selected), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onClear) { Icon(Icons.Filled.Close, s.clearSelection) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                HighlightColors.forEachIndexed { i, c ->
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c)
                            .clickable { vm.setHighlight(selected, i); onClear() }
                            .semantics { contentDescription = s.highlightColor(i) }
                    )
                }
                IconButton(onClick = { vm.setHighlight(selected, null); onClear() }) {
                    Icon(Icons.Filled.FormatColorReset, s.removeHighlight)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionButton(if (allBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (allBookmarked) s.removeBookmark else s.addBookmark) {
                    vm.toggleBookmarks(selected); onClear()
                }
                if (selected.size == 1) ActionButton(Icons.Filled.EditNote, s.note) { onNote(selected.first()) }
                ActionButton(Icons.Filled.ContentCopy, s.copy, onCopy)
                ActionButton(Icons.Filled.Share, s.share, onShare)
            }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

@Composable
fun NoteDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val s = LocalStrings.current
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.EditNote, null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                placeholder = { Text(s.notePlaceholder) },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(s.save) } },
        dismissButton = {
            Row {
                if (initial.isNotBlank()) TextButton(onClick = { onSave("") }) { Text(s.delete) }
                TextButton(onClick = onDismiss) { Text(s.cancel) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookPickerSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var picked by remember { mutableStateOf<Int?>(null) }
    var testament by remember { mutableIntStateOf(if (vm.book >= 40) 1 else 0) }
    val bookIds = if (vm.books.isNotEmpty()) vm.books.map { it.id } else (1..66).toList()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val book = picked
        if (book == null) {
            TabRow(selectedTabIndex = testament, containerColor = Color.Transparent) {
                Tab(selected = testament == 0, onClick = { testament = 0 }, text = { Text(s.oldTestament) })
                Tab(selected = testament == 1, onClick = { testament = 1 }, text = { Text(s.newTestament) })
            }
            val range = if (testament == 0) Canon.OT else Canon.NT
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                items(bookIds.filter { it in range }, key = { it }) { id ->
                    val has = vm.available[id]?.isNotEmpty() == true
                    val total = Canon.chapterCount(id)
                    val done = vm.readInBook(id)
                    ListItem(
                        modifier = Modifier.clickable(enabled = has) { picked = id },
                        headlineContent = {
                            Text(
                                vm.bookName(id),
                                fontWeight = if (id == vm.book) FontWeight.Bold else FontWeight.Normal,
                                color = if (has) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            )
                        },
                        supportingContent = {
                            Text(if (has) s.bookProgress(done, total) else s.notInEdition, style = MaterialTheme.typography.bodySmall)
                        },
                        trailingContent = {
                            if (has) ProgressRing(done / total.coerceAtLeast(1).toFloat(), 28.dp, 3.dp)
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        } else {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { picked = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s.back) }
                Text(vm.bookName(book), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.setBookRead(book, vm.readInBook(book) < Canon.chapterCount(book)) }) {
                    Text(if (vm.readInBook(book) < Canon.chapterCount(book)) s.markBookRead else s.unmarkBook)
                }
            }
            val count = maxOf(Canon.chapterCount(book), vm.books.firstOrNull { it.id == book }?.chapters ?: 0)
            val availableChapters = vm.available[book].orEmpty()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(56.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items((1..count).toList()) { ch ->
                    val has = ch in availableChapters
                    val current = book == vm.book && ch == vm.chapter
                    val read = vm.isRead(book, ch)
                    Surface(
                        modifier = Modifier.aspectRatio(1f),
                        shape = MaterialTheme.shapes.medium,
                        color = when {
                            current -> MaterialTheme.colorScheme.primary
                            read -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        enabled = has,
                        onClick = { vm.openChapter(book, ch); onDismiss() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "$ch",
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    current -> MaterialTheme.colorScheme.onPrimary
                                    !has -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                    read -> MaterialTheme.colorScheme.onSecondaryContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSettingsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val settings = vm.settings
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.textSettings, style = MaterialTheme.typography.titleLarge)
            Text(s.textSize, style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.fontScale, onValueChange = { v -> vm.updateSettings { it.copy(fontScale = v) } },
                    valueRange = 0.8f..1.8f, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Text("A", style = MaterialTheme.typography.headlineSmall)
            }
            Text(s.lineSpacing, style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.lineSpacing, onValueChange = { v -> vm.updateSettings { it.copy(lineSpacing = v) } },
                valueRange = 1.3f..2.1f,
            )
            Text(s.theme, style = MaterialTheme.typography.labelLarge)
            ThemeSelector(vm)
            SwitchRow(s.showOriginal, settings.showOriginal) { v -> vm.updateSettings { it.copy(showOriginal = v) } }
            SwitchRow(s.showFootnotes, settings.showFootnotes) { v -> vm.updateSettings { it.copy(showFootnotes = v) } }
            SwitchRow(s.showVerseNumbers, settings.showVerseNumbers) { v -> vm.updateSettings { it.copy(showVerseNumbers = v) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSelector(vm: AppViewModel) {
    val s = LocalStrings.current
    val options = listOf("system" to s.themeSystem, "light" to s.themeLight, "sepia" to s.themeSepia, "dark" to s.themeDark)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (key, label) ->
            SegmentedButton(
                selected = vm.settings.theme == key,
                onClick = { vm.updateSettings { it.copy(theme = key) } },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, supporting: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
