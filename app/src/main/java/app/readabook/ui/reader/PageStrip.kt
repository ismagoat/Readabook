package app.readabook.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.readabook.ui.ReadingTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ThumbWidth = 46.dp
private val ThumbGap = 6.dp

/**
 * Bande de vignettes : on la fait glisser au doigt, page par page ou d'un grand geste, et la vignette du
 * centre devient la page lue. La précision ne dépend plus de la longueur du livre, contrairement à un curseur.
 */
@Composable
fun PageStrip(state: ReaderState, theme: ReadingTheme, onPreview: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val strip = rememberLazyListState(state.currentPage)
    val scope = rememberCoroutineScope()
    val filter = remember(theme) { ColorFilter.colorMatrix(theme.pageFilter) }
    var userDriven by remember { mutableStateOf(false) }

    val centered by remember {
        derivedStateOf {
            val info = strip.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index ?: state.currentPage
        }
    }

    // Tant que le doigt ou l'élan fait défiler la bande, on montre la page visée sans encore y aller.
    LaunchedEffect(strip) {
        snapshotFlow { strip.isScrollInProgress }.collect { moving ->
            if (moving) {
                userDriven = true
            } else if (userDriven) {
                userDriven = false
                onPreview(null)
                if (centered != state.currentPage) state.jumpTo(centered)
            }
        }
    }
    LaunchedEffect(strip) {
        snapshotFlow { centered }.filter { strip.isScrollInProgress }.collect { onPreview(it) }
    }
    // Quand la lecture avance, la bande suit.
    LaunchedEffect(state.currentPage) {
        if (!strip.isScrollInProgress && centered != state.currentPage) strip.scrollToItem(state.currentPage)
    }

    BoxWithConstraints(modifier.fillMaxWidth().height(70.dp)) {
        val side = (maxWidth - ThumbWidth) / 2
        LazyRow(
            state = strip,
            contentPadding = PaddingValues(horizontal = side),
            horizontalArrangement = Arrangement.spacedBy(ThumbGap),
            verticalAlignment = Alignment.CenterVertically,
            flingBehavior = rememberSnapFlingBehavior(strip, SnapPosition.Center),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.pageCount, key = { it }) { page ->
                val selected = page == centered
                Thumb(state, page, selected, filter, theme) {
                    userDriven = true
                    scope.launch { strip.animateScrollToItem(page) }
                }
            }
        }
    }
}

@Composable
private fun Thumb(state: ReaderState, page: Int, selected: Boolean, filter: ColorFilter, theme: ReadingTheme, onClick: () -> Unit) {
    val bitmap by produceState<Bitmap?>(state.pages.cached(page, THUMB_PX, false), page) {
        if (value == null) {
            delay(90) // Inutile de dessiner les pages que l'élan ne fait que traverser.
            value = state.pages.thumbnail(page, THUMB_PX)
        }
    }
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .width(ThumbWidth)
            .height(if (selected) 66.dp else 58.dp)
            .clip(shape)
            .background(theme.background)
            .border(if (selected) 2.dp else 0.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClickLabel = "Aller à la page ${page + 1}", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        if (current != null) {
            Image(current.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter)
        } else {
            Text("${page + 1}", style = MaterialTheme.typography.labelSmall, color = theme.faint)
        }
    }
}

private const val THUMB_PX = 120
