package app.readabook.ui.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readabook.ReadabookApp
import app.readabook.data.Book
import app.readabook.data.Note
import app.readabook.data.formatPages
import app.readabook.pdf.foldForSearch
import app.readabook.ui.library.SearchField
import app.readabook.ui.library.TextDialog
import kotlinx.coroutines.launch

/** Toutes les notes, de tous les livres : les retrouver, les modifier, les fusionner, les regrouper. */
@Composable
fun NotesScreen(app: ReadabookApp, onOpenBook: (String, Int) -> Unit, bottomPadding: Dp) {
    val notes by app.notes.notes.collectAsState()
    val books by app.library.books.collectAsState()
    val booksById = remember(books) { books.associateBy { it.id } }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var grouping by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val open = notes.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { openId = null }
        NoteFullEditor(app, open, booksById, books, onBack = { openId = null }, onOpenBook = onOpenBook, onDeleted = { openId = null }, bottomPadding = bottomPadding)
        return
    }

    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    val groups = remember(notes) { notes.mapNotNull { it.group }.distinct().sortedBy(String::lowercase) }
    val needle = remember(query) { foldForSearch(query.trim()) }
    val shown = remember(notes, filter, needle, booksById) {
        notes.filter { n ->
            (filter == null || n.group == filter) &&
                (
                    needle.isEmpty() || foldForSearch(n.body).contains(needle) ||
                        n.links.any { l -> foldForSearch(booksById[l.bookId]?.title.orEmpty()).contains(needle) }
                    )
        }.sortedByDescending { it.updatedAt }
    }

    fun withUndo(message: String, change: () -> Unit) {
        val before = app.notes.snapshot()
        change()
        selected = emptySet()
        scope.launch {
            val result = snackbar.showSnackbar(message, actionLabel = "Annuler", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) app.notes.restore(before)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = 80.dp)) },
        floatingActionButton = {
            if (selected.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { openId = app.notes.create(null, null).also { if (filter != null) app.notes.setGroup(setOf(it.id), filter) }.id },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Note") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(bottom = 80.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = bottomPadding + 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                if (selected.isEmpty()) {
                    SearchField(query, "Rechercher dans les notes") { query = it }
                } else {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, "Annuler la sélection") }
                            Text(if (selected.size == 1) "1 note" else "${selected.size} notes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            if (selected.size >= 2) {
                                TextButton(onClick = {
                                    val ids = selected
                                    withUndo("Notes fusionnées") { app.notes.merge(ids) }
                                }) {
                                    Icon(Icons.Outlined.MergeType, null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Fusionner")
                                }
                            }
                            IconButton(onClick = { grouping = true }) { Icon(Icons.Outlined.Folder, "Regrouper") }
                            IconButton(onClick = {
                                val ids = selected
                                withUndo(if (ids.size == 1) "Note supprimée" else "${ids.size} notes supprimées") { app.notes.delete(ids) }
                            }) { Icon(Icons.Outlined.DeleteOutline, "Supprimer") }
                        }
                    }
                }
            }
            if (groups.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { GroupChip("Toutes", filter == null) { filter = null } }
                        items(groups, key = { it }) { g -> GroupChip(g, filter == g) { filter = if (filter == g) null else g } }
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    Text(
                        when {
                            notes.isEmpty() -> "Aucune note pour l'instant.\nPendant la lecture, touche la fine bande de couleur à droite de l'écran pour en écrire une, ou fais un appui long sur le texte puis « Citer »."
                            else -> "Aucune note ne correspond."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(shown, key = { it.id }) { note ->
                GlobalNoteCard(
                    note, booksById, selected = note.id in selected,
                    onClick = {
                        if (selected.isEmpty()) openId = note.id
                        else selected = if (note.id in selected) selected - note.id else selected + note.id
                    },
                    onLongClick = { selected = selected + note.id },
                )
            }
        }
    }

    if (grouping) {
        GroupDialog(
            groups = groups,
            onDismiss = { grouping = false },
            onPick = { group ->
                app.notes.setGroup(selected, group)
                grouping = false
                selected = emptySet()
            },
        )
    }
}

@Composable
private fun GroupChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color)
            .border(1.dp, if (selected) color else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

private fun caption(note: Note, books: Map<String, Book>): String? = buildList {
    note.group?.let { add(it) }
    note.links.forEach { l ->
        val title = books[l.bookId]?.title ?: return@forEach
        add(if (l.ranges.isEmpty()) title else "$title, p. ${formatPages(l.ranges)}")
    }
}.joinToString(" · ").ifEmpty { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GlobalNoteCard(note: Note, books: Map<String, Book>, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Surface(
        color = container,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Sélectionner"),
    ) {
        NoteCardContent(note, caption(note, books))
    }
}

@Composable
private fun GroupDialog(groups: List<String>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextDialog("Nouveau groupe", "", "Créer", onDismiss = { creating = false }) { onPick(it) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Regrouper dans…") },
        text = {
            Column {
                groups.forEach { g ->
                    Text(g, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { onPick(g) }.padding(vertical = 12.dp))
                }
                Text("Aucun groupe", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = { creating = true }) { Text("Nouveau groupe") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteFullEditor(
    app: ReadabookApp,
    note: Note,
    booksById: Map<String, Book>,
    books: List<Book>,
    onBack: () -> Unit,
    onOpenBook: (String, Int) -> Unit,
    onDeleted: () -> Unit,
    bottomPadding: Dp,
) {
    var picking by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(bottom = bottomPadding).imePadding()) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
            Spacer(Modifier.weight(1f))
            ShareNoteButton(note)
            IconButton(onClick = {
                app.notes.delete(setOf(note.id))
                onDeleted()
            }) { Icon(Icons.Outlined.DeleteOutline, "Supprimer la note") }
        }
        FlowRow(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            note.links.forEach { link ->
                booksById[link.bookId]?.let { book ->
                    PagesChip(app, note, book, null, onOpenBook = { page -> onOpenBook(book.id, page) })
                }
            }
            AssistChip(onClick = { picking = true }, label = { Text("+ Livre") })
            AssistChip(onClick = { grouping = true }, label = { Text(note.group?.let { "Groupe : $it" } ?: "+ Groupe", maxLines = 1, overflow = TextOverflow.Ellipsis) })
        }
        HorizontalDivider(Modifier.padding(top = 6.dp))
        NoteTextEditor(note, app, Modifier.weight(1f).fillMaxWidth().padding(18.dp), autoFocus = true)
    }

    if (picking) {
        val available = books.filter { b -> note.link(b.id) == null }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Lier à un livre") },
            text = {
                LazyColumn {
                    items(available, key = { it.id }) { book ->
                        Text(
                            book.title,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable {
                                app.notes.setPages(note.id, book.id, emptyList())
                                picking = false
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Fermer") } },
        )
    }
    if (grouping) {
        val notes by app.notes.notes.collectAsState()
        GroupDialog(
            groups = remember(notes) { notes.mapNotNull { it.group }.distinct().sortedBy(String::lowercase) },
            onDismiss = { grouping = false },
            onPick = {
                app.notes.setGroup(setOf(note.id), it)
                grouping = false
            },
        )
    }
}
