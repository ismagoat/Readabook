package app.readabook.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BrightnessLow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.readabook.data.Book
import app.readabook.data.Bookmark
import app.readabook.data.PageLayout
import app.readabook.data.ReaderPrefs
import app.readabook.data.ReadingFont
import app.readabook.data.ReadingMode
import app.readabook.data.ReflowDoc
import app.readabook.pdf.foldForSearch
import app.readabook.ui.ReadingTheme
import app.readabook.ui.ReadingThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Les panneaux ont leur propre fenêtre : ses barres système doivent suivre le thème de lecture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun themedSheetProperties(): ModalBottomSheetProperties {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    return ModalBottomSheetProperties(isAppearanceLightStatusBars = light, isAppearanceLightNavigationBars = light)
}

internal const val FONT_MIN = 12
internal const val FONT_MAX = 34

// --- Réglages ------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    prefs: ReaderPrefs,
    effectiveMode: ReadingMode,
    canUseText: Boolean,
    onChange: ((ReaderPrefs) -> ReaderPrefs) -> Unit,
    onDismiss: () -> Unit,
) {
    // Fond transparent : le texte reste visible et réagit en direct à chaque réglage.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color.Transparent,
        properties = themedSheetProperties(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            ThemePicker(prefs) { id -> onChange { it.copy(theme = id) } }
            Spacer(Modifier.height(18.dp))

            if (effectiveMode == ReadingMode.TEXT) {
                SettingLabel("Taille du texte")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(
                        enabled = prefs.fontSize > FONT_MIN,
                        onClick = { onChange { it.copy(fontSize = it.fontSize - 1) } },
                    ) { Icon(Icons.Outlined.Remove, "Réduire le texte") }
                    Text(
                        "${prefs.fontSize}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    FilledTonalIconButton(
                        enabled = prefs.fontSize < FONT_MAX,
                        onClick = { onChange { it.copy(fontSize = it.fontSize + 1) } },
                    ) { Icon(Icons.Outlined.Add, "Agrandir le texte") }
                }
                Spacer(Modifier.height(14.dp))
                SettingLabel("Police")
                Choice(
                    options = listOf("Serif" to ReadingFont.SERIF, "Sans" to ReadingFont.SANS, "Aérée" to ReadingFont.AIRY),
                    selected = prefs.font,
                ) { v -> onChange { it.copy(font = v) } }
                Spacer(Modifier.height(14.dp))
                SettingLabel("Interligne")
                Choice(
                    options = listOf("Serré" to 1.32f, "Normal" to 1.5f, "Large" to 1.75f),
                    selected = prefs.lineHeight,
                ) { v -> onChange { it.copy(lineHeight = v) } }
                Spacer(Modifier.height(14.dp))
                SettingLabel("Marges")
                Choice(
                    options = listOf("Fines" to 14, "Normales" to 24, "Larges" to 40),
                    selected = prefs.marginDp,
                ) { v -> onChange { it.copy(marginDp = v) } }
            } else {
                if (canUseText) {
                    SettingLabel("Taille du texte")
                    Text(
                        "Les pages d'un PDF ont une taille fixe : pince pour zoomer. Pour choisir la taille des lettres, passe en mode Texte.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { onChange { it.copy(mode = ReadingMode.TEXT) } }) { Text("Passer en mode Texte") }
                    Spacer(Modifier.height(8.dp))
                }
                SettingLabel("Disposition")
                Choice(
                    options = listOf("Défilement" to PageLayout.CONTINUOUS, "Page par page" to PageLayout.PAGED),
                    selected = prefs.layout,
                ) { v -> onChange { it.copy(layout = v) } }
                ToggleRow("Recadrer les marges blanches", prefs.cropMargins) { v -> onChange { it.copy(cropMargins = v) } }
            }

            // Options repliées : le panneau reste bas et le texte, au-dessus, montre l'effet des réglages.
            var more by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { more = !more }, modifier = Modifier.padding(top = 4.dp)) {
                Text(if (more) "Moins d'options" else "Plus d'options")
            }
            if (more) {
                if (effectiveMode == ReadingMode.TEXT) {
                    ToggleRow("Texte justifié", prefs.justify) { v -> onChange { it.copy(justify = v) } }
                }
                BrightnessRow(prefs.brightness) { v -> onChange { it.copy(brightness = v) } }
                ToggleRow("Tourner la page en touchant les bords", prefs.tapZones) { v -> onChange { it.copy(tapZones = v) } }
                ToggleRow("Tourner la page avec les touches de volume", prefs.volumeKeys) { v -> onChange { it.copy(volumeKeys = v) } }
                ToggleRow("Garder l'écran allumé", prefs.keepScreenOn) { v -> onChange { it.copy(keepScreenOn = v) } }
            }
        }
    }
}

@Composable
private fun ThemePicker(prefs: ReaderPrefs, onPick: (app.readabook.data.ReadingThemeId) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ReadingThemes.forEach { t ->
            ThemeSwatch(t, selected = prefs.theme == t.id) { onPick(t.id) }
        }
    }
}

