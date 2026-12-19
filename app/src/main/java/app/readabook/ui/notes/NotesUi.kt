package app.readabook.ui.notes

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readabook.ReadabookApp
import app.readabook.data.Book
import app.readabook.data.Highlight
import app.readabook.data.Note
import app.readabook.data.formatPages
import app.readabook.data.parsePages
import app.readabook.ui.HighlightColors

/** Panneau latéral de lecture : les notes et les surlignages du livre, sans quitter la page. */
@Composable
fun NotesPanel(
    app: ReadabookApp,
    book: Book,
    currentPage: Int,
    openNoteId: String?,
    onOpenNote: (String?) -> Unit,
    onClose: () -> Unit,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allNotes by app.notes.notes.collectAsState()
    val allHighlights by app.notes.highlights.collectAsState()
    val notes = remember(allNotes, book.id) { allNotes.filter { it.link(book.id) != null }.sortedByDescending { it.updatedAt } }
    val highlights = remember(allHighlights, book.id) { allHighlights.filter { it.bookId == book.id }.sortedBy { it.page } }
    val open = notes.firstOrNull { it.id == openNoteId }
    var editing by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }

    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp), modifier = modifier) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            if (open != null && editing) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { editing = false; onOpenNote(null) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour aux notes") }
                    Spacer(Modifier.weight(1f))
                    ShareNoteButton(open)
                    IconButton(onClick = {
                        app.notes.delete(setOf(open.id))
                        editing = false
                        onOpenNote(null)
                    }) { Icon(Icons.Outlined.DeleteOutline, "Supprimer la note") }
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer") }
                }
                PagesChip(app, open, book, currentPage, Modifier.padding(horizontal = 12.dp))
                HorizontalDivider(Modifier.padding(top = 6.dp))
                NoteTextEditor(open, app, Modifier.weight(1f).fillMaxWidth().padding(14.dp), autoFocus = true)
            } else {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer") }
                }
                PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Notes") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Surlignages") })
                }
                if (tab == 0) {
                    NotesList(notes, book, currentPage, Modifier.weight(1f)) { id ->
                        onOpenNote(id)
                        editing = true
                    }
                    Button(
                        onClick = {
                            onOpenNote(app.notes.create(book.id, currentPage).id)
                            editing = true
                        },
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                    ) {
                        Icon(Icons.Outlined.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Nouvelle note, page ${currentPage + 1}")
                    }
                } else {
                    HighlightsList(highlights, Modifier.weight(1f), onJump) { app.notes.removeHighlight(it.id) }
                }
            }
        }
    }
    // Une citation ouvre directement la note qui la reçoit.
    LaunchedEffect(openNoteId) { if (openNoteId != null) editing = true }
}

