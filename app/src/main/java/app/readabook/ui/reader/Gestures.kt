package app.readabook.ui.reader

import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

@Stable
class ZoomState(private val scope: CoroutineScope) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** Zoom verrouillé : le cadrage horizontal est figé, on ne défile plus que de haut en bas. */
    var locked by mutableStateOf(false)
    val isZoomed: Boolean get() = scale > 1.01f
    var viewport = IntSize.Zero

    /** Fait défiler ce qu'il y a sous la vue zoomée ; renvoie le déplacement non absorbé. */
    var onScrollY: ((Float) -> Float)? = null

    private var animation: Job? = null

    fun zoomBy(factor: Float, centroid: Offset, size: IntSize) {
        val target = (scale * factor).coerceIn(1f, MAX)
        val f = target / scale
        val c = centroid - Offset(size.width / 2f, size.height / 2f)
        scale = target
        offset = clamp((offset - c) * f + c, size)
    }

    fun panBy(delta: Offset, size: IntSize) {
        val scroll = onScrollY
        if (locked) {
            var dy = delta.y
            // On recentre d'abord la vue, puis on fait défiler ; le reste sert aux bords du document.
            if (dy * offset.y < 0f) {
                val toCentre = if (abs(dy) > abs(offset.y)) -offset.y else dy
                offset = offset.copy(y = offset.y + toCentre)
                dy -= toCentre
            }
            val rest = scroll?.invoke(dy) ?: dy
            offset = clamp(offset.copy(y = offset.y + rest), size)
            return
        }
        val next = offset + delta
        val clamped = clamp(next, size)
        offset = clamped
        val rest = next.y - clamped.y
        if (rest != 0f) scroll?.invoke(rest)
    }

    private fun clamp(o: Offset, size: IntSize): Offset {
        val mx = (scale - 1f) * size.width / 2f
        val my = (scale - 1f) * size.height / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    /** Double tap : zoom sur le point touché, ou retour à la page entière. */
    fun toggle(at: Offset, size: IntSize) {
        animation?.cancel()
        animation = scope.launch {
            val startScale = scale
            val startOffset = offset
            val toScale = if (isZoomed) 1f else 2.2f
            if (toScale == 1f) locked = false
            val c = at - Offset(size.width / 2f, size.height / 2f)
            val toOffset = if (toScale == 1f) Offset.Zero else c * (1 - toScale)
            animate(0f, 1f) { t, _ ->
                scale = startScale + (toScale - startScale) * t
                offset = clamp(startOffset + (toOffset - startOffset) * t, size)
            }
        }
    }

    /** Cadrage retrouvé à la réouverture d'un livre. [x] est en fraction de la largeur. */
    fun restore(scale: Float, x: Float, size: IntSize) {
        this.scale = scale.coerceIn(1f, MAX)
        locked = true
        offset = clamp(Offset(x * size.width, 0f), size)
    }

    /** Mode page par page : place la vue en haut (+1) ou en bas (-1) de la page. */
    fun alignVertically(top: Boolean) {
        val my = (scale - 1f) * viewport.height / 2f
        offset = offset.copy(y = if (top) my else -my)
    }

    /** Vrai s'il reste de la page à voir dans cette direction (+1 = vers le bas). */
    fun canPan(direction: Int): Boolean {
        val my = (scale - 1f) * viewport.height / 2f
        return if (direction > 0) offset.y > -my + 1f else offset.y < my - 1f
    }

    fun reset() {
        animation?.cancel()
        scale = 1f
        offset = Offset.Zero
        locked = false
    }

    private companion object {
        const val MAX = 5f
    }
}

/**
 * Regarde passer les gestes sans les confisquer : les listes continuent de recevoir le défilement.
 * Le pincement, le déplacement de la vue zoomée et l'appui long sont capturés ici.
 */
