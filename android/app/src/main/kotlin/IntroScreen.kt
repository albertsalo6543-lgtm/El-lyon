package com.bible.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class IntroCopy(
    val language: String,
    val continueLabel: String,
    val offer: String,
    val offerBody: String,
    val guide: String,
    val skip: String,
    val previous: String,
    val next: String,
    val finish: String,
    val pages: List<String>,
)

fun introCopy(lang: String): IntroCopy = when (lang) {
    "en" -> IntroCopy(
        "Choose your language", "Continue", "Would you like a tour?",
        "Discover the app's features. You can open this guide again in Settings.",
        "View guide", "Skip for now", "Previous", "Next", "Start reading",
        listOf(
            "Home",
            "Library and downloads",
            "Books and chapters",
            "Read",
            "Search",
            "Study",
            "Progress",
            "Settings and backups",
        ),
    )
    "ko" -> IntroCopy(
        "언어를 선택하세요", "계속", "사용 안내를 보시겠어요?",
        "앱의 기능을 알아보세요. 설정에서 언제든지 이 안내를 다시 볼 수 있습니다.",
        "사용 안내 보기", "나중에", "이전", "다음", "읽기 시작",
        listOf(
            "홈",
            "라이브러리와 다운로드",
            "책과 장",
            "읽기",
            "검색",
            "학습",
            "읽기 진도",
            "설정과 백업",
        ),
    )
    else -> IntroCopy(
        "Elegí tu idioma", "Continuar", "¿Querés ver la guía?",
        "Conocé las funciones de la app. Podés volver a abrir esta guía desde Ajustes.",
        "Ver guía", "Ahora no", "Anterior", "Siguiente", "Comenzar a leer",
        listOf(
            "Inicio",
            "Biblioteca y descargas",
            "Libros y capítulos",
            "Leer",
            "Buscar",
            "Estudio",
            "Progreso",
            "Ajustes y copias",
        ),
    )
}

@Composable
fun IntroScreen(vm: AppViewModel) {
    val s = vm.strings
    val copy = introCopy(s.lang)
    val stage = vm.introStage
    var page by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    LaunchedEffect(stage, page) { scroll.scrollTo(0) }
    BackHandler(enabled = stage == 2) {
        if (page > 0) page-- else vm.advanceIntro(1)
    }
    if (stage == 2) {
        VisualGuideScreen(
            s = s,
            copy = copy,
            page = page,
            onPage = { page = it },
            onFinish = { vm.advanceIntro(3) },
        )
        return
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).safeDrawingPadding()
                .widthIn(max = 600.dp).padding(24.dp).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (stage) {
                0 -> {
                    Text(copy.language, style = MaterialTheme.typography.headlineLarge)
                    Text("Español · English · 한국어", style = MaterialTheme.typography.bodyLarge)
                    listOf("es" to "Español", "en" to "English", "ko" to "한국어").forEach { (key, label) ->
                        OutlinedButton(
                            onClick = { vm.updateSettings { it.copy(uiLanguage = key) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            RadioButton(selected = s.lang == key, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Button(
                        onClick = {
                            vm.advanceIntro(1)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(copy.continueLabel) }
                }
                1 -> {
                    Text(copy.offer, style = MaterialTheme.typography.headlineLarge)
                    Text(copy.offerBody, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { page = 0; vm.advanceIntro(2) }, modifier = Modifier.fillMaxWidth()) {
                        Text(copy.guide)
                    }
                    TextButton(onClick = { vm.advanceIntro(3) }) { Text(copy.skip) }
                }
                2 -> Unit
            }
        }
    }
}
