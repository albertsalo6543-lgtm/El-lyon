package com.bible.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class GuideAction(val icon: ImageVector, val title: String, val body: String)

private fun guideActions(s: Strings, page: Int): List<GuideAction> {
    fun text(es: String, en: String, ko: String) = when (s.lang) {
        "en" -> en
        "ko" -> ko
        else -> es
    }
    return when (page) {
        0 -> listOf(
            GuideAction(Icons.Filled.Home, s.tabHome, text("La casa abre Inicio. Desde aquí retomás tu lectura y consultás tu actividad.", "The house opens Home. Continue your reading and check your activity here.", "집 아이콘은 홈을 엽니다. 이어 읽기와 활동 기록을 확인하세요.")),
            GuideAction(Icons.Filled.PlayArrow, s.tabRead, text("Tocá Leer en la tarjeta de Inicio para continuar desde tu último capítulo.", "Tap Read on the Home card to continue from your last chapter.", "홈 카드의 읽기 버튼을 눌러 마지막 장부터 이어 읽으세요.")),
            GuideAction(Icons.Filled.LocalFireDepartment, s.streak, text("La llama muestra cuántos días seguidos leíste.", "The flame shows how many days in a row you have read.", "불꽃은 연속으로 읽은 날수를 보여 줍니다.")),
            GuideAction(Icons.Filled.EmojiEvents, s.bestStreak, text("El trofeo indica tu mejor racha de lectura.", "The trophy shows your best reading streak.", "트로피는 가장 긴 연속 읽기 기록을 보여 줍니다.")),
            GuideAction(Icons.Filled.Schedule, s.totalTime, text("El reloj muestra el tiempo dedicado a la lectura.", "The clock shows your reading time.", "시계는 읽기에 사용한 시간을 보여 줍니다.")),
        )
        1 -> listOf(
            GuideAction(Icons.AutoMirrored.Filled.LibraryBooks, s.tabLibrary, text("Los libros abren Biblioteca. Entrá en Ediciones para elegir una traducción.", "The books open Library. Open Editions to choose a translation.", "책 아이콘은 라이브러리를 엽니다. 번역본 메뉴에서 번역을 선택하세요.")),
            GuideAction(Icons.Filled.CloudDownload, s.download, text("La nube descarga una edición disponible. Una vez descargada podés leerla sin internet.", "The cloud downloads an available edition. Once downloaded, you can read it offline.", "구름 버튼으로 번역본을 내려받으세요. 다운로드 후에는 오프라인에서도 읽을 수 있습니다.")),
            GuideAction(Icons.Filled.SystemUpdate, s.updateTitle, text("Este símbolo identifica una actualización disponible. Las ediciones con descarga automática se actualizan al abrir la app con internet.", "This symbol identifies an available update. Editions with automatic downloads update when you open the app online.", "이 아이콘은 업데이트가 있음을 알립니다. 자동 다운로드 번역본은 인터넷에 연결해 앱을 열면 업데이트됩니다.")),
            GuideAction(Icons.Filled.Delete, s.delete, text("En Ediciones, la papelera permite quitar una descarga del teléfono y pide confirmación.", "In Editions, the trash can removes a download from your phone after confirmation.", "번역본에서 휴지통 버튼을 누르면 확인 후 기기의 다운로드를 삭제합니다.")),
            GuideAction(Icons.Filled.WifiOff, s.offlineTitle, text("Este aviso aparece cuando no hay conexión. Podés seguir leyendo lo que ya descargaste.", "This notice appears when you are offline. You can keep reading downloaded content.", "인터넷에 연결되지 않으면 이 표시가 나타납니다. 다운로드한 내용은 계속 읽을 수 있습니다.")),
            GuideAction(Icons.Filled.Refresh, s.retry, text("La flecha circular vuelve a consultar las ediciones del servidor.", "The circular arrow checks the server for editions again.", "원형 화살표는 서버에서 번역본 목록을 다시 확인합니다.")),
        )
        2 -> listOf(
            GuideAction(Icons.AutoMirrored.Filled.LibraryBooks, s.tabLibrary, text("Tocá la abreviatura de un libro y después el número del capítulo. Los disponibles aparecen resaltados.", "Tap a book abbreviation, then a chapter number. Available chapters are highlighted.", "책의 약자를 누른 다음 장 번호를 선택하세요. 읽을 수 있는 장은 강조 표시됩니다.")),
            GuideAction(Icons.Filled.ExpandMore, s.tabRead, text("En la parte superior del lector, tocá el nombre del libro y esta flecha para elegir otro capítulo.", "At the top of the reader, tap the book name and this arrow to choose another chapter.", "읽기 화면 위쪽의 책 이름과 아래 화살표를 눌러 다른 장을 선택하세요.")),
            GuideAction(Icons.AutoMirrored.Filled.KeyboardArrowLeft, s.previous, text("La flecha izquierda abre el capítulo anterior desde el final de la lectura.", "The left arrow opens the previous chapter from the end of the reading.", "읽기 화면 아래의 왼쪽 화살표는 이전 장을 엽니다.")),
            GuideAction(Icons.AutoMirrored.Filled.KeyboardArrowRight, s.next, text("La flecha derecha abre el capítulo siguiente.", "The right arrow opens the next chapter.", "오른쪽 화살표는 다음 장을 엽니다.")),
        )
        3 -> listOf(
            GuideAction(Icons.Filled.AutoStories, s.tabRead, text("El libro abierto lleva al lector de la traducción seleccionada.", "The open book takes you to the selected translation's reader.", "펼친 책 아이콘은 선택한 번역본의 읽기 화면을 엽니다.")),
            GuideAction(Icons.Filled.Translate, s.changeEdition, text("En el lector, este botón cambia entre las traducciones descargadas.", "In the reader, this button switches between downloaded translations.", "읽기 화면에서 이 버튼으로 다운로드한 번역본을 바꿉니다.")),
            GuideAction(Icons.Filled.FormatSize, s.textSettings, text("Tocá este botón para ajustar el tamaño del texto y mostrar u ocultar el original y las notas.", "Tap this button to adjust text size and show or hide the original and footnotes.", "이 버튼으로 글자 크기를 조절하고 원문과 각주 표시를 설정하세요.")),
            GuideAction(Icons.Filled.CheckCircle, s.markAsRead, text("Al terminar un capítulo, podés marcarlo como leído para registrar tu avance.", "When you finish a chapter, mark it as read to record your progress.", "장을 다 읽으면 읽음으로 표시해 진도를 기록하세요.")),
        )
        4 -> listOf(
            GuideAction(Icons.Filled.Search, s.search, text("Tocá la lupa y escribí al menos dos caracteres. La búsqueda usa el contenido descargado.", "Tap the magnifying glass and enter at least two characters. Search uses downloaded content.", "돋보기를 누르고 두 글자 이상 입력하세요. 다운로드한 내용에서 검색합니다.")),
            GuideAction(Icons.Filled.Close, s.clear, text("La X del campo de búsqueda borra lo escrito para empezar otra búsqueda.", "The X in the search field clears your text so you can start another search.", "검색창의 X는 입력한 글자를 지워 새로 검색할 수 있게 합니다.")),
        )
        5 -> listOf(
            GuideAction(Icons.Filled.BookmarkBorder, s.addBookmark, text("Primero tocá un versículo en el lector. Este icono guarda un marcador que encontrarás en Estudio.", "First tap a verse in the reader. This icon saves a bookmark you can find in Study.", "먼저 읽기 화면에서 절을 누르세요. 이 아이콘은 학습에서 찾을 수 있는 책갈피를 저장합니다.")),
            GuideAction(Icons.Filled.Highlight, s.highlights, text("Con un versículo seleccionado, elegí uno de los círculos de color para resaltarlo. Encontrá tus resaltados en Estudio.", "With a verse selected, choose a colored circle to highlight it. Find your highlights in Study.", "절을 선택한 후 색상 원을 눌러 강조하세요. 강조한 구절은 학습에서 확인할 수 있습니다.")),
            GuideAction(Icons.Filled.EditNote, s.note, text("Seleccioná un solo versículo y tocá la nota para escribir y guardar una reflexión.", "Select a single verse and tap the note icon to write and save a reflection.", "절 하나를 선택하고 메모 아이콘을 눌러 생각을 적고 저장하세요.")),
            GuideAction(Icons.Filled.ContentCopy, s.copy, text("Copiá los versículos seleccionados para pegarlos en otra aplicación.", "Copy the selected verses to paste them into another app.", "선택한 구절을 복사해 다른 앱에 붙여 넣으세요.")),
            GuideAction(Icons.Filled.Share, s.share, text("Abrí las opciones de Android para compartir los versículos seleccionados.", "Open Android's sharing options for the selected verses.", "선택한 구절을 공유할 Android 공유 메뉴를 엽니다.")),
            GuideAction(Icons.Filled.Bookmark, s.removeBookmark, text("El marcador lleno indica que el versículo ya está guardado. Tocá Quitar marcador para retirarlo.", "A filled bookmark means the verse is saved. Tap Remove bookmark to remove it.", "채워진 책갈피는 저장된 절을 나타냅니다. 책갈피 삭제를 눌러 해제하세요.")),
            GuideAction(Icons.Filled.Delete, s.delete, text("En Estudio, la papelera elimina el marcador o resaltado de esa fila.", "In Study, the trash can deletes the bookmark or highlight in that row.", "학습 화면에서 휴지통은 해당 행의 책갈피 또는 강조 표시를 삭제합니다.")),
            GuideAction(Icons.Filled.FormatColorReset, s.removeHighlight, text("Quitá el color de los versículos seleccionados.", "Remove highlighting from the selected verses.", "선택한 구절의 강조 색상을 지웁니다.")),
        )
        6 -> listOf(
            GuideAction(Icons.Filled.BarChart, s.tabProgress, text("Las barras abren Progreso. Allí ves capítulos leídos, racha y tiempo de lectura.", "The bars open Progress, where you can see chapters read, your streak and reading time.", "막대 아이콘은 진도 화면을 엽니다. 읽은 장, 연속 기록과 읽은 시간을 확인하세요.")),
            GuideAction(Icons.Filled.CalendarMonth, s.readingPlan, text("El calendario abre los planes de lectura. Elegí uno para organizar qué leer cada día.", "The calendar opens reading plans. Choose one to organize your daily reading.", "달력은 읽기 계획을 엽니다. 매일 읽을 분량을 정할 계획을 선택하세요.")),
            GuideAction(Icons.Filled.Add, s.dailyGoal, text("El signo más aumenta la cantidad de capítulos de tu meta diaria.", "The plus sign increases your daily chapter goal.", "더하기 버튼은 일일 목표 장수를 늘립니다.")),
            GuideAction(Icons.Filled.Remove, s.dailyGoal, text("El signo menos reduce la cantidad de capítulos de tu meta diaria.", "The minus sign decreases your daily chapter goal.", "빼기 버튼은 일일 목표 장수를 줄입니다.")),
        )
        else -> listOf(
            GuideAction(Icons.Filled.Settings, s.settings, text("El engranaje abre Ajustes. Cambiá el idioma, el tema y las opciones de lectura. También podés volver a ver esta guía.", "The gear opens Settings. Change language, theme and reading options. You can also reopen this guide.", "톱니바퀴는 설정을 엽니다. 언어, 테마와 읽기 옵션을 바꾸고 이 안내를 다시 볼 수 있습니다.")),
            GuideAction(Icons.Filled.Backup, s.exportProgress, text("Guardá un archivo con tu progreso, notas, marcadores y resaltados. Conservá una copia segura.", "Save a file with your progress, notes, bookmarks and highlights. Keep a safe copy.", "진도, 메모, 책갈피와 강조 표시를 파일로 저장하세요. 백업을 안전하게 보관하세요.")),
            GuideAction(Icons.Filled.Restore, s.importProgress, text("Elegí un archivo de copia exportado por la app para recuperar tus datos de estudio.", "Choose a backup file exported by the app to restore your study data.", "앱에서 내보낸 백업 파일을 선택해 학습 기록을 복원하세요.")),
            GuideAction(Icons.Filled.DeleteForever, s.resetProgress, text("Este botón pide confirmación para borrar el progreso de lectura. Revisá el aviso antes de confirmar.", "This button asks for confirmation to erase reading progress. Read the notice before confirming.", "이 버튼은 읽기 진도를 지우기 전에 확인을 요청합니다. 안내를 읽고 결정하세요.")),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualGuideScreen(s: Strings, copy: IntroCopy, page: Int, onPage: (Int) -> Unit, onFinish: () -> Unit) {
    var actionIndex by rememberSaveable(page) { mutableIntStateOf(0) }
    val actions = guideActions(s, page)
    val action = actions[actionIndex.coerceIn(actions.indices)]
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    val hint = when (s.lang) {
        "en" -> "Tap an icon to see what it does"
        "ko" -> "아이콘을 눌러 기능을 알아보세요"
        else -> "Tocá un icono para ver qué hace"
    }
    val tabs = listOf(
        Triple(Icons.Outlined.Home, s.tabHome, 0),
        Triple(Icons.AutoMirrored.Outlined.LibraryBooks, s.tabLibrary, 1),
        Triple(Icons.Outlined.AutoStories, s.tabRead, 3),
        Triple(Icons.Outlined.Bookmarks, s.tabStudy, 5),
        Triple(Icons.Outlined.BarChart, s.tabProgress, 6),
    )
    val activeTab = when (page) { 2 -> 1; 4, 7 -> -1; else -> page }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { onPage(page - 1) }, enabled = page > 0) { Text(copy.previous) }
                        Button(
                            onClick = { if (page == copy.pages.lastIndex) onFinish() else onPage(page + 1) },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (page == copy.pages.lastIndex) copy.finish else copy.next) }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding().verticalScroll(scroll)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(copy.guide, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onFinish) { Text(copy.skip) }
            }
            LinearProgressIndicator(progress = { (page + 1f) / copy.pages.size }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(copy.pages[page], Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(12.dp))
                Text("${page + 1} / ${copy.pages.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // The same navigation symbols and labels used in the app.
            Surface(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.appName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        FilledTonalIconButton(onClick = { onPage(4) }, colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (page == 4) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        )) { Icon(Icons.Filled.Search, s.search) }
                        FilledTonalIconButton(onClick = { onPage(7) }, colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (page == 7) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        )) { Icon(Icons.Filled.Settings, s.settings) }
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        tabs.forEach { (icon, label, target) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                FilledTonalIconButton(
                                    onClick = { onPage(target) },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = if (activeTab == target) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    ),
                                ) {
                                    val displayed = if (activeTab == target) when (target) {
                                        0 -> Icons.Filled.Home
                                        1 -> Icons.AutoMirrored.Filled.LibraryBooks
                                        3 -> Icons.Filled.AutoStories
                                        5 -> Icons.Filled.Bookmarks
                                        else -> Icons.Filled.BarChart
                                    } else icon
                                    Icon(displayed, label)
                                }
                                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEachIndexed { index, item ->
                    FilterChip(
                        selected = actionIndex == index,
                        onClick = {
                            actionIndex = index
                            scope.launch {
                                withFrameNanos { }
                                scroll.animateScrollTo(scroll.maxValue)
                            }
                        },
                        label = { Text(item.title) },
                        leadingIcon = { Icon(item.icon, null, Modifier.size(22.dp)) },
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(action.icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(action.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(action.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
