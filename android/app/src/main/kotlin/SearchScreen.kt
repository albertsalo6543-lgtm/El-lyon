package com.bible.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Composable
fun SearchScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (vm.searchQuery.isEmpty()) runCatching { focus.requestFocus() } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s.back) }
                OutlinedTextField(
                    value = vm.searchQuery,
                    onValueChange = { vm.search(it) },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text(s.searchHint(vm.edition?.shortName.orEmpty())) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (vm.searchQuery.isNotEmpty()) IconButton(onClick = { vm.search("") }) { Icon(Icons.Filled.Close, s.clear) }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                )
            }
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(s.wholeBible, s.oldTestament, s.newTestament).forEachIndexed { i, label ->
                    FilterChip(selected = vm.searchScope == i, onClick = { vm.updateSearchScope(i) }, label = { Text(label) })
                }
                if (vm.edition?.hasOriginal == true) {
                    FilterChip(selected = vm.searchOriginal, onClick = { vm.updateSearchOriginal(!vm.searchOriginal) }, label = { Text(s.includeOriginal) })
                }
            }
            if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            val q = vm.searchQuery.trim()
            when {
                vm.edition == null -> EmptyState(Icons.Filled.Search, s.noEditionTitle, s.noEditionBody, actionLabel = s.openLibrary) { vm.go(Screen.Library) }
                q.length < 2 -> EmptyState(Icons.Filled.Search, s.searchTitle, s.searchBody)
                !vm.searching && vm.searchResults.isEmpty() -> EmptyState(Icons.Filled.Search, s.noResults, s.noResultsBody(q))
                else -> {
                    Text(
                        s.resultsCount(vm.searchResults.size),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(vm.searchResults, key = { "${it.bookId}:${it.chapter}:${it.verse}" }) { v ->
                            Column(
                                Modifier.fillMaxWidth().clickable { keyboard?.hide(); vm.open(v.ref) }
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    vm.refLabel(listOf(v.ref)), style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                                )
                                val matchInText = cleanVerseText(v.text).contains(q, ignoreCase = true)
                                Text(
                                    highlightMatch(cleanVerseText(if (matchInText || v.original.isBlank()) v.text else v.original), q, MaterialTheme.colorScheme.tertiaryContainer),
                                    fontFamily = FontFamily.Serif, maxLines = 4, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatch(text: String, query: String, color: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    var start = 0
    while (true) {
        val i = text.indexOf(query, start, ignoreCase = true)
        if (i < 0 || query.isEmpty()) { append(text.substring(start)); break }
        append(text.substring(start, i))
        withStyle(SpanStyle(background = color, fontWeight = FontWeight.Bold)) { append(text.substring(i, i + query.length)) }
        start = i + query.length
    }
}