@Composable
private fun NotesList(notes: List<Note>, book: Book, currentPage: Int, modifier: Modifier, onOpen: (String) -> Unit) {
    if (notes.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
            Text(
                "Aucune note pour ce livre.\nÉcris-en une, ou fais un appui long sur le texte puis « Citer ».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val here = notes.filter { it.coversPage(book.id, currentPage) }
    val others = notes - here.toSet()
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (here.isNotEmpty()) {
            item { SectionLabel("Sur cette page") }
            items(here, key = { it.id }) { NoteCard(it, it.link(book.id)?.ranges?.let(::formatPages)?.let { p -> "p. $p" }) { onOpen(it.id) } }
        }
        if (others.isNotEmpty()) {
            item { SectionLabel(if (here.isEmpty()) "Notes du livre" else "Autres notes") }
            items(others, key = { it.id }) { NoteCard(it, it.link(book.id)?.ranges?.takeIf { r -> r.isNotEmpty() }?.let(::formatPages)?.let { p -> "p. $p" }) { onOpen(it.id) } }
        }
    }
}

@Composable
private fun HighlightsList(items: List<Highlight>, modifier: Modifier, onJump: (Int) -> Unit, onRemove: (Highlight) -> Unit) {
    if (items.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
            Text(
                "Aucun surlignage.\nFais un appui long sur le texte, puis choisis une couleur.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(items, key = { it.id }) { h ->
            Row(
                Modifier.fillMaxWidth().clickable { onJump(h.page) }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(HighlightColors[h.color.coerceIn(0, HighlightColors.lastIndex)], CircleShape))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Page ${h.page + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(h.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onRemove(h) }) { Icon(Icons.Outlined.Close, "Retirer le surlignage", Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
fun NoteCard(note: Note, caption: String?, selected: Boolean = false, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        NoteCardContent(note, caption)
    }
}

@Composable
fun NoteCardContent(note: Note, caption: String?) {
    Column(Modifier.padding(12.dp)) {
        Text(note.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val rest = note.body.lineSequence().map { it.removePrefix("> ").trim() }.filter { it.isNotEmpty() }.drop(1).joinToString(" ")
        if (rest.isNotEmpty()) {
            Text(rest, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (caption != null) {
            Spacer(Modifier.height(4.dp))
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Les pages où la note est accessible : une, plusieurs, ou des plages entières. */
@Composable
fun PagesChip(app: ReadabookApp, note: Note, book: Book, currentPage: Int?, modifier: Modifier = Modifier, onOpenBook: ((Int) -> Unit)? = null) {
    var dialog by remember { mutableStateOf(false) }
    val ranges = note.link(book.id)?.ranges.orEmpty()
    val label = if (ranges.isEmpty()) "Tout le livre" else "Pages ${formatPages(ranges)}"
    AssistChip(
        onClick = { dialog = true },
        label = {
            Text(if (onOpenBook != null) "${book.title} · $label" else label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier,
    )
    if (dialog) {
        var input by remember { mutableStateOf(ranges.joinToString(", ") { if (it.first == it.last) "${it.first + 1}" else "${it.first + 1}-${it.last + 1}" }) }
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Pages de cette note") },
            text = {
                Column {
                    Text("La note apparaîtra sur ces pages. Par exemple : 12, 30-35. Vide : tout le livre.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (currentPage != null) {
                        TextButton(onClick = { input = (if (input.isBlank()) "" else "$input, ") + "${currentPage + 1}" }) {
                            Text("Ajouter la page ${currentPage + 1}")
                        }
                    }
                    if (onOpenBook != null) {
                        Row {
                            TextButton(onClick = {
                                dialog = false
                                onOpenBook(ranges.firstOrNull()?.first ?: book.lastPage)
                            }) { Text("Ouvrir le livre") }
                            TextButton(onClick = {
                                dialog = false
                                app.notes.unlink(note.id, book.id)
                            }) { Text("Délier") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    app.notes.setPages(note.id, book.id, parsePages(input, book.pageCount))
                    dialog = false
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Annuler") } },
        )
    }
}

@Composable
fun ShareNoteButton(note: Note) {
    val context = LocalContext.current
    IconButton(onClick = {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, note.body)
        context.startActivity(Intent.createChooser(send, "Partager la note"))
    }) { Icon(Icons.Outlined.Share, "Partager la note") }
}

/** Zone d'écriture : tout est enregistré au fil de la frappe. Les citations (« > ») sont mises en valeur. */
@Composable
fun NoteTextEditor(note: Note, app: ReadabookApp, modifier: Modifier = Modifier, autoFocus: Boolean = false) {
    var value by remember(note.id) { mutableStateOf(TextFieldValue(note.body, TextRange(note.body.length))) }
    // Une citation peut arriver de l'extérieur pendant que la note est ouverte.
    LaunchedEffect(note.body) {
        if (note.body != value.text) value = TextFieldValue(note.body, TextRange(note.body.length))
    }
    val focus = remember { FocusRequester() }
    val quoteStyle = SpanStyle(fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val transformation = remember(quoteStyle) { QuoteTransformation(quoteStyle) }
    BasicTextField(
        value = value,
        onValueChange = {
            value = it
            if (it.text != note.body) app.notes.setBody(note.id, it.text)
        },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        visualTransformation = transformation,
        decorationBox = { inner ->
            Box {
                if (value.text.isEmpty()) {
                    Text("Écris ta note…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                inner()
            }
        },
        modifier = modifier.focusRequester(focus),
    )
    LaunchedEffect(note.id) { if (autoFocus && note.body.isEmpty()) focus.requestFocus() }
}

private class QuoteTransformation(private val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = buildAnnotatedString {
            append(text.text)
            var at = 0
            for (line in text.text.split('\n')) {
                if (line.startsWith("> ")) addStyle(style, at, at + line.length)
                at += line.length + 1
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is QuoteTransformation && other.style == style
    override fun hashCode() = style.hashCode()
}
