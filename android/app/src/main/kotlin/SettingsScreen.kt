package com.bible.app

import androidx.compose.material3.ExperimentalMaterial3Api
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    val settings = vm.settings
    val context = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { AppTopBar(s.settings, onBack = { vm.back() }) },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // ----- Progreso y copia -----
            SectionTitle(s.backupTitle)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.backupBody, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { exportLauncher.launch("biblia-progreso-${LocalDate.now()}.json") }) {
                            Icon(Icons.Filled.Backup, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s.exportProgress)
                        }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                            Icon(Icons.Filled.Restore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s.importProgress)
                        }
                    }
                    Text(s.autoBackupNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ----- Apariencia -----
            SectionTitle(s.appearance)
            ThemeSelector(vm)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.theme != "sepia") {
                SwitchRow(s.dynamicColor, settings.dynamicColor, s.dynamicColorBody) { v -> vm.updateSettings { it.copy(dynamicColor = v) } }
            }
            Text(s.textSize, style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.fontScale, onValueChange = { v -> vm.updateSettings { it.copy(fontScale = v) } },
                valueRange = 0.8f..1.8f,
            )
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Text(
                    s.previewText, style = readingStyle(settings),
                    modifier = Modifier.fillMaxWidth().padding(16.dp), fontFamily = FontFamily.Serif,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ----- Lectura -----
            SectionTitle(s.reading)
            SwitchRow(s.autoMarkRead, settings.autoMarkRead, s.autoMarkReadBody) { v -> vm.updateSettings { it.copy(autoMarkRead = v) } }
            SwitchRow(s.showOriginal, settings.showOriginal) { v -> vm.updateSettings { it.copy(showOriginal = v) } }
            SwitchRow(s.showFootnotes, settings.showFootnotes) { v -> vm.updateSettings { it.copy(showFootnotes = v) } }
            SwitchRow(s.showVerseNumbers, settings.showVerseNumbers) { v -> vm.updateSettings { it.copy(showVerseNumbers = v) } }
            SwitchRow(s.keepScreenOn, settings.keepScreenOn) { v -> vm.updateSettings { it.copy(keepScreenOn = v) } }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ----- Idioma -----
            SectionTitle(s.interfaceLanguage)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to s.systemDefault, "es" to "Español", "en" to "English", "ko" to "한국어").forEach { (key, label) ->
                    FilterChip(
                        selected = settings.uiLanguage == key,
                        onClick = { vm.updateSettings { it.copy(uiLanguage = key) } },
                        label = { Text(label) },
                    )
                }
            }
            Text(s.languageNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle(s.syncTitle)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val status = when {
                        vm.catalogLoading -> s.syncChecking
                        vm.catalogOnline -> s.syncConnected
                        else -> s.offlineTitle
                    }
                    Text(status, style = MaterialTheme.typography.titleSmall)
                    Text(s.syncBody, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(enabled = !vm.catalogLoading, onClick = vm::refreshCatalog) {
                        Text(s.syncCheck)
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            OutlinedButton(onClick = { vm.advanceIntro(2) }) {
                Text(introCopy(s.lang).guide)
            }

            // ----- Acerca de -----
            SectionTitle(s.about)
            Text("${s.appName} ${vm.appVersion}", style = MaterialTheme.typography.bodyMedium)
            Text(s.privacySummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                vm.config?.privacyUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) { Text(s.privacyPolicy) }
                }
                vm.config?.termsUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) { Text(s.terms) }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = { confirmReset = true }) {
                Icon(Icons.Filled.DeleteForever, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(s.resetProgress, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Filled.DeleteForever, null) },
            title = { Text(s.resetProgress) },
            text = { Text(s.resetProgressBody) },
            confirmButton = {
                TextButton(onClick = { vm.resetProgress(); confirmReset = false }) {
                    Text(s.reset, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(s.cancel) } },
        )
    }
}
