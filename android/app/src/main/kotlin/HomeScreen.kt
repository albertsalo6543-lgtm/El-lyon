package com.bible.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var showPlans by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppTopBar(title = s.appName) {
                IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Filled.Search, s.search) }
                IconButton(onClick = { vm.push(Screen.Settings) }) { Icon(Icons.Filled.Settings, s.settings) }
            }
        },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                val hour = LocalTime.now().hour
                Column {
                    Text(
                        when { hour < 12 -> s.greetingMorning; hour < 19 -> s.greetingAfternoon; else -> s.greetingEvening },
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = FontFamily.Serif,
                    )
                    Text(s.formatDate(LocalDate.now()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (vm.edition == null) {
                item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        EmptyState(
                            Icons.AutoMirrored.Filled.LibraryBooks, s.noEditionTitle, s.noEditionBody,
                            actionLabel = s.openLibrary, onAction = { vm.go(Screen.Library) },
                        )
                    }
                }
            } else {
                item { ContinueCard(vm) }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GoalTile(vm, Modifier.weight(1f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(
                            Icons.Filled.LocalFireDepartment, s.days(vm.streak), s.streak,
                            MaterialTheme.colorScheme.secondary, Modifier.fillMaxWidth()
                        )
                        StatTile(
                            Icons.Filled.Schedule, s.duration(vm.todayMinutes), s.minutesToday,
                            MaterialTheme.colorScheme.tertiary, Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item { WeekStrip(vm) }

            item {
                val plan = vm.planStatus
                if (plan == null) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.EmojiEvents, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.planInviteTitle, style = MaterialTheme.typography.titleMedium)
                                Text(s.planInviteBody, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { showPlans = true }) { Text(s.choose) }
                        }
                    }
                } else {
                    PlanCard(vm, plan)
                }
            }

            vm.verseOfDay?.let { v -> item { VerseOfDayCard(vm, v) } }
        }
    }
    if (showPlans) PlanPickerDialog(vm) { showPlans = false }
}

@Composable
private fun ContinueCard(vm: AppViewModel) {
    val s = LocalStrings.current
    val total = Canon.chapterCount(vm.book).coerceAtLeast(1)
    val readInBook = vm.readInBook(vm.book)
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = vm::continueReading,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.primary,
        contentColor = scheme.onPrimary,
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                if (vm.hasPosition) s.continueReading else s.startReading,
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "${vm.bookName(vm.book)} ${vm.chapter}",
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Serif,
            )
            Text(
                vm.edition?.name.orEmpty(),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { readInBook / total.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = scheme.onPrimary,
                trackColor = scheme.onPrimary.copy(alpha = 0.25f),
                strokeCap = StrokeCap.Round,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    s.bookProgress(readInBook, total),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                Surface(shape = RoundedCornerShape(50), color = scheme.onPrimary, contentColor = scheme.primary) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.read, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalTile(vm: AppViewModel, modifier: Modifier) {
    val s = LocalStrings.current
    val goal = vm.settings.dailyGoal.coerceAtLeast(1)
    val done = vm.todayChapters
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(s.todayGoal, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            ProgressRing(done / goal.toFloat(), 112.dp, 10.dp) {
                if (done >= goal) Icon(Icons.Filled.CheckCircle, s.goalReached, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$done/$goal", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(s.chaptersShort, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (done >= goal) s.goalReached else s.chaptersLeft(goal - done),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WeekStrip(vm: AppViewModel) {
    val s = LocalStrings.current
    val today = today()
    val days = (6 downTo 0).map { today - it }
    val max = days.maxOf { vm.activity[it]?.chapters ?: 0 }.coerceAtLeast(vm.settings.dailyGoal).coerceAtLeast(1)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp)) {
            Text(s.thisWeek, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                days.forEach { day ->
                    val n = vm.activity[day]?.chapters ?: 0
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        if (n > 0) Text("$n", style = MaterialTheme.typography.labelSmall)
                        Box(
                            Modifier
                                .padding(top = 2.dp)
                                .width(18.dp)
                                .height((6 + 54 * n / max).dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (n >= vm.settings.dailyGoal) MaterialTheme.colorScheme.primary
                                    else if (n > 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            s.weekdayShort(LocalDate.ofEpochDay(day).dayOfWeek.value),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                            color = if (day == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanCard(vm: AppViewModel, plan: PlanStatus) {
    val s = LocalStrings.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.planName(plan.plan), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (plan.finished) s.planFinished else s.planDay(minOf(plan.day, plan.plan.days), plan.plan.days),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("${plan.done * 100 / plan.total.coerceAtLeast(1)}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
            LinearProgressIndicator(
                progress = { plan.done / plan.total.coerceAtLeast(1).toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp), strokeCap = StrokeCap.Round,
            )
            if (plan.behind > 0 && !plan.finished) {
                Text(s.planBehind(plan.behind), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (!plan.finished) {
                Text(s.todayReading, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    plan.today.forEach { key ->
                        val b = Canon.bookOf(key)
                        val c = Canon.chapterOf(key)
                        val done = key in vm.reads
                        AssistChip(
                            onClick = { vm.openChapter(b, c) },
                            label = { Text("${vm.uiBookName(b)} $c") },
                            leadingIcon = if (done) {
                                { Icon(Icons.Filled.CheckCircle, s.markedRead, Modifier.size(AssistChipDefaults.IconSize)) }
                            } else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerseOfDayCard(vm: AppViewModel, v: Verse) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val label = vm.refLabel(listOf(v.ref))
    val text = cleanVerseText(v.text)
    Card(
        Modifier.fillMaxWidth().clickable { vm.open(v.ref) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.FormatQuote, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(s.verseOfDay, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    val share = "“$text”\n— $label (${vm.edition?.shortName.orEmpty()})"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, share)
                    }, s.share))
                }) { Icon(Icons.Filled.Share, s.share) }
            }
            Text(text, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun PlanPickerDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.choosePlan) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadingPlan.entries.forEach { p ->
                    OutlinedButton(
                        onClick = { vm.startPlan(p); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(s.planName(p), fontWeight = FontWeight.SemiBold)
                            Text(s.planDetail(p.sequence.size, p.perDay), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}