@Composable
fun ReaderGestureLayer(
    zoom: ZoomState?,
    isScrolling: () -> Boolean,
    onTap: (Offset, IntSize) -> Unit,
    onLongPress: (Offset) -> Unit,
    onLongPressDrag: (Offset) -> Unit,
    onScrollStart: () -> Unit,
    modifier: Modifier = Modifier,
    onHorizontalSwipe: ((Int) -> Unit)? = null,
    /** Pincement quand il n'y a pas de zoom : le mode Texte s'en sert pour la taille des lettres. */
    onPinch: ((Float) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val press by rememberUpdatedState(onLongPress)
    val pressDrag by rememberUpdatedState(onLongPressDrag)
    val scrollStart by rememberUpdatedState(onScrollStart)
    val swipe by rememberUpdatedState(onHorizontalSwipe)
    val pinch by rememberUpdatedState(onPinch)
    val scrolling by rememberUpdatedState(isScrolling)
    val scope = rememberCoroutineScope()
    var fling by remember { mutableStateOf<Job?>(null) }

    Box(
        modifier.pointerInput(zoom) {
            val slop = viewConfiguration.touchSlop
            val longPress = viewConfiguration.longPressTimeoutMillis
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                fling?.cancel()
                val wasScrolling = scrolling()
                val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                var moved = false
                var multiTouch = false
                var pressed = false
                var last = down.position
                var finished = false
                while (!finished) {
                    val event: PointerEvent? = if (!moved && !multiTouch && !pressed) {
                        withTimeoutOrNull(longPress) { awaitPointerEvent(PointerEventPass.Initial) }.also { e ->
                            if (e == null && !wasScrolling) {
                                pressed = true
                                press(down.position)
                            }
                        }
                    } else {
                        awaitPointerEvent(PointerEventPass.Initial)
                    }
                    if (event == null) {
                        if (wasScrolling) moved = true
                        continue
                    }
                    val active = event.changes.filter { it.pressed }
                    if (active.size >= 2 && zoom != null) {
                        multiTouch = true
                        zoom.zoomBy(event.calculateZoom(), event.calculateCentroid(useCurrent = true), size)
                        zoom.panBy(event.calculatePan(), size)
                        event.changes.forEach { it.consume() }
                    } else if (active.size >= 2 && pinch != null && !pressed) {
                        multiTouch = true
                        pinch?.invoke(event.calculateZoom())
                        event.changes.forEach { it.consume() }
                    } else if (active.size == 1 && !multiTouch) {
                        val change = active[0]
                        last = change.position
                        if (pressed) {
                            if (change.positionChange() != Offset.Zero) pressDrag(change.position)
                            change.consume()
                        } else {
                            if (!moved && (change.position - down.position).getDistance() > slop) {
                                moved = true
                                scrollStart()
                            }
                            if (moved && zoom?.isZoomed == true) {
                                val delta = change.positionChange()
                                zoom.panBy(if (zoom.locked) Offset(0f, delta.y) else delta, size)
                                tracker.addPosition(change.uptimeMillis, change.position)
                                change.consume()
                            }
                        }
                    }
                    finished = event.changes.none { it.pressed }
                }

                if (pressed) return@awaitEachGesture
                if (!moved && !multiTouch && !wasScrolling) {
                    tap(down.position, size)
                } else if (moved && !multiTouch && zoom?.isZoomed == true) {
                    val total = last - down.position
                    val swipeHandler = swipe
                    if (zoom.locked && swipeHandler != null && abs(total.x) > 2 * abs(total.y) && abs(total.x) > size.width * 0.15f) {
                        swipeHandler(if (total.x < 0) 1 else -1)
                        return@awaitEachGesture
                    }
                    val v = tracker.calculateVelocity()
                    val vx = if (zoom.locked) 0f else v.x
                    val speed = Offset(vx, v.y).getDistance()
                    if (speed > 200f) {
                        val dir = Offset(vx / speed, v.y / speed)
                        val viewport = size
                        fling = scope.launch {
                            var previous = 0f
                            animateDecay(0f, speed, FloatExponentialDecaySpec()) { value, _ ->
                                zoom.panBy(dir * (value - previous), viewport)
                                previous = value
                            }
                        }
                    }
                }
            }
        },
    ) {
        Box(
            Modifier.graphicsLayer {
                if (zoom != null) {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                }
            },
        ) { content() }
    }
}
