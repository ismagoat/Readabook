package app.readabook.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.readabook.ui.HighlightColors
import kotlin.math.roundToInt

/** Poignée en forme de goutte, sous la ligne, avec une large zone tactile. */
@Composable
fun SelectionHandle(
    position: () -> Offset?,
    color: Color,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit = {},
) {
    val density = LocalDensity.current
    val halfTarget = with(density) { 24.dp.toPx() }
    val aboveFinger = with(density) { 32.dp.toPx() }
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val where by rememberUpdatedState(position)
    Box(
        Modifier
            .offset {
                val p = position()
                if (p == null) IntOffset(-10_000, 0) else IntOffset((p.x - halfTarget).roundToInt(), p.y.roundToInt())
            }
            .size(48.dp)
            .pointerInput(Unit) {
                var current = Offset.Zero
                detectDragGestures(
                    onDragStart = { current = where() ?: Offset.Zero },
                    onDragEnd = { end() },
                    onDragCancel = { end() },
                    onDrag = { change, amount ->
                        change.consume()
                        current += amount
                        drag(current - Offset(0f, aboveFinger * 0.5f))
                    },
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .background(color, RoundedCornerShape(topStart = 0.dp, topEnd = 7.dp, bottomEnd = 7.dp, bottomStart = 7.dp)),
        )
    }
}

/**
 * Barre d'actions, posée en bas de l'écran pour rester sous le pouce.
 * Elle sert aussi bien à un texte sélectionné qu'à un surlignage existant.
 */
@Composable
fun SelectionBar(
    currentColor: Int?,
    onColor: (Int) -> Unit,
    onQuote: () -> Unit,
    onTranslate: () -> Unit,
    onAsk: () -> Unit,
    onCopy: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp),
    ) {
        Column(Modifier.padding(vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    if (currentColor == null) "Surligner" else "Couleur",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                HighlightColors.forEachIndexed { index, color ->
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(1.dp, Color.Black.copy(alpha = 0.12f), CircleShape)
                            .clickable(onClickLabel = "Surligner") { onColor(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (currentColor == index) Icon(Icons.Filled.Check, "Couleur actuelle", Modifier.size(18.dp), tint = Color(0xFF26241F))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                BarAction(Icons.Outlined.FormatQuote, "Citer", Modifier.weight(1f), onClick = onQuote)
                BarAction(Icons.Outlined.Translate, "Traduire", Modifier.weight(1f), onClick = onTranslate)
                BarAction(Icons.Outlined.AutoAwesome, "Demander", Modifier.weight(1f), onClick = onAsk)
                BarAction(Icons.Outlined.ContentCopy, "Copier", Modifier.weight(1f), onClick = onCopy)
                if (onDelete != null) BarAction(Icons.Outlined.DeleteOutline, "Retirer", Modifier.weight(1f), onClick = onDelete)
            }
        }
    }
}

@Composable
fun BarAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}
