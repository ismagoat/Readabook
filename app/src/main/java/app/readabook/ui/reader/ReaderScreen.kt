package app.readabook.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.readabook.MainActivity
import app.readabook.ReadabookApp
import app.readabook.data.Book
import app.readabook.data.Highlight
import app.readabook.data.ReadingMode
import app.readabook.data.TextState
import app.readabook.pdf.PdfPages
import app.readabook.pdf.occurrencesBefore
import app.readabook.ui.ReadingTheme
import app.readabook.ui.notes.NotesPanel
import app.readabook.ui.readerColorScheme
import app.readabook.ui.readingTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(book: Book, app: ReadabookApp, onClose: () -> Unit) {
    val pages by produceState<Result<PdfPages>?>(null, book.id) {
        val opened = withContext(Dispatchers.IO) {
            runCatching { PdfPages.open(app.library.pdfFile(book.id), app.appScope) }
        }
        value = opened
        awaitDispose { opened.getOrNull()?.close() }
    }
    val result = pages
    val prefs by app.prefs.prefs.collectAsState()
    val theme = readingTheme(prefs.theme)
    when {
        result == null -> Box(Modifier.fillMaxSize().background(theme.background))
        result.isFailure -> Column(
            Modifier.fillMaxSize().background(theme.background).padding(40.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Ce livre n'a pas pu être ouvert.", color = theme.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onClose) { Text("Retour à la bibliothèque") }
        }
        else -> MaterialTheme(colorScheme = readerColorScheme(theme), typography = MaterialTheme.typography) {
            Reader(book.id, app, result.getOrThrow(), onClose)
        }
    }
}

/** Texte en attente dans le panneau « Demander à l'IA ». */
private data class ToolRequest(val text: String?, val page: Int)

@OptIn(FlowPreview::class)
@Composable
private fun Reader(bookId: String, app: ReadabookApp, pages: PdfPages, onClose: () -> Unit) {
    val books by app.library.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId } ?: return
    val prefs by app.prefs.prefs.collectAsState()
    val theme = readingTheme(prefs.theme)
    val state = remember(pages) { ReaderState(book, pages) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current

    val textState by produceState<TextState>(TextState.Preparing(0f), bookId) {
        app.text.observe(bookId).collect { value = it }
    }
    LaunchedEffect(textState) {
        (textState as? TextState.Ready)?.let { state.doc = it.doc }
    }
    val doc = state.doc
    val textUnavailable = doc != null && !doc.hasText
    val effectiveMode = if (textUnavailable) ReadingMode.PAGES else prefs.mode

    // Sauvegarde continue de la position.
    LaunchedEffect(state) {
        snapshotFlow { state.currentPage to state.currentBlock }
            .debounce(700)
            .collect { (page, block) -> app.library.updateProgress(bookId, page, block) }
    }
    DisposableEffect(state) {
        onDispose { app.library.updateProgress(bookId, state.currentPage, state.currentBlock) }
    }

    var chromeVisible by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var navTab by remember { mutableStateOf<Int?>(null) }
    var pendingTap by remember { mutableStateOf<Job?>(null) }
    var notesOpen by remember { mutableStateOf(false) }
    var openNoteId by remember { mutableStateOf<String?>(null) }
    var askRequest by remember { mutableStateOf<ToolRequest?>(null) }
    var goToPage by remember { mutableStateOf(false) }
    var speedOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    state.onReadingGesture = { if (chromeVisible) chromeVisible = false }

    // La barre d'actions de la sélection occupe le bas de l'écran : les menus lui laissent la place.
    LaunchedEffect(state.selection != null, state.activeHighlight != null) {
        if (state.selection != null || state.activeHighlight != null) chromeVisible = false
    }

    val selection = state.selection
    val active = state.activeHighlight
    val allNotes by app.notes.notes.collectAsState()
    val pageHasNote = remember(allNotes, state.currentPage, bookId) { allNotes.any { it.coversPage(bookId, state.currentPage) } }

    val systemOverlay = showSettings || navTab != null || askRequest != null || notesOpen
    ImmersiveWindow(chromeVisible || systemOverlay, theme, prefs.keepScreenOn, prefs.brightness)

    BackHandler(selection != null || active != null) { state.clearSelection() }
    BackHandler(notesOpen) { notesOpen = false }

    val activity = LocalActivity.current as MainActivity
    DisposableEffect(activity, prefs.volumeKeys, speedOpen) {
        activity.volumeHandler = if (prefs.volumeKeys) { direction ->
            // En lecture éclair, les touches de volume règlent la vitesse : + accélère, − ralentit.
            if (direction != 0 && speedOpen) {
                app.prefs.update { it.copy(speedWpm = (it.speedWpm - direction * SPEED_STEP).coerceIn(SPEED_MIN, SPEED_MAX)) }
            } else if (direction != 0) {
                state.turn(direction)
            }
            true
        } else null
        onDispose { activity.volumeHandler = null }
    }

    fun handleTap(position: Offset, size: IntSize, zoom: ZoomState?) {
        if (state.selection != null || state.activeHighlight != null) {
            state.clearSelection()
            return
        }
        if (chromeVisible) {
            chromeVisible = false
            return
        }
        val x = position.x / size.width
        val freeZoom = zoom?.isZoomed == true && !zoom.locked
        if (!freeZoom && prefs.tapZones) {
            if (x < 0.28f) {
                state.turn(-1)
                return
            }
            if (x > 0.72f) {
                state.turn(1)
                return
            }
        }
        state.highlight = null
        if (zoom == null) {
            chromeVisible = true
            return
        }
        if (pendingTap?.isActive == true) {
            pendingTap?.cancel()
            zoom.toggle(position, size)
        } else {
            pendingTap = scope.launch {
                delay(260)
                chromeVisible = true
            }
        }
    }

    fun selectedText(): Pair<String, Int>? =
        state.selection?.let { it.text to it.page } ?: state.activeHighlight?.let { it.text to it.page }

    fun addOrRecolor(color: Int) {
        val current = state.activeHighlight
        val sel = state.selection
        if (current != null) {
            app.notes.setHighlightColor(current.id, color)
        } else if (sel != null) {
            scope.launch {
                val occurrence = when {
                    sel.block >= 0 -> state.doc?.let { occurrencesBefore(it.blocks, sel.block, sel.start, sel.text) } ?: 0
                    sel.rects.isNotEmpty() -> state.pages.occurrenceAt(sel.page, sel.text, sel.rects.first())
                    else -> 0
                }
                app.notes.addHighlight(Highlight(UUID.randomUUID().toString(), bookId, sel.page, sel.text, color, sel.rects, occurrence = occurrence))
            }
        }
        state.clearSelection()
    }

    fun quote(text: String, page: Int) {
        openNoteId = app.notes.quote(bookId, page, text, openNoteId)
        state.clearSelection()
        notesOpen = true
        chromeVisible = false
    }

    Box(Modifier.fillMaxSize().background(theme.background)) {
        Crossfade(targetState = effectiveMode, animationSpec = tween(180), label = "mode") { mode ->
            if (mode == ReadingMode.PAGES) {
                PagesView(app, book, state, prefs, theme, chromeVisible) { p, s, z -> handleTap(p, s, z) }
            } else if (doc != null) {
                ReflowView(
                    app, book, state, doc, prefs, theme,
                    onShowPage = { page ->
                        state.jumpTo(page)
                        app.prefs.update { it.copy(mode = ReadingMode.PAGES) }
                    },
                    onTap = { p, s -> handleTap(p, s, null) },
                )
            } else {
                PreparingText(textState, theme) { app.prefs.update { it.copy(mode = ReadingMode.PAGES) } }
            }
        }

        ProgressFooter(state, theme, Modifier.align(Alignment.BottomCenter), visible = !chromeVisible && selection == null && active == null)

        NotesStrip(
            hasNote = pageHasNote,
            theme = theme,
            position = prefs.notesStripY,
            onMoved = { y -> app.prefs.update { it.copy(notesStripY = y) } },
            onOpen = {
                state.clearSelection()
                notesOpen = true
                chromeVisible = false
            },
            modifier = Modifier,
        )

        AnimatedVisibility(
            visible = selection != null || active != null,
            enter = slideInVertically(tween(180)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(140)) { it } + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(bottom = 16.dp),
        ) {
            SelectionBar(
                currentColor = active?.color,
                onColor = ::addOrRecolor,
                onQuote = { selectedText()?.let { (t, p) -> quote(t, p) } },
                onTranslate = {
                    selectedText()?.let { (t, _) ->
                        if (!openTranslation(context, t)) {
                            scope.launch { snackbar.showSnackbar("Installe Google Traduction ou un navigateur pour traduire ce texte") }
                        }
                    }
                },
                onAsk = {
                    selectedText()?.let { (t, p) -> askRequest = ToolRequest(t, p) }
                },
                onCopy = {
                    selectedText()?.let { (t, _) ->
                        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clip.setPrimaryClip(ClipData.newPlainText("Extrait", t))
                    }
                    state.clearSelection()
                },
                onDelete = active?.let { h ->
                    {
                        app.notes.removeHighlight(h.id)
                        state.clearSelection()
                    }
                },
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = slideInVertically(tween(200)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180)) { -it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val page = state.currentPage
            val marked = book.bookmarks.any { it.page == page }
            TopChrome(
                title = book.title,
                subtitle = doc?.chapterTitleFor(page),
                bookmarked = marked,
                onBack = onClose,
                onBookmark = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val label = doc?.blocks?.getOrNull(
                        state.currentBlock.takeIf { it >= 0 } ?: doc.blockForPage(page),
                    )?.text?.take(120).orEmpty()
                    app.library.toggleBookmark(bookId, page, state.currentBlock, label)
                    if (!marked) scope.launch { snackbar.showSnackbar("Signet ajouté à la page ${page + 1}") }
                },
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = slideInVertically(tween(200)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            BottomChrome(
                state = state,
                theme = theme,
                mode = effectiveMode,
                onToggleMode = {
                    if (textUnavailable && effectiveMode == ReadingMode.PAGES) {
                        scope.launch { snackbar.showSnackbar("Ce PDF est un scan : il ne contient que des images, sans texte à remettre en page") }
                    } else {
                        app.prefs.update { it.copy(mode = if (effectiveMode == ReadingMode.TEXT) ReadingMode.PAGES else ReadingMode.TEXT) }
                    }
                },
                onContents = { navTab = 0 },
                onSearch = { navTab = 2 },
                onDisplay = { showSettings = true },
                onAsk = { askRequest = ToolRequest(null, state.currentPage) },
                onGoToPage = { goToPage = true },
                onSpeed = {
                    when {
                        doc == null -> scope.launch { snackbar.showSnackbar("Le texte du livre est encore en préparation") }
                        !doc.hasText -> scope.launch { snackbar.showSnackbar("Ce PDF est un scan : il n'a pas de texte à faire défiler") }
                        else -> {
                            state.clearSelection()
                            chromeVisible = false
                            speedOpen = true
                        }
                    }
                },
            )
        }

        AnimatedVisibility(notesOpen, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { notesOpen = false },
            )
        }
        AnimatedVisibility(
            visible = notesOpen,
            enter = slideInHorizontally(tween(220)) { it },
            exit = slideOutHorizontally(tween(180)) { it },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            NotesPanel(
                app = app,
                book = book,
                currentPage = state.currentPage,
                openNoteId = openNoteId,
                onOpenNote = { openNoteId = it },
                onClose = { notesOpen = false },
                onJump = { page ->
                    state.jumpTo(page)
                    notesOpen = false
                },
                modifier = Modifier.fillMaxHeight().fillMaxWidth(0.88f).widthIn(max = 460.dp),
            )
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp))

        if (speedOpen && doc?.hasText == true) {
            SpeedReader(
                state, doc, prefs, theme,
                onSpeed = { wpm -> app.prefs.update { it.copy(speedWpm = wpm.coerceIn(SPEED_MIN, SPEED_MAX)) } },
                onClose = { speedOpen = false },
            )
        }

        if (!prefs.hintsSeen) {
            ReaderHints(theme) { app.prefs.update { it.copy(hintsSeen = true) } }
        }
    }

    if (showSettings) {
        SettingsSheet(prefs, effectiveMode, canUseText = !textUnavailable, onChange = { app.prefs.update(it) }, onDismiss = { showSettings = false })
    }
    navTab?.let { tab ->
        NavigationSheet(
            book = book,
            state = state,
            doc = doc,
            initialTab = tab,
            onRemoveBookmark = { mark -> app.library.removeBookmark(bookId, mark) },
            onDismiss = {
                navTab = null
                chromeVisible = false
            },
        )
    }
    askRequest?.let { request ->
        AskAiSheet(
            prefs = prefs,
            bookTitle = book.title,
            passage = request.text,
            pageText = doc?.let { d -> d.blocks.filter { it.page == request.page }.joinToString("\n") { it.text }.take(3000) }.orEmpty(),
            onSettings = { change -> app.prefs.update(change) },
            onSaveToNotes = { answer ->
                askRequest = null
                quote(answer, request.page)
            },
            onDismiss = {
                askRequest = null
                state.clearSelection()
            },
        )
    }
    if (goToPage) {
        GoToPageDialog(state.pageCount, onDismiss = { goToPage = false }) { page ->
            state.jumpTo(page)
            goToPage = false
        }
    }
}

/**
 * Fine bande sur le bord droit : la seule présence des notes à l'écran pendant la lecture.
 * La toucher ou la tirer vers la gauche ouvre les notes ; la faire glisser vers le haut ou le bas la déplace,
 * pour qu'elle ne gêne pas le geste « retour » d'Android à l'endroit où l'on a l'habitude de le faire.
 */
@Composable
private fun NotesStrip(
    hasNote: Boolean,
    theme: ReadingTheme,
    position: Float,
    onMoved: (Float) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val moved by rememberUpdatedState(onMoved)
    val open by rememberUpdatedState(onOpen)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val stripHeight = 150.dp
        val range = with(density) { (maxHeight - stripHeight).toPx() }.coerceAtLeast(1f)
        var dragY by remember { mutableStateOf<Float?>(null) }
        val y = dragY ?: (position.coerceIn(0f, 1f) * range)
        val dragging = dragY != null
        val color = if (hasNote || dragging) theme.accent else theme.accent.copy(alpha = 0.45f)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, y.roundToInt()) }
                .width(22.dp)
                .height(stripHeight)
                .systemGestureExclusion()
                .semantics {
                    contentDescription = if (hasNote) "Notes : une note concerne cette page" else "Notes"
                    onClick { open(); true }
                }
                .pointerInput(Unit) { detectTapGestures { open() } }
                .pointerInput(range) {
                    var totalX = 0f
                    var totalY = 0f
                    var start = 0f
                    var opened = false
                    detectDragGestures(
                        onDragStart = {
                            totalX = 0f
                            totalY = 0f
                            opened = false
                            start = position.coerceIn(0f, 1f) * range
                        },
                        onDragEnd = {
                            dragY?.let { moved(it / range) }
                            dragY = null
                        },
                        onDragCancel = { dragY = null },
                    ) { change, amount ->
                        change.consume()
                        totalX += amount.x
                        totalY += amount.y
                        if (dragY == null && !opened && totalX < -24f && -totalX > kotlin.math.abs(totalY)) {
                            opened = true
                            open()
                        } else if (!opened && (dragY != null || kotlin.math.abs(totalY) > 12f)) {
                            if (dragY == null) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragY = (start + totalY).coerceIn(0f, range)
                        }
                    }
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier
                    .width(if (dragging) 8.dp else if (hasNote) 6.dp else 4.dp)
                    .fillMaxHeight(if (hasNote || dragging) 0.8f else 0.5f)
                    .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun PreparingText(textState: TextState, theme: ReadingTheme, onUsePages: () -> Unit) {
    val progress = (textState as? TextState.Preparing)?.progress ?: 0f
    Column(
        Modifier.fillMaxSize().background(theme.background).padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Préparation du texte…", color = theme.text, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth(), color = theme.accent, trackColor = theme.faint.copy(alpha = 0.25f), drawStopIndicator = {})
        Spacer(Modifier.height(12.dp))
        Text("Cela n'arrive qu'à la première ouverture.", color = theme.faint, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onUsePages) { Text("Lire les pages originales en attendant", color = theme.accent) }
    }
}

@Composable
private fun ProgressFooter(state: ReaderState, theme: ReadingTheme, modifier: Modifier, visible: Boolean) {
    AnimatedVisibility(visible, modifier.fillMaxWidth(), enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
        val doc = state.doc
        val percent = if (state.pageCount <= 1) 100 else state.currentPage * 100 / (state.pageCount - 1)
        val minutes = if (doc?.hasText == true) {
            doc.minutesLeftFromBlock(state.currentBlock.takeIf { it >= 0 } ?: doc.blockForPage(state.currentPage))
        } else null
        val parts = buildList {
            add("p. ${state.currentPage + 1}/${state.pageCount}")
            add("$percent %")
            minutes?.takeIf { it > 0 }?.let { add(formatDuration(it)) }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, theme.background.copy(alpha = 0.96f), theme.background)))
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(top = 22.dp, bottom = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(parts.joinToString("  ·  "), color = theme.faint, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun formatDuration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min restantes"
    minutes % 60 == 0 -> "${minutes / 60} h restantes"
    else -> "${minutes / 60} h ${"%02d".format(minutes % 60)} restantes"
}

@Composable
private fun TopChrome(
    title: String,
    subtitle: String?,
    bookmarked: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour à la bibliothèque") }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onBookmark) {
                if (bookmarked) {
                    Icon(Icons.Filled.Bookmark, "Retirer le signet", tint = MaterialTheme.colorScheme.primary)
                } else {
                    Icon(Icons.Outlined.BookmarkBorder, "Ajouter un signet")
                }
            }
        }
    }
}

