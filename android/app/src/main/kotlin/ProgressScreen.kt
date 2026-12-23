package com.bible.app

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var showPlans by rememberSaveable { mutableStateOf(false) }
    var bookDialog by rememberSaveable { mutableStateOf<Int?>(null) }
    var testament by rememberSaveable { mutableStateOf(0) }
    val total = vm.reads.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppTopBar(s.tabProgress) {
                IconButton(onClick = { vm.push(Screen.Settings) }) { Icon(Icons.Filled.Settings, s.settings) }
            }
        },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProgressRing(total / Canon.totalChapters.toFloat(), 132.dp, 12.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(percent(total, Canon.totalChapters), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text(s.bibleRead, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(s.chaptersOfTotal(total, Canon.totalChapters), style = MaterialTheme.typography.titleSmall)
                            TestamentBar(s.oldTestament, vm.readCount(Canon.OT), Canon.otChapters, MaterialTheme.colorScheme.secondary)
                            TestamentBar(s.newTestament, vm.readCount(Canon.NT), Canon.ntChapters, MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(Icons.Filled.LocalFireDepartment, s.days(vm.streak), s.streak, Color(0xFFE8590C), Modifier.weight(1f))
                    StatTile(Icons.Filled.EmojiEvents, s.days(vm.bestStreak), s.bestStreak, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    StatTile(Icons.Filled.Schedule, s.duration(vm.totalMinutes), s.totalTime, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                }
            }

            item { Heatmap(vm) }

            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.dailyGoal, style = MaterialTheme.typography.titleSmall)
                            Text(s.dailyGoalBody, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalIconButton(
                            onClick = { vm.updateSettings { it.copy(dailyGoal = (it.dailyGoal - 1).coerceAtLeast(1)) } },
                        ) { Icon(Icons.Filled.Remove, s.less) }
                        Text("${vm.settings.dailyGoal}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 12.dp))
                        FilledTonalIconButton(
                            onClick = { vm.updateSettings { it.copy(dailyGoal = (it.dailyGoal + 1).coerceAtMost(20)) } },
                        ) { Icon(Icons.Filled.Add, s.more) }
                    }
                }
            }

            item {
                Column {
                    SectionTitle(s.readingPlan) {
                        if (vm.planStatus != null) TextButton(onClick = { vm.stopPlan() }) { Text(s.stopPlan) }
                    }
                    val plan = vm.planStatus
                    if (plan != null) PlanCard(vm, plan)
                    else FilledTonalButton(onClick = { showPlans = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.CalendarMonth, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.choosePlan)
                    }
                }
            }

            item {
                Column {
                    SectionTitle(s.byBook)
                    TabRow(selectedTabIndex = testament, containerColor = Color.Transparent) {
                        Tab(testament == 0, { testament = 0 }, text = { Text(s.oldTestament) })
                        Tab(testament == 1, { testament = 1 }, text = { Text(s.newTestament) })
                    }
                }
            }
            items((if (testament == 0) Canon.OT else Canon.NT).toList(), key = { "b$it" }) { b ->
                val done = vm.readInBook(b)
                val count = Canon.chapterCount(b)
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { bookDialog = b }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(vm.uiBookName(b), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                "$done/$count", style = MaterialTheme.typography.labelMedium,
                                color = if (done == count) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { done / count.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            strokeCap = StrokeCap.Round,
                            color = if (done == count) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
    }

    if (showPlans) PlanPickerDialog(vm) { showPlans = false }
    bookDialog?.let { b -> BookChaptersDialog(vm, b) { bookDialog = null } }
}

@Composable
private fun TestamentBar(label: String, done: Int, total: Int, color: Color) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(percent(done, total), style = MaterialTheme.typography.labelMedium, color = color)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { done / total.toFloat() }, color = color, strokeCap = StrokeCap.Round,
            modifier = Modifier.fillMaxWidth().height(8.dp),
        )
    }
}

@Composable
private fun Heatmap(vm: AppViewModel) {
    val s = LocalStrings.current
    val weeks = 16
    val today = LocalDate.now()
    val endOfWeek = today.plusDays((7 - today.dayOfWeek.value).toLong())
    val start = endOfWeek.minusDays(weeks * 7L - 1)
    val goal = vm.settings.dailyGoal.coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(s.activity, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (w in 0 until weeks) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (d in 0 until 7) {
                            val date = start.plusDays(w * 7L + d)
                            val n = vm.activity[date.toEpochDay()]?.chapters ?: 0
                            val color = when {
                                date.isAfter(today) -> Color.Transparent
                                n == 0 -> empty
                                else -> primary.copy(alpha = (0.3f + 0.7f * (n.toFloat() / goal)).coerceAtMost(1f))
                            }
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp)).background(color)
                                    .semantics { contentDescription = "$date: $n" }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                s.weekSummary(
                    (0..6).sumOf { vm.activity[today.minusDays(it.toLong()).toEpochDay()]?.chapters ?: 0 }
                ),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookChaptersDialog(vm: AppViewModel, book: Int, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val count = Canon.chapterCount(book)
    val allRead = vm.readInBook(book) == count
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(vm.uiBookName(book)) },
        text = {
            Column {
                Text(s.tapToToggle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (ch in 1..count) {
                        val read = vm.isRead(book, ch)
                        Surface(
                            onClick = { vm.setRead(book, ch, !read) },
                            shape = MaterialTheme.shapes.small,
                            color = if (read) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    "$ch", style = MaterialTheme.typography.labelLarge,
                                    color = if (read) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.done) } },
        dismissButton = {
            TextButton(onClick = { vm.setBookRead(book, !allRead) }) { Text(if (allRead) s.unmarkBook else s.markBookRead) }
        },
    )
}

private fun percent(done: Int, total: Int): String {
    if (total <= 0 || done <= 0) return "0%"
    val p = done * 100.0 / total
    return if (p < 1) "<1%" else "${p.toInt()}%"
}

