package app.readabook.ui.reader

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.readabook.data.ReaderPrefs
import app.readabook.data.ReadingFont
import app.readabook.data.ReflowDoc
import app.readabook.pdf.SpeedPos
import app.readabook.pdf.SpeedText
import app.readabook.pdf.pivotIndex
import app.readabook.ui.ReadingTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

const val SPEED_MIN = 100
const val SPEED_MAX = 1000
const val SPEED_STEP = 25

/**
 * Lecture éclair : les mots se succèdent au même endroit, une lettre rouge pour point fixe,
 * si bien que l'œil n'a plus à parcourir les lignes. En pause, le paragraphe réapparaît autour du mot.
 */
@Composable
fun SpeedReader(
    state: ReaderState,
    doc: ReflowDoc,
    prefs: ReaderPrefs,
    theme: ReadingTheme,
    onSpeed: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val text by produceState<SpeedText?>(null, doc) { value = withContext(Dispatchers.Default) { SpeedText(doc) } }
    val start = remember(text) {
        val block = state.currentBlock.takeIf { it in doc.blocks.indices && doc.blocks[it].page == state.currentPage }
            ?: doc.blockForPage(state.currentPage)
        text?.startAt(block)
    }
    var pos by remember(start) { mutableStateOf(start) }
    var playing by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val wpm by rememberUpdatedState(prefs.speedWpm)

    fun moveTo(p: SpeedPos) {
        pos = p
        finished = false
    }

    fun toggle() {
        if (finished) start?.let(::moveTo) else playing = !playing && pos != null
    }

    fun close() {
        // Le livre se rouvre là où la lecture éclair s'est arrêtée.
        pos?.takeIf { it != start }?.let { state.moveTo(doc.blocks[it.block].page, it.block) }
        onClose()
    }

    BackHandler { close() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { playing = false }

    val view = LocalView.current
    DisposableEffect(playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(playing, text) {
        val book = text ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        var deadline = SystemClock.uptimeMillis().toDouble()
        var shown = 0
        while (true) {
            val current = pos ?: break
            // Départ en douceur : l'œil a besoin de quelques mots pour prendre le rythme.
            val warmUp = 1f + 0.8f * (1f - shown / 8f).coerceAtLeast(0f)
            deadline += 60_000.0 / wpm / book.meanWeight * book.word(current).weight * warmUp
            val wait = (deadline - SystemClock.uptimeMillis()).toLong()
            if (wait > 0) delay(wait) else deadline = SystemClock.uptimeMillis().toDouble()
            // L'utilisateur a changé de phrase pendant l'attente : on repart de son choix.
            if (pos != current) continue
            val next = book.next(current)
            if (next == null) {
                playing = false
                finished = true
                break
            }
            pos = next
            shown++
        }
    }

    // La progression du livre suit, même si l'application est quittée en route.
    LaunchedEffect(pos?.block) {
        pos?.takeIf { it.block != start?.block }?.let { state.reportPosition(doc.blocks[it.block].page, it.block) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = if (playing) "Mettre en pause" else "Lancer la lecture",
                onClick = ::toggle,
            )
            .safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val quiet by animateFloatAsState(if (playing) 0.35f else 1f, label = "quiet")
        val book = text
        val at = pos

        Row(Modifier.fillMaxWidth().alpha(quiet).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::close) { Icon(Icons.Outlined.Close, "Quitter la lecture éclair", tint = theme.text) }
            Text("Lecture éclair", color = theme.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (book != null && at != null) {
                Text(
                    "p. ${doc.blocks[at.block].page + 1}  ·  ${timeLeft(book.wordsLeft(at) / prefs.speedWpm)}",
                    color = theme.faint,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 14.dp),
                )
            }
        }

        // Le mot garde exactement la même place en lecture et en pause.
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                book == null -> Unit
                at == null -> Text("Ce livre ne contient pas de texte à faire défiler.", color = theme.faint, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                else -> FocusWord(book.word(at).text, prefs, theme)
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            if (book != null && at != null && !playing) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (finished) "Fin du livre" else "Touche l'écran pour lancer, ou un mot pour partir de là",
                        color = theme.faint,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Context(book, doc, at, prefs, theme, onPick = ::moveTo)
                }
            }
        }

        if (book != null && at != null) {
            Column(
                Modifier.alpha(quiet).padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(
                        enabled = prefs.speedWpm > SPEED_MIN,
                        onClick = { onSpeed(prefs.speedWpm - SPEED_STEP) },
                    ) { Icon(Icons.Outlined.Remove, "Ralentir") }
                    Text(
                        "${prefs.speedWpm} mots/min",
                        color = theme.text,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(150.dp),
                    )
                    FilledTonalIconButton(
                        enabled = prefs.speedWpm < SPEED_MAX,
                        onClick = { onSpeed(prefs.speedWpm + SPEED_STEP) },
                    ) { Icon(Icons.Outlined.Add, "Accélérer") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    IconButton(onClick = { moveTo(book.previousSentence(at)) }) {
                        Icon(Icons.Outlined.SkipPrevious, "Phrase précédente", tint = theme.text)
                    }
                    FilledIconButton(onClick = ::toggle, modifier = Modifier.size(60.dp)) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "Pause" else "Lire",
                            Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = { moveTo(book.nextSentence(at)) }) {
                        Icon(Icons.Outlined.SkipNext, "Phrase suivante", tint = theme.text)
                    }
                }
            }
        }
    }
}