@Composable
private fun BottomChrome(
    state: ReaderState,
    theme: ReadingTheme,
    mode: ReadingMode,
    onToggleMode: () -> Unit,
    onContents: () -> Unit,
    onSearch: () -> Unit,
    onDisplay: () -> Unit,
    onAsk: () -> Unit,
    onGoToPage: () -> Unit,
    onSpeed: () -> Unit,
) {
    var preview by remember { mutableStateOf<Int?>(null) }
    val shown = preview ?: state.currentPage
    val toc = state.doc?.toc.orEmpty()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(top = 6.dp, bottom = 4.dp)) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = toc.any { it.page < state.currentPage },
                    onClick = {
                        // Si l'on est au milieu d'un chapitre, on revient à son début.
                        toc.lastOrNull { it.page < state.currentPage }?.let { state.jumpTo(it.page, it.block) }
                    },
                ) { Icon(Icons.Outlined.ChevronLeft, "Chapitre précédent") }
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = "Aller à une page", onClick = onGoToPage)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Page ${shown + 1} sur ${state.pageCount}", style = MaterialTheme.typography.labelLarge)
                    val chapter = state.doc?.chapterTitleFor(shown)
                    if (!chapter.isNullOrEmpty()) {
                        Text(chapter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(
                    enabled = toc.any { it.page > state.currentPage },
                    onClick = { toc.firstOrNull { it.page > state.currentPage }?.let { state.jumpTo(it.page, it.block) } },
                ) { Icon(Icons.Outlined.ChevronRight, "Chapitre suivant") }
            }
            if (state.pageCount > 1) {
                PageStrip(state, theme, onPreview = { preview = it })
            }
            state.returnPage?.let { page ->
                TextButton(onClick = { state.jumpBack() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Revenir à la page ${page + 1}")
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
                BarAction(Icons.AutoMirrored.Outlined.ViewList, "Sommaire", Modifier.weight(1f), onClick = onContents)
                BarAction(Icons.Outlined.Search, "Chercher", Modifier.weight(1f), onClick = onSearch)
                BarAction(
                    if (mode == ReadingMode.TEXT) Icons.Outlined.AutoStories else Icons.AutoMirrored.Outlined.Article,
                    if (mode == ReadingMode.TEXT) "Voir pages" else "Voir texte",
                    Modifier.weight(1f),
                    onClick = onToggleMode,
                )
                BarAction(Icons.Outlined.TextFields, "Affichage", Modifier.weight(1f), onClick = onDisplay)
                BarAction(Icons.Outlined.Bolt, "Éclair", Modifier.weight(1f), onClick = onSpeed)
                BarAction(Icons.Outlined.AutoAwesome, "Demander", Modifier.weight(1f), onClick = onAsk)
            }
        }
    }
}

