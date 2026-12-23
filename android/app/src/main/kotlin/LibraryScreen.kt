package com.bible.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var showEditions by rememberSaveable { mutableStateOf(false) }
    if (!showEditions) {
        LibraryBookIndex(vm, onEditions = { showEditions = true })
        return
    }
    androidx.activity.compose.BackHandler { showEditions = false }
    var confirmDelete by remember { mutableStateOf<Edition?>(null) }
    val installedIds = vm.editions.map { it.id }.toSet()
    val available = vm.catalog.filter { it.id !in installedIds }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppTopBar(s.libraryEditions, onBack = { showEditions = false }) {
                IconButton(onClick = { vm.refreshCatalog() }) { Icon(Icons.Filled.Refresh, s.retry) }
                IconButton(onClick = { vm.push(Screen.Settings) }) { Icon(Icons.Filled.Settings, s.settings) }
            }
        },
    ) { inner ->
        PullToRefreshBox(
            isRefreshing = vm.catalogLoading,
            onRefresh = { vm.refreshCatalog() },
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (vm.updateRequired) item {
                    Banner(Icons.Filled.SystemUpdate, s.updateTitle, s.updateBannerBody, null, null)
                }
                vm.catalogError?.let { err ->
                    item {
                        Banner(Icons.Filled.WifiOff, s.offlineTitle, err, s.retry) { vm.refreshCatalog() }
                    }
                }

                if (vm.editions.isNotEmpty()) {
                    item { SectionTitle(s.onDevice) }
                    items(vm.editions, key = { "e${it.id}" }) { e ->
                        InstalledCard(vm, e, onBrowse = {
                            if (vm.edition?.id != e.id) vm.selectEdition(e.id, navigate = false)
                            showEditions = false
                        }, onDelete = { confirmDelete = e })
                    }
                }

                item {
                    SectionTitle(s.availableToDownload) {
                        if (!vm.catalogOnline && vm.catalog.isNotEmpty()) {
                            Text(s.savedList, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                when {
                    available.isNotEmpty() -> items(available, key = { "c${it.id}" }) { item ->
                        CatalogCard(vm, item)
                    }
                    vm.catalogLoading && vm.catalog.isEmpty() -> item {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    vm.catalog.isEmpty() && vm.catalogError == null -> item {
                        EmptyState(Icons.AutoMirrored.Filled.LibraryBooks, s.catalogEmptyTitle, s.catalogEmptyBody)
                    }
                    vm.catalog.isNotEmpty() -> item {
                        Text(s.allDownloaded, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                    }
                }
            }
        }
    }

    confirmDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Filled.Delete, null) },
            title = { Text(s.deleteEditionTitle(e.name)) },
            text = { Text(s.deleteEditionBody) },
            confirmButton = {
                TextButton(onClick = { vm.deleteEdition(e.id); confirmDelete = null }) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(s.cancel) } },
        )
    }
}

@Composable
private fun Banner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    action: String?,
    onAction: (() -> Unit)?,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledCard(vm: AppViewModel, e: Edition, onBrowse: () -> Unit, onDelete: () -> Unit) {
    val s = LocalStrings.current
    val selected = vm.edition?.id == e.id
    val update = vm.updateAvailable(e)
    val download = vm.downloads[e.id]
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Monogram(e.shortName)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${languageLabel(e.language, s)} · v${e.version} · ${formatBytes(e.size, s)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selected) Icon(Icons.Filled.CheckCircle, s.inUse, tint = MaterialTheme.colorScheme.primary)
            }
            if (e.hasOriginal || !e.license.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (e.hasOriginal) Tag(s.withOriginal(languageLabel(e.originalLanguage, s)))
                    e.license?.takeIf { it.isNotBlank() }?.let { Tag(it) }
                }
            }
            DownloadProgress(vm, e.id, download)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onBrowse) { Text(s.libraryBooks) }
                if (update != null && download == null) {
                    FilledTonalButton(onClick = { vm.download(update) }) {
                        Icon(Icons.Filled.SystemUpdate, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.updateTo(update.version))
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, s.delete) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogCard(vm: AppViewModel, item: CatalogItem) {
    val s = LocalStrings.current
    val download = vm.downloads[item.id]
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Monogram(item.abbreviation.ifBlank { item.code })
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${languageLabel(item.language, s)} · v${item.version} · ${formatBytes(item.size, s)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (item.hasOriginalText || !item.license.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.hasOriginalText) Tag(s.withOriginal(languageLabel(item.originalLanguage, s)))
                    item.license?.takeIf { it.isNotBlank() }?.let { Tag(it) }
                }
            }
            DownloadProgress(vm, item.id, download)
            if (download == null) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { vm.download(item) }, enabled = !vm.updateRequired) {
                    Icon(Icons.Filled.CloudDownload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.download)
                }
            }
        }
    }
}

@Composable
private fun DownloadProgress(vm: AppViewModel, id: Int, state: DownloadState?) {
    val s = LocalStrings.current
    if (state == null) return
    Spacer(Modifier.height(12.dp))
    if (state.phase == Phase.Failed) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
            Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.error ?: s.errNetwork, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    vm.dismissDownloadError(id)
                    (vm.catalog.firstOrNull { it.id == id })?.let { vm.download(it) }
                }) { Text(s.retry) }
                IconButton(onClick = { vm.dismissDownloadError(id) }) { Icon(Icons.Filled.Close, s.close) }
            }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                s.phase(state.phase) + if (state.progress >= 0f && state.phase == Phase.Downloading) " · ${(state.progress * 100).toInt()}%" else "",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            if (state.progress >= 0f && state.phase == Phase.Downloading) {
                LinearProgressIndicator(
                    progress = { state.progress }, modifier = Modifier.fillMaxWidth().height(6.dp), strokeCap = StrokeCap.Round,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp), strokeCap = StrokeCap.Round)
            }
        }
        IconButton(onClick = { vm.cancelDownload(id) }) { Icon(Icons.Filled.Close, s.cancel) }
    }
}

@Composable
private fun Monogram(text: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text.take(4).uppercase(),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun Tag(text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
    }
}