@Composable
private fun ThemeSwatch(theme: ReadingTheme, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(6.dp),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(theme.background)
                .border(
                    BorderStroke(
                        if (selected) 2.5.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", color = theme.text, fontFamily = FontFamily.Serif, fontSize = 18.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(theme.label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (label, value) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun BrightnessRow(value: Float, onChange: (Float) -> Unit) {
    val auto = value < 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.BrightnessLow, "Luminosité", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Slider(
            value = if (auto) 0.5f else value,
            onValueChange = { onChange(it.coerceAtLeast(0.01f)) },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        FilterChip(
            selected = auto,
            onClick = { onChange(if (auto) 0.5f else -1f) },
            label = { Text("Auto") },
            leadingIcon = if (auto) ({ Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null,
        )
    }
}

// --- Sommaire, signets, recherche ------------------------------------------------------------------

private data class SearchHit(val block: Int, val page: Int, val before: String, val match: String, val after: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationSheet(
    book: Book,
    state: ReaderState,
    doc: ReflowDoc?,
    initialTab: Int,
    onRemoveBookmark: (Bookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(initialTab) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, properties = themedSheetProperties()) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("Sommaire", "Signets", "Recherche").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            when (tab) {
                0 -> TocTab(state, doc, onDismiss)
                1 -> BookmarksTab(book, state, onRemoveBookmark, onDismiss)
                else -> SearchTab(state, doc, onDismiss)
            }
        }
    }
}

@Composable
private fun EmptyTab(text: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun TocTab(state: ReaderState, doc: ReflowDoc?, onDismiss: () -> Unit) {
    val toc = doc?.toc.orEmpty()
    if (toc.isEmpty()) {
        EmptyTab(if (doc == null) "Le sommaire est en préparation…" else "Ce livre n'a pas de sommaire.")
        return
    }
    val currentIndex = remember(toc) { toc.indexOfLast { it.page <= state.currentPage }.coerceAtLeast(0) }
    val list = rememberLazyListState((currentIndex - 2).coerceAtLeast(0))
    LazyColumn(state = list, contentPadding = PaddingValues(vertical = 8.dp), modifier = Modifier.navigationBarsPadding()) {
        itemsIndexed(toc) { index, entry ->
            val current = index == currentIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        state.jumpTo(entry.page, entry.block)
                        onDismiss()
                    }
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .padding(start = 20.dp + 16.dp * entry.level, end = 20.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (entry.level == 0 || current) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text("${entry.page + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BookmarksTab(book: Book, state: ReaderState, onRemove: (Bookmark) -> Unit, onDismiss: () -> Unit) {
    if (book.bookmarks.isEmpty()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            EmptyTab("Aucun signet. Touche le marque-page en haut de l'écran pour garder un passage.")
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp), modifier = Modifier.navigationBarsPadding()) {
        items(book.bookmarks, key = { it.createdAt }) { mark ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        state.jumpTo(mark.page, mark.block)
                        onDismiss()
                    }
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Page ${mark.page + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    if (mark.label.isNotEmpty()) {
                        Text(mark.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = { onRemove(mark) }) { Icon(Icons.Outlined.Close, "Retirer le signet") }
            }
        }
    }
}

@Composable
private fun SearchTab(state: ReaderState, doc: ReflowDoc?, onDismiss: () -> Unit) {
    if (doc == null || !doc.hasText) {
        EmptyTab(if (doc == null) "La recherche sera disponible dans un instant : le texte du livre est en préparation." else "Ce PDF est une suite d'images (scan) : il ne contient pas de texte où chercher.")
        return
    }
    var query by remember { mutableStateOf(state.highlight.orEmpty()) }
    var hits by remember { mutableStateOf<List<SearchHit>?>(null) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            hits = null
            return@LaunchedEffect
        }
        delay(250)
        hits = withContext(Dispatchers.Default) { search(doc, query.trim()) }
    }
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.imePadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Mot ou expression") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        val results = hits
        when {
            results == null -> Unit
            results.isEmpty() -> EmptyTab("Aucun résultat pour « ${query.trim()} ».")
            else -> LazyColumn(Modifier.navigationBarsPadding()) {
                item {
                    Text(
                        if (results.size >= SEARCH_LIMIT) "$SEARCH_LIMIT premiers résultats" else "${results.size} résultat${if (results.size > 1) "s" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                items(results) { hit ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                state.highlight = query.trim()
                                state.jumpTo(hit.page, hit.block)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text("Page ${hit.page + 1}", style = MaterialTheme.typography.labelMedium, color = accent)
                        Text(
                            buildAnnotatedString {
                                append(hit.before)
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(hit.match) }
                                append(hit.after)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

private const val SEARCH_LIMIT = 300

private fun search(doc: ReflowDoc, query: String): List<SearchHit> {
    val needle = foldForSearch(query)
    val hits = ArrayList<SearchHit>()
    doc.blocks.forEachIndexed { index, block ->
        if (block.text.isEmpty()) return@forEachIndexed
        val folded = foldForSearch(block.text)
        var at = folded.indexOf(needle)
        while (at >= 0 && hits.size < SEARCH_LIMIT) {
            val end = at + needle.length
            val from = (at - 50).coerceAtLeast(0)
            val to = (end + 70).coerceAtMost(block.text.length)
            hits += SearchHit(
                index,
                block.page,
                (if (from > 0) "…" else "") + block.text.substring(from, at),
                block.text.substring(at, end),
                block.text.substring(end, to) + if (to < block.text.length) "…" else "",
            )
            at = folded.indexOf(needle, end)
        }
        if (hits.size >= SEARCH_LIMIT) return hits
    }
    return hits
}
