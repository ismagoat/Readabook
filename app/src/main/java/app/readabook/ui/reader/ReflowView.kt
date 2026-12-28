package app.readabook.ui.reader

import android.graphics.Bitmap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.readabook.ReadabookApp
import app.readabook.data.BlockType
import app.readabook.data.Book
import app.readabook.data.Highlight
import app.readabook.data.ReaderPrefs
import app.readabook.data.ReadingFont
import app.readabook.data.ReflowDoc
import app.readabook.data.TextBlock
import app.readabook.pdf.foldForSearch
import app.readabook.pdf.locatePassage
import app.readabook.ui.HighlightColors
import app.readabook.ui.ReadingTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class Pos(val block: Int, val offset: Int) : Comparable<Pos> {
    override fun compareTo(other: Pos) = compareValuesBy(this, other, Pos::block, Pos::offset)
}

private data class Mark(val start: Int, val end: Int, val highlight: Highlight)

/** Le texte du livre remis en page pour l'écran : taille, police, marges et interligne au choix. */
@Composable
fun ReflowView(
    app: ReadabookApp,
    book: Book,
    state: ReaderState,
    doc: ReflowDoc,
    prefs: ReaderPrefs,
    theme: ReadingTheme,
    onShowPage: (Int) -> Unit,
    onTap: (Offset, IntSize) -> Unit,
) {
    val initial = remember {
        val b = state.currentBlock
        if (b in doc.blocks.indices && doc.blocks[b].page == state.currentPage) b else doc.blockForPage(state.currentPage)
    }
    val list = rememberLazyListState(initial)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val allHighlights by app.notes.highlights.collectAsState()
    val marks = remember(allHighlights, doc, book.id) {
        val out = HashMap<Int, MutableList<Mark>>()
        allHighlights.filter { it.bookId == book.id }.forEach { h ->
            locatePassage(doc.blocks, doc.blockForPage(h.page), h.text, h.occurrence).forEach { r ->
                out.getOrPut(r.block) { mutableListOf() } += Mark(r.start, r.end, h)
            }
        }
        out as Map<Int, List<Mark>>
    }

    val family = if (prefs.font == ReadingFont.SERIF) FontFamily.Serif else FontFamily.SansSerif
    val locale = remember(doc.language) { LocaleList(doc.language) }
    val baseStyle = remember(prefs, theme, locale) {
        TextStyle(
            color = theme.text,
            fontFamily = family,
            fontSize = prefs.fontSize.sp,
            lineHeight = (prefs.fontSize * prefs.lineHeight).sp,
            letterSpacing = if (prefs.font == ReadingFont.AIRY) 0.03.em else 0.em,
            localeList = locale,
            hyphens = if (prefs.justify) Hyphens.Auto else Hyphens.None,
            lineBreak = LineBreak.Paragraph,
            textAlign = if (prefs.justify) TextAlign.Justify else TextAlign.Start,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
    }

    // Quand la taille change, on garde sous les yeux le même endroit du paragraphe (sa hauteur suit le carré de la taille).
    val lastSize = remember { intArrayOf(prefs.fontSize) }
    if (lastSize[0] != prefs.fontSize) {
        val ratio = prefs.fontSize.toFloat() / lastSize[0]
        lastSize[0] = prefs.fontSize
        SideEffect { list.requestScrollToItem(list.firstVisibleItemIndex, (list.firstVisibleItemScrollOffset * ratio * ratio).roundToInt()) }
    }

    // Taille en cours de pincement ; elle s'efface peu après, avec l'indication à l'écran.
    var pinchSize by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(pinchSize) {
        if (pinchSize != null) {
            delay(900)
            pinchSize = null
        }
    }

    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect { index ->
            doc.blocks.getOrNull(index)?.let { state.reportPosition(it.page, index) }
        }
    }
    LaunchedEffect(list) {
        state.jumps.collect {
            val b = state.currentBlock
            list.scrollToItem(if (b in doc.blocks.indices) b else doc.blockForPage(state.currentPage))
        }
    }

    // Géométrie des paragraphes affichés : c'est elle qui relie un point de l'écran à une lettre du texte.
    val layouts = remember { HashMap<Int, TextLayoutResult>() }
    val coords = remember { HashMap<Int, LayoutCoordinates>() }
    var container by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun hit(p: Offset, exact: Boolean = false): Pos? {
        val root = container ?: return null
        var best: Pos? = null
        var bestDistance = Float.MAX_VALUE
        for ((block, layout) in layouts) {
            val c = coords[block]?.takeIf { it.isAttached } ?: continue
            val local = c.localPositionOf(root, p)
            val h = layout.size.height.toFloat()
            val d = when {
                local.y < 0f -> -local.y
                local.y > h -> local.y - h
                else -> 0f
            }
            if (d < bestDistance) {
                bestDistance = d
                best = Pos(block, layout.getOffsetForPosition(local))
            }
        }
        return if (exact && bestDistance > 0f) null else best
    }

    fun caret(pos: Pos): Offset? {
        val root = container ?: return null
        val layout = layouts[pos.block] ?: return null
        val c = coords[pos.block]?.takeIf { it.isAttached } ?: return null
        val rect = layout.getCursorRect(pos.offset.coerceIn(0, layout.layoutInput.text.length))
        return root.localPositionOf(c, Offset(rect.left, rect.bottom))
    }

    fun extract(a: Pos, b: Pos): String = buildString {
        for (i in a.block..b.block) {
            val text = doc.blocks[i].text
            val from = if (i == a.block) a.offset else 0
            val to = if (i == b.block) b.offset else text.length
            if (text.isEmpty() || from >= to) continue
            if (isNotEmpty()) append("\n")
            append(text.substring(from.coerceAtMost(text.length), to.coerceAtMost(text.length)))
        }
    }

    fun setRange(a: Pos, b: Pos) {
        val (s, e) = if (a <= b) a to b else b to a
        if (s == e) return
        state.selection = ReaderSelection(extract(s, e), doc.blocks[s.block].page, s.block, s.offset, e.block, e.offset)
    }

    fun onLongPress(p: Offset) {
        val at = hit(p, exact = true) ?: return
        val layout = layouts[at.block] ?: return
        val word = layout.getWordBoundary(at.offset.coerceAtMost((layout.layoutInput.text.length - 1).coerceAtLeast(0)))
        if (word.collapsed) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        state.activeHighlight = null
        setRange(Pos(at.block, word.start), Pos(at.block, word.end))
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .onGloballyPositioned { container = it },
    ) {
        val viewport = with(LocalDensity.current) { maxHeight.toPx() }
        val widthPx = with(LocalDensity.current) { (maxWidth - (prefs.marginDp * 2).dp).toPx() }.roundToInt()
        LaunchedEffect(list, viewport) {
            state.turns.collect { direction ->
                scope.launch { list.animateScrollBy(direction * viewport * 0.9f, tween(300)) }
            }
        }
        val cutout = WindowInsets.displayCutout.asPaddingValues()
        val selection = state.selection?.takeIf { it.block >= 0 }

        ReaderGestureLayer(
            zoom = null,
            isScrolling = { list.isScrollInProgress },
            onTap = { p, s ->
                val at = if (state.selection == null && state.activeHighlight == null) hit(p, exact = true) else null
                val mark = at?.let { marks[it.block]?.firstOrNull { m -> it.offset in m.start until m.end } }
                if (mark != null) state.activeHighlight = mark.highlight else onTap(p, s)
            },
            onLongPress = ::onLongPress,
            onLongPressDrag = { p ->
                val sel = state.selection
                if (sel != null && sel.block >= 0) hit(p)?.let { at ->
                    val start = Pos(sel.block, sel.start)
                    val end = Pos(sel.blockEnd, sel.end)
                    if (at < start) setRange(at, end) else setRange(start, at)
                }
            },
            onScrollStart = { state.onReadingGesture() },
            onPinch = { factor ->
                val size = ((pinchSize ?: prefs.fontSize.toFloat()) * factor).coerceIn(FONT_MIN.toFloat(), FONT_MAX.toFloat())
                pinchSize = size
                val rounded = size.roundToInt()
                if (rounded != prefs.fontSize) app.prefs.update { it.copy(fontSize = rounded) }
            },
        ) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(
                    start = prefs.marginDp.dp,
                    end = prefs.marginDp.dp,
                    top = cutout.calculateTopPadding() + 36.dp,
                    bottom = cutout.calculateBottomPadding() + 72.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(doc.blocks, key = { i, _ -> i }, contentType = { _, b -> b.type }) { index, block ->
                    DisposableEffect(index) {
                        onDispose {
                            layouts.remove(index)
                            coords.remove(index)
                        }
                    }
                    val range = selection?.let {
                        when {
                            index < it.block || index > it.blockEnd -> null
                            else -> (if (index == it.block) it.start else 0) to (if (index == it.blockEnd) it.end else block.text.length)
                        }
                    }
                    Block(
                        state, block, doc.blocks.getOrNull(index - 1), baseStyle, prefs, theme, widthPx,
                        marks[index], range, onShowPage,
                        onLayout = { layouts[index] = it },
                        onPlaced = { coords[index] = it },
                    )
                }
            }
        }

        if (pinchSize != null) {
            Text(
                "Taille du texte : ${prefs.fontSize}",
                color = theme.background,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(theme.text.copy(alpha = 0.88f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        // Poignées : on peut les tirer jusqu'au bord de l'écran pour étendre la sélection au-delà.
        if (selection != null) {
            var dragPoint by remember { mutableStateOf<Offset?>(null) }
            var dragStart by remember { mutableStateOf(false) }
            val start = Pos(selection.block, selection.start)
            val end = Pos(selection.blockEnd, selection.end)
            fun apply(p: Offset) {
                val at = hit(p) ?: return
                val s = state.selection ?: return
                val a = Pos(s.block, s.start)
                val b = Pos(s.blockEnd, s.end)
                if (dragStart) {
                    if (at > b) dragStart = false
                    setRange(at, b)
                } else {
                    if (at < a) dragStart = true
                    setRange(a, at)
                }
            }
            LaunchedEffect(dragPoint != null) {
                while (dragPoint != null) {
                    val p = dragPoint ?: break
                    val edge = viewport * 0.1f
                    val step = when {
                        p.y < edge -> -18f
                        p.y > viewport - edge -> 18f
                        else -> 0f
                    }
                    if (step != 0f) {
                        list.scrollBy(step)
                        apply(p)
                    }
                    delay(16)
                }
            }
            SelectionHandle(
                position = { list.firstVisibleItemScrollOffset; caret(start) },
                color = theme.accent,
                onDrag = { p ->
                    dragStart = true
                    dragPoint = p
                    apply(p)
                },
                onDragEnd = { dragPoint = null },
            )
            SelectionHandle(
                position = { list.firstVisibleItemScrollOffset; caret(end) },
                color = theme.accent,
                onDrag = { p ->
                    dragStart = false
                    dragPoint = p
                    apply(p)
                },
                onDragEnd = { dragPoint = null },
            )
        }
    }
}

@Composable
private fun Block(
    state: ReaderState,
    block: TextBlock,
    previous: TextBlock?,
    base: TextStyle,
    prefs: ReaderPrefs,
    theme: ReadingTheme,
    widthPx: Int,
    marks: List<Mark>?,
    selected: Pair<Int, Int>?,
    onShowPage: (Int) -> Unit,
    onLayout: (TextLayoutResult) -> Unit,
    onPlaced: (LayoutCoordinates) -> Unit,
) {
    when (block.type) {
        BlockType.PARAGRAPH -> {
            val annotated = rememberStyled(block, state.highlight, theme, marks, selected)
            val gap = (prefs.fontSize * prefs.lineHeight * 0.55f).dp
            Text(
                annotated,
                style = base,
                onTextLayout = onLayout,
                modifier = Modifier
                    .padding(top = if (previous?.type == BlockType.PARAGRAPH) gap else 0.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned(onPlaced),
            )
        }
        BlockType.H1, BlockType.H2, BlockType.H3 -> {
            val scale = when (block.type) {
                BlockType.H1 -> 1.55f
                BlockType.H2 -> 1.3f
                else -> 1.12f
            }
            val top = when (block.type) {
                BlockType.H1 -> 52.dp
                BlockType.H2 -> 36.dp
                else -> 24.dp
            }
            Text(
                rememberStyled(block, state.highlight, theme, marks, selected),
                style = base.copy(
                    fontSize = (prefs.fontSize * scale).sp,
                    lineHeight = (prefs.fontSize * scale * 1.25f).sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Start,
                    hyphens = Hyphens.None,
                    lineBreak = LineBreak.Heading,
                ),
                onTextLayout = onLayout,
                modifier = Modifier
                    .padding(top = if (previous == null) 0.dp else top, bottom = 14.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned(onPlaced),
            )
        }
        BlockType.PAGE_IMAGE -> PageIllustration(state, block.page, widthPx, theme)
        BlockType.FIGURE_LINK -> {
            AssistChip(
                onClick = { onShowPage(block.page) },
                label = { Text("Illustration page ${block.page + 1} : voir la page", color = theme.accent) },
                colors = AssistChipDefaults.assistChipColors(containerColor = Color.Transparent),
                border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = theme.faint.copy(alpha = 0.5f)),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun PageIllustration(state: ReaderState, page: Int, widthPx: Int, theme: ReadingTheme) {
    val filter = remember(theme) { ColorFilter.colorMatrix(theme.pageFilter) }
    val bitmap by produceState<Bitmap?>(state.pages.cached(page, widthPx, true), page, widthPx) {
        value = state.pages.render(page, widthPx, true)
    }
    val current = bitmap
    val ratio = current?.let { it.width.toFloat() / it.height } ?: state.pages.knownRatio(page, true)
    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp).aspectRatio(ratio)) {
        if (current != null) {
            Image(current.asImageBitmap(), "Illustration, page ${page + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = filter)
        }
    }
}

@Composable
private fun rememberStyled(
    block: TextBlock,
    query: String?,
    theme: ReadingTheme,
    marks: List<Mark>?,
    selected: Pair<Int, Int>?,
): AnnotatedString = remember(block, query, theme, marks, selected) {
    if (block.spans.isEmpty() && query == null && marks == null && selected == null) return@remember AnnotatedString(block.text)
    val length = block.text.length
    buildAnnotatedString {
        append(block.text)
        block.spans.forEach { s ->
            if (s.end <= length) {
                addStyle(
                    SpanStyle(
                        fontWeight = if (s.bold) FontWeight.SemiBold else null,
                        fontStyle = if (s.italic) FontStyle.Italic else null,
                    ),
                    s.start, s.end,
                )
            }
        }
        marks?.forEach { m ->
            val color = HighlightColors[m.highlight.color.coerceIn(0, HighlightColors.lastIndex)]
            addStyle(SpanStyle(background = color.copy(alpha = 0.4f)), m.start.coerceAtMost(length), m.end.coerceAtMost(length))
        }
        if (!query.isNullOrBlank()) {
            val folded = foldForSearch(block.text)
            val needle = foldForSearch(query)
            var at = folded.indexOf(needle)
            while (at >= 0) {
                addStyle(SpanStyle(background = theme.accent.copy(alpha = 0.32f)), at, at + needle.length)
                at = folded.indexOf(needle, at + needle.length)
            }
        }
        if (selected != null) {
            addStyle(SpanStyle(background = theme.accent.copy(alpha = 0.3f)), selected.first.coerceAtMost(length), selected.second.coerceAtMost(length))
        }
    }
}