private fun timeLeft(minutes: Int): String = when {
    minutes < 1 -> "moins d'une minute"
    minutes < 60 -> "$minutes min restantes"
    else -> "${minutes / 60} h ${"%02d".format(minutes % 60)} restantes"
}

private fun pivotColor(theme: ReadingTheme) = if (theme.isDark) Color(0xFFFF6B57) else Color(0xFFCB2A1C)

private fun fontFamily(prefs: ReaderPrefs) = if (prefs.font == ReadingFont.SERIF) FontFamily.Serif else FontFamily.SansSerif

/** Le mot, placé pour que sa lettre rouge tombe toujours au centre de l'écran, entre deux repères. */
@Composable
private fun FocusWord(word: String, prefs: ReaderPrefs, theme: ReadingTheme) {
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val red = pivotColor(theme)
    Canvas(Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = word }) {
        val pivot = pivotIndex(word)
        val styled = buildAnnotatedString {
            append(word)
            addStyle(SpanStyle(color = red), pivot, pivot + 1)
        }
        fun measure(size: Float) = measurer.measure(
            styled,
            TextStyle(color = theme.text, fontFamily = fontFamily(prefs), fontWeight = FontWeight.Medium, fontSize = size.sp),
            softWrap = false,
            maxLines = 1,
        )
        fun TextLayoutResult.pivotX() = getBoundingBox(pivot).center.x

        var layout = measure(WORD_SIZE)
        // Les longs mots rétrécissent juste assez pour tenir de part et d'autre du centre.
        val room = size.width / 2f - 14.dp.toPx()
        val widest = maxOf(layout.pivotX(), layout.size.width - layout.pivotX())
        if (widest > room) layout = measure(WORD_SIZE * room / widest * 0.98f)

        val cx = size.width / 2f
        val cy = size.height / 2f
        val guide = theme.faint.copy(alpha = 0.45f)
        val stroke = 1.5.dp.toPx()
        val gap = 46.dp.toPx()
        val tick = 12.dp.toPx()
        val half = minOf(size.width * 0.36f, 170.dp.toPx())
        for (side in listOf(-1f, 1f)) {
            val y = cy + side * (gap + tick)
            drawLine(guide, Offset(cx - half, y), Offset(cx + half, y), stroke)
            drawLine(guide, Offset(cx, y), Offset(cx, y - side * tick), stroke)
        }
        drawText(layout, topLeft = Offset(cx - layout.pivotX(), cy - layout.size.height / 2f))
    }
}

private const val WORD_SIZE = 42f

/** En pause : le paragraphe en cours, pour retrouver le fil ou choisir d'où repartir. */
@Composable
private fun Context(book: SpeedText, doc: ReflowDoc, at: SpeedPos, prefs: ReaderPrefs, theme: ReadingTheme, onPick: (SpeedPos) -> Unit) {
    val word = book.word(at)
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val pick by rememberUpdatedState(onPick)
    val block by rememberUpdatedState(at.block)
    val body = doc.blocks[at.block].text
    Text(
        buildAnnotatedString {
            append(body)
            addStyle(
                SpanStyle(color = pivotColor(theme), fontWeight = FontWeight.Bold),
                word.start,
                word.end.coerceAtMost(body.length),
            )
        },
        color = theme.text.copy(alpha = 0.85f),
        fontFamily = fontFamily(prefs),
        fontSize = 16.sp,
        lineHeight = 24.sp,
        onTextLayout = { layout = it },
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 520.dp)
            .verticalScroll(scroll)
            .pointerInput(book) {
                detectTapGestures { tap ->
                    val offset = layout?.getOffsetForPosition(tap) ?: return@detectTapGestures
                    val index = book.words(block).indexOfLast { it.start <= offset }.coerceAtLeast(0)
                    pick(SpeedPos(block, index))
                }
            },
    )
    LaunchedEffect(at.block, layout) {
        val l = layout?.takeIf { word.start < it.layoutInput.text.length } ?: return@LaunchedEffect
        val line = l.getLineForOffset(word.start)
        scroll.scrollTo((l.getLineTop(line) - l.getLineBottom(0) * 2).toInt().coerceAtLeast(0))
    }
}
