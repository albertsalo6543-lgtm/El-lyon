package com.bible.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bible.reader.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val LocalStrings = staticCompositionLocalOf<Strings> { Strings() }

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val welcomeUntil = rememberSaveable { SystemClock.elapsedRealtime() + 2_000L }
            var showWelcome by remember { mutableStateOf(SystemClock.elapsedRealtime() < welcomeUntil) }
            LaunchedEffect(welcomeUntil) {
                delay((welcomeUntil - SystemClock.elapsedRealtime()).coerceIn(0L, 2_000L))
                showWelcome = false
            }
            if (showWelcome) {
                BibleTheme(vm.settings) { WelcomeScreen() }
            } else {
                BibleApp(vm)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.refreshCatalog()
                    delay(60_000)
                }
            }
        }
    }
}

@Composable
private fun WelcomeScreen() {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        val logoSize = (minOf(maxWidth, maxHeight) * 0.76f).coerceAtMost(360.dp)
        Image(
            painter = painterResource(R.drawable.el_elyon_logo),
            contentDescription = "El Elyon",
            modifier = Modifier.size(logoSize).clip(MaterialTheme.shapes.large),
            contentScale = ContentScale.Fit,
        )
    }
}

private data class TabItem(val screen: Screen, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

@Composable
fun BibleApp(vm: AppViewModel) {
    val s = stringsFor(vm.settings.uiLanguage, LocalConfiguration.current.locales[0].language)
    CompositionLocalProvider(LocalStrings provides s) {
        BibleTheme(vm.settings) {
            if (vm.introStage < 3) {
                IntroScreen(vm)
                return@BibleTheme
            }
            val screen = vm.current
            val wide = LocalConfiguration.current.screenWidthDp >= 600
            val snackbar = remember { SnackbarHostState() }
            val holder = rememberSaveableStateHolder()

            BackHandler(enabled = vm.canGoBack) { vm.back() }
            LaunchedEffect(vm.message) {
                vm.message?.let {
                    snackbar.showSnackbar(it)
                    vm.message = null
                }
            }

            val tabs = listOf(
                TabItem(Screen.Home, s.tabHome, Icons.Outlined.Home, Icons.Filled.Home),
                TabItem(Screen.Library, s.tabLibrary, Icons.AutoMirrored.Outlined.LibraryBooks, Icons.AutoMirrored.Filled.LibraryBooks),
                TabItem(Screen.Reader, s.tabRead, Icons.Outlined.AutoStories, Icons.Filled.AutoStories),
                TabItem(Screen.Study, s.tabStudy, Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks),
                TabItem(Screen.Progress, s.tabProgress, Icons.Outlined.BarChart, Icons.Filled.BarChart),
            )
            val selectedTab = vm.stack.lastOrNull { it.isTab } ?: Screen.Home

            Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (wide && screen.isTab) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Spacer(Modifier.height(12.dp))
                        tabs.forEach { t ->
                            NavigationRailItem(
                                selected = selectedTab == t.screen,
                                onClick = { vm.go(t.screen) },
                                icon = { Icon(if (selectedTab == t.screen) t.selectedIcon else t.icon, null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        if (!wide && screen.isTab) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                tabs.forEach { t ->
                                    NavigationBarItem(
                                        selected = selectedTab == t.screen,
                                        onClick = { vm.go(t.screen) },
                                        icon = { Icon(if (selectedTab == t.screen) t.selectedIcon else t.icon, null) },
                                        label = { Text(t.label, maxLines = 1) },
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                        AnimatedContent(
                            targetState = screen,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                            label = "screen",
                        ) { target ->
                            holder.SaveableStateProvider(target.name) {
                                when (target) {
                                    Screen.Home -> HomeScreen(vm)
                                    Screen.Library -> LibraryScreen(vm)
                                    Screen.Reader -> ReaderScreen(vm)
                                    Screen.Study -> StudyScreen(vm)
                                    Screen.Progress -> ProgressScreen(vm)
                                    Screen.Search -> SearchScreen(vm)
                                    Screen.Settings -> SettingsScreen(vm)
                                }
                            }
                        }
                    }
                }
            }

            if (vm.updateRequired && !vm.updateDismissed) UpdateDialog(vm)
        }
    }
}

@Composable
private fun UpdateDialog(vm: AppViewModel) {
    val s = LocalStrings.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { vm.updateDismissed = true },
        icon = { Icon(Icons.Filled.SystemUpdate, null) },
        title = { Text(s.updateTitle) },
        text = {
            val message = vm.config?.forceUpdateMessage
                ?.takeUnless { it.isBlank() || it == "Please update the app to continue. / 앱을 업데이트해야 계속할 수 있습니다." }
            Text(message ?: s.updateBody)
        },
        confirmButton = {
            TextButton(onClick = {
                val pkg = context.packageName
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
                } catch (_: ActivityNotFoundException) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
                }
            }) { Text(s.updateNow) }
        },
        dismissButton = { TextButton(onClick = { vm.updateDismissed = true }) { Text(s.readOffline) } },
    )
}
