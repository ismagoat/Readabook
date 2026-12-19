package app.readabook.ui.reader

import android.graphics.Bitmap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.readabook.ReadabookApp
import app.readabook.data.Book
import app.readabook.data.Highlight
import app.readabook.data.PageLayout
import app.readabook.data.PageRect
import app.readabook.data.ReaderPrefs
import app.readabook.pdf.SelectionAnchor
import app.readabook.ui.HighlightColors
import app.readabook.ui.ReadingTheme
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Le PDF tel qu'il a été composé, avec ses images et sa mise en page. */
@OptIn(FlowPreview::class)
@Composable
fun PagesView(
    app: ReadabookApp,
    book: Book,
    state: ReaderState,
    prefs: ReaderPrefs,
    theme: ReadingTheme,
    chromeVisible: Boolean,
    onTap: (Offset, IntSize, ZoomState) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val zoom = remember { ZoomState(scope) }
    val filter = remember(theme) { ColorFilter.colorMatrix(theme.pageFilter) }
    val haptics = LocalHapticFeedback.current
    val allHighlights by app.notes.highlights.collectAsState()
    val highlights = remember(allHighlights, book.id) { allHighlights.filter { it.bookId == book.id } }

    val pageCoords = remember { HashMap<Int, LayoutCoordinates>() }
    var container by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var selectJob by remember { mutableStateOf<Job?>(null) }

    /** Point de l'écran → page touchée et position en fractions de la page entière. */
    fun pointOnPage(p: Offset, onlyPage: Int? = null): Pair<Int, Offset>? {
        val root = container ?: return null
        for ((page, coords) in pageCoords) {
            if (!coords.isAttached || (onlyPage != null && page != onlyPage)) continue
            val local = coords.localPositionOf(root, p)
            val w = coords.size.width.toFloat()
            val h = coords.size.height.toFloat()
            if (onlyPage == null && (local.x !in 0f..w || local.y !in 0f..h)) continue
            val region = state.pages.knownRegion(page, prefs.cropMargins) ?: continue
            val u = (local.x / w).coerceIn(0f, 1f)
            val v = (local.y / h).coerceIn(0f, 1f)
            return page to Offset(region.left + u * region.width(), region.top + v * region.height())
        }
        return null
    }

    /** Position sur la page (fractions) → point de l'écran, pour placer les poignées. */
    fun pointOnScreen(page: Int, f: Offset): Offset? {
        val root = container ?: return null
        val coords = pageCoords[page]?.takeIf { it.isAttached } ?: return null
        val region = state.pages.knownRegion(page, prefs.cropMargins) ?: return null
        val local = Offset(
            (f.x - region.left) / region.width() * coords.size.width,
            (f.y - region.top) / region.height() * coords.size.height,
        )
        return root.localPositionOf(coords, local)
    }

    fun updateSelection(page: Int, a: SelectionAnchor, b: SelectionAnchor) {
        selectJob?.cancel()
        selectJob = scope.launch {
            val result = state.pages.select(page, a, b) ?: return@launch
            state.selection = ReaderSelection(result.text, page, anchorA = result.start, anchorB = result.stop, rects = result.rects)
        }
    }

    /** Le doigt déplace une extrémité ; l'autre reste accrochée à son caractère. */
    fun dragEnd(p: Offset) {
        val sel = state.selection ?: return
        val a = sel.anchorA ?: return
        pointOnPage(p, sel.page)?.let { (_, f) -> updateSelection(sel.page, a, SelectionAnchor(-1, f.x, f.y)) }
    }

    fun dragStart(p: Offset) {
        val sel = state.selection ?: return
        val b = sel.anchorB ?: return
        pointOnPage(p, sel.page)?.let { (_, f) -> updateSelection(sel.page, SelectionAnchor(-1, f.x, f.y), b) }
    }

    fun onLongPress(p: Offset) {
        val (page, f) = pointOnPage(p) ?: return
        scope.launch {
            val touch = SelectionAnchor(-1, f.x, f.y)
            val result = state.pages.select(page, touch, touch) ?: return@launch
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            state.activeHighlight = null
            // Le système renvoie le caractère touché : on accroche la sélection aux bords du mot entier.
            val first = result.rects.first()
            val last = result.rects.last()
            state.selection = ReaderSelection(
                result.text, page,
                anchorA = SelectionAnchor(-1, first.l + 0.004f, (first.t + first.b) / 2),
                anchorB = SelectionAnchor(-1, last.r - 0.004f, (last.t + last.b) / 2),
                rects = result.rects,
            )
        }
    }

    fun hitHighlight(p: Offset): Highlight? {
        val (page, f) = pointOnPage(p) ?: return null
        return highlights.firstOrNull { h ->
            h.page == page && h.rects.any { f.x in it.l..it.r && f.y in it.t..it.b }
        }
    }

    val tapHandler: (Offset, IntSize) -> Unit = { p, s ->
        val hit = if (state.selection == null && state.activeHighlight == null) hitHighlight(p) else null
        if (hit != null) state.activeHighlight = hit else onTap(p, s, zoom)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .onGloballyPositioned { container = it },
    ) {
        val density = LocalDensity.current
        val baseWidth = with(density) { maxWidth.toPx() }.roundToInt()
        val viewportPx = with(density) { maxHeight.toPx() }
        zoom.viewport = IntSize(baseWidth, viewportPx.roundToInt())

        // Le cadrage verrouillé de ce livre est retrouvé à l'ouverture, puis enregistré à chaque changement.
        LaunchedEffect(baseWidth) {
            if (book.zoomLocked && !zoom.isZoomed) zoom.restore(book.zoomScale, book.zoomX, zoom.viewport)
        }
        LaunchedEffect(Unit) {
            snapshotFlow { Triple(zoom.locked, zoom.scale, zoom.offset.x) }
                .drop(1)
                .debounce(500)
                .collect { (locked, scale, x) ->
                    app.library.saveZoom(book.id, locked, if (locked) scale else 1f, if (locked) x / baseWidth else 0f)
                }
        }

        // La page est redessinée plus finement dès qu'on zoome, sans jamais perdre l'image précédente.
        val detail = when {
            zoom.scale > 2.2f -> 2.5f
            zoom.scale > 1.3f -> 1.75f
            else -> 1f
        }
        val renderWidth = (baseWidth * detail).roundToInt()

        val page: @Composable (Int, Modifier) -> Unit = { index, modifier ->
            PageImage(state, index, renderWidth, prefs.cropMargins, filter, highlights, modifier, pageCoords)
        }

        if (prefs.layout == PageLayout.CONTINUOUS) {
            val list = rememberLazyListState(state.currentPage)
            zoom.onScrollY = { dy ->
                val consumed = list.dispatchRawDelta(-dy / zoom.scale)
                dy + consumed * zoom.scale
            }
            LaunchedEffect(list) {
                snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect { index ->
                    if (index != state.currentPage) state.reportPosition(index, -1)
                }
            }
            LaunchedEffect(list) {
                state.jumps.collect {
                    if (!zoom.locked) zoom.reset()
                    list.scrollToItem(state.currentPage)
                }
            }
            LaunchedEffect(list) {
                state.turns.collect { direction ->
                    scope.launch { list.animateScrollBy(direction * viewportPx / zoom.scale * 0.88f, tween(320)) }
                }
            }
            ReaderGestureLayer(
                zoom = zoom,
                isScrolling = { list.isScrollInProgress },
                onTap = tapHandler,
                onLongPress = ::onLongPress,
                onLongPressDrag = ::dragEnd,
                onScrollStart = { state.onReadingGesture() },
            ) {
                LazyColumn(
                    state = list,
                    userScrollEnabled = !zoom.isZoomed,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = WindowInsets.displayCutout.asPaddingValues(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.pageCount, key = { it }) { index -> page(index, Modifier.fillMaxWidth()) }
                }
            }
        } else {
            val pager = rememberPagerState(initialPage = state.currentPage) { state.pageCount }
            zoom.onScrollY = null
            LaunchedEffect(pager) {
                snapshotFlow { pager.currentPage }.distinctUntilChanged().collect { index ->
                    if (!zoom.locked) zoom.reset()
                    if (index != state.currentPage) state.reportPosition(index, -1)
                }
            }
            LaunchedEffect(pager) { state.jumps.collect { pager.scrollToPage(state.currentPage) } }
            LaunchedEffect(pager) {
                state.turns.collect { direction ->
                    if (zoom.locked && zoom.canPan(direction)) {
                        zoom.panBy(Offset(0f, -direction * viewportPx * 0.85f), zoom.viewport)
                    } else {
                        val target = (pager.currentPage + direction).coerceIn(0, state.pageCount - 1)
                        if (target != pager.currentPage) {
                            if (zoom.locked) zoom.alignVertically(top = direction > 0)
                            scope.launch { pager.animateScrollToPage(target) }
                        }
                    }
                }
            }
            ReaderGestureLayer(
                zoom = zoom,
                isScrolling = { pager.isScrollInProgress },
                onTap = tapHandler,
                onLongPress = ::onLongPress,
                onLongPressDrag = ::dragEnd,
                onScrollStart = { state.onReadingGesture() },
                onHorizontalSwipe = { direction ->
                    val target = (pager.currentPage + direction).coerceIn(0, state.pageCount - 1)
                    if (target != pager.currentPage) {
                        zoom.alignVertically(top = true)
                        scope.launch { pager.animateScrollToPage(target) }
                    }
                },
            ) {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = !zoom.isZoomed,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { index ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { page(index, Modifier) }
                }
            }
        }

        // Prépare les pages voisines : tourner la page ne doit jamais faire attendre.
        LaunchedEffect(state.currentPage, baseWidth, prefs.cropMargins) {
            for (index in listOf(state.currentPage + 1, state.currentPage + 2, state.currentPage - 1)) {
                state.pages.render(index, baseWidth, prefs.cropMargins)
            }
        }

        // Poignées de sélection.
        val sel = state.selection
        if (sel?.anchorA != null && sel.rects.isNotEmpty()) {
            val first = sel.rects.first()
            val last = sel.rects.last()
            SelectionHandle(
                position = { zoom.scale; zoom.offset; pointOnScreen(sel.page, Offset(first.l, first.b)) },
                color = theme.accent,
                onDrag = ::dragStart,
            )
            SelectionHandle(
                position = { zoom.scale; zoom.offset; pointOnScreen(sel.page, Offset(last.r, last.b)) },
                color = theme.accent,
                onDrag = ::dragEnd,
            )
        }

        // Verrou du zoom : proposé dès qu'on zoome, discret une fois actif.
        if (zoom.isZoomed && !chromeVisible && sel == null) {
            ZoomLockButton(
                locked = zoom.locked,
                theme = theme,
                onToggle = { zoom.locked = !zoom.locked },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun ZoomLockButton(locked: Boolean, theme: ReadingTheme, onToggle: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(20.dp),
        color = theme.background.copy(alpha = if (locked) 0.55f else 0.94f),
        contentColor = if (locked) theme.faint else theme.accent,
        shadowElevation = if (locked) 0.dp else 3.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (locked) "Déverrouiller le zoom" else null, Modifier.size(18.dp))
            if (!locked) {
                Spacer(Modifier.width(6.dp))
                Text("Verrouiller le zoom", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun PageImage(
    state: ReaderState,
    page: Int,
    width: Int,
    crop: Boolean,
    filter: ColorFilter,
    highlights: List<Highlight>,
    modifier: Modifier,
    coordsMap: HashMap<Int, LayoutCoordinates>,
) {
    var bitmap by remember(page, crop) { mutableStateOf<Bitmap?>(state.pages.cached(page, width, crop)) }
    LaunchedEffect(page, width, crop) {
        state.pages.render(page, width, crop)?.let { bitmap = it }
    }
    DisposableEffect(page) { onDispose { coordsMap.remove(page) } }

    val current = bitmap
    val ratio = current?.let { it.width.toFloat() / it.height } ?: state.pages.knownRatio(page, crop)

    // Les surlignages faits en mode Texte n'ont pas encore de position sur la page : on les y retrouve.
    val nearby = remember(highlights, page) { highlights.filter { it.page == page || (it.page == page - 1 && it.rects.isEmpty()) } }
    val query = state.highlight
    val marks by produceState<List<Pair<PageRect, Color>>>(emptyList(), nearby, query, page) {
        val out = mutableListOf<Pair<PageRect, Color>>()
        for (h in nearby) {
            val color = HighlightColors[h.color.coerceIn(0, HighlightColors.lastIndex)]
            val rects = when {
                h.rects.isNotEmpty() -> h.rects
                h.page == page -> state.pages.locatePassage(page, h.text, h.occurrence)
                // Le texte remis en page date un paragraphe de sa première page : le passage peut être plus loin.
                state.pages.locatePassage(h.page, h.text, h.occurrence).isEmpty() -> state.pages.locatePassage(page, h.text, h.occurrence)
                else -> state.pages.locatePassage(page, h.text, continuation = true)
            }
            rects.forEach { out += it to color }
        }
        if (!query.isNullOrBlank()) state.pages.findRects(page, query).forEach { out += it to HighlightColors[0] }
        value = out
    }
    val selection = state.selection?.takeIf { it.page == page }?.rects.orEmpty()
    val selectionColor = MaterialTheme.colorScheme.primary

    Box(modifier.aspectRatio(ratio).onGloballyPositioned { coordsMap[page] = it }) {
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = "Page ${page + 1}",
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.High,
                colorFilter = filter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (marks.isNotEmpty() || selection.isNotEmpty()) {
            val region = state.pages.knownRegion(page, crop)
            if (region != null) {
                Canvas(Modifier.fillMaxSize()) {
                    fun mark(r: PageRect, color: Color, alpha: Float) {
                        val x0 = (r.l - region.left) / region.width() * size.width
                        val y0 = (r.t - region.top) / region.height() * size.height
                        val x1 = (r.r - region.left) / region.width() * size.width
                        val y1 = (r.b - region.top) / region.height() * size.height
                        drawRoundRect(color.copy(alpha = alpha), Offset(x0, y0), Size(x1 - x0, y1 - y0), CornerRadius(3f))
                    }
                    marks.forEach { (r, c) -> mark(r, c, 0.38f) }
                    selection.forEach { mark(it, selectionColor, 0.3f) }
                }
            }
        }
    }
}