@Composable
private fun GoToPageDialog(pageCount: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val page = input.trim().toIntOrNull()?.takeIf { it in 1..pageCount }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aller à la page") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { v -> input = v.filter(Char::isDigit).take(6) },
                singleLine = true,
                placeholder = { Text("1 à $pageCount") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(enabled = page != null, onClick = { page?.let { onGo(it - 1) } }) { Text("Y aller") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Les gestes qu'on ne devine pas : montrés une seule fois, à la première ouverture. */
@Composable
private fun ReaderHints(theme: ReadingTheme, onDone: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone)
            .safeDrawingPadding()
            .padding(28.dp),
    ) {
        Text(
            "Bande de couleur :\ntes notes  →\nFais-la glisser pour\nla déplacer",
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.End,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        Column(Modifier.align(Alignment.TopStart), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Hint("Au centre", "afficher les menus")
            Hint("Sur les bords", "page précédente ou suivante")
            Hint("Appui long", "sélectionner, surligner, citer, traduire")
            Hint("Pincer", "agrandir le texte, ou zoomer sur la page")
        }
        Button(onClick = onDone, modifier = Modifier.align(Alignment.BottomCenter)) { Text("Compris") }
    }
}

@Composable
private fun Hint(gesture: String, effect: String) {
    Column {
        Text(gesture, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(effect, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ImmersiveWindow(barsVisible: Boolean, theme: ReadingTheme, keepOn: Boolean, brightness: Float) {
    val view = LocalView.current
    val activity = LocalActivity.current!!
    val window = activity.window
    val controller = remember(view) { WindowCompat.getInsetsController(window, view) }
    SideEffect {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (barsVisible) controller.show(WindowInsetsCompat.Type.systemBars())
        else controller.hide(WindowInsetsCompat.Type.systemBars())
        val light = !theme.isDark
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
    }
    DisposableEffect(keepOn) {
        if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(brightness) {
        window.attributes = window.attributes.apply { screenBrightness = if (brightness < 0f) -1f else brightness }
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = -1f }
        }
    }
    DisposableEffect(Unit) {
        val dark = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
}
