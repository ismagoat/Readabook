package app.readabook.ui.library

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.readabook.ReadabookApp
import app.readabook.data.Book
import app.readabook.data.ImportResult
import app.readabook.pdf.foldForSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    app: ReadabookApp,
    incoming: Uri?,
    onIncomingHandled: () -> Unit,
    onOpen: (String) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
) {
    val books by app.library.books.collectAsState()
    val folders by app.library.folders.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var moving by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Book?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var folderDialog by remember { mutableStateOf<FolderDialog?>(null) }

    BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    BackHandler(selected.isEmpty() && (folder != null || query.isNotEmpty())) {
        folder = null
        query = ""
    }

    suspend fun importOne(uri: Uri, openAfter: Boolean) {
        importing++
        val result = app.library.import(uri, folder)
        importing--
        when (result) {
            is ImportResult.Added -> {
                app.text.prepare(result.book.id)
                if (openAfter) onOpen(result.book.id)
            }
            is ImportResult.AlreadyThere -> {
                if (openAfter) onOpen(result.book.id)
                else snackbar.showSnackbar("« ${result.book.title} » est déjà dans ta bibliothèque")
            }
            ImportResult.PasswordProtected ->
                snackbar.showSnackbar("Ce PDF est protégé par un mot de passe : retire la protection pour l'importer")
            ImportResult.Invalid ->
                snackbar.showSnackbar("Ce fichier n'a pas pu être ouvert : il n'est peut-être pas un PDF valide")
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch { uris.forEach { importOne(it, openAfter = uris.size == 1) } }
    }
    val pickPdf = { picker.launch(arrayOf("application/pdf")) }

    LaunchedEffect(incoming) {
        incoming?.let {
            onIncomingHandled()
            importOne(it, openAfter = true)
        }
    }

    val ordered = remember(books) { books.sortedByDescending { maxOf(it.lastReadAt, it.addedAt) } }
    val needle = remember(query) { foldForSearch(query.trim()) }
    val filtered = remember(ordered, folder, needle) {
        ordered.filter { b ->
            (folder == null || b.folder == folder) &&
                (needle.isEmpty() || foldForSearch(b.title).contains(needle) || foldForSearch(b.author.orEmpty()).contains(needle))
        }
    }
    val current = if (needle.isEmpty() && selected.isEmpty()) filtered.firstOrNull { it.started && it.lastPage < it.pageCount - 1 } else null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = 80.dp)) },
        floatingActionButton = {
            if (books.isNotEmpty() && selected.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = pickPdf,
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Importer") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(bottom = 80.dp),
                )
            }
        },
    ) { padding ->
        if (books.isEmpty() && importing == 0) {
            EmptyLibrary(Modifier.padding(padding), pickPdf)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = bottomPadding + 96.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (selected.isEmpty()) {
                        SearchField(query, "Rechercher un livre") { query = it }
                    } else {
                        SelectionBar(
                            count = selected.size,
                            onClose = { selected = emptySet() },
                            onMove = { moving = true },
                            onRename = if (selected.size == 1) ({ renaming = books.firstOrNull { it.id in selected } }) else null,
                            onDelete = { deleting = true },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FolderChips(
                        folders = folders,
                        current = folder,
                        counts = remember(books) { books.groupingBy { it.folder }.eachCount() },
                        onSelect = { folder = it },
                        onNew = { folderDialog = FolderDialog.New },
                        onRename = { folderDialog = FolderDialog.Rename(it) },
                        onDelete = {
                            app.library.deleteFolder(it)
                            if (folder == it) folder = null
                        },
                    )
                }
                if (importing > 0) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Import en cours…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (current != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ContinueCard(app, current, onClick = { onOpen(current.id) }, onLongClick = { selected = setOf(current.id) })
                    }
                }
                if (filtered.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            if (needle.isNotEmpty()) "Aucun livre ne correspond à « ${query.trim()} »." else "Ce dossier est vide. Fais un appui long sur un livre pour l'y ranger, ou importe-en un ici.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(filtered.filter { it.id != current?.id }, key = { it.id }) { book ->
                    BookTile(
                        app, book,
                        selected = book.id in selected,
                        onClick = {
                            if (selected.isEmpty()) onOpen(book.id)
                            else selected = if (book.id in selected) selected - book.id else selected + book.id
                        },
                        onLongClick = { selected = selected + book.id },
                    )
                }
            }
        }
    }

    renaming?.let { book ->
        TextDialog("Renommer", book.title, "Enregistrer", onDismiss = { renaming = null }) { title ->
            app.library.rename(book.id, title)
            renaming = null
            selected = emptySet()
        }
    }

    if (deleting) {
        val names = books.filter { it.id in selected }
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(if (names.size == 1) "Retirer ce livre ?" else "Retirer ${names.size} livres ?") },
            text = {
                Text(
                    (if (names.size == 1) "« ${names[0].title} », sa progression et ses surlignages seront supprimés de Readabook." else "Leur progression et leurs surlignages seront supprimés de Readabook.") +
                        " Tes notes sont conservées, et le fichier d'origine sur ton téléphone n'est pas touché.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    selected.forEach { app.deleteBook(it) }
                    selected = emptySet()
                    deleting = false
                }) { Text("Retirer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Annuler") } },
        )
    }

    if (moving) {
        MoveToFolderDialog(
            folders = folders,
            onDismiss = { moving = false },
            onPick = { target ->
                if (target != null) app.library.addFolder(target)
                app.library.moveToFolder(selected, target)
                moving = false
                selected = emptySet()
            },
        )
    }

    when (val d = folderDialog) {
        FolderDialog.New -> TextDialog("Nouveau dossier", "", "Créer", onDismiss = { folderDialog = null }) {
            app.library.addFolder(it)
            folderDialog = null
        }
        is FolderDialog.Rename -> TextDialog("Renommer le dossier", d.name, "Enregistrer", onDismiss = { folderDialog = null }) {
            app.library.renameFolder(d.name, it)
            if (folder == d.name) folder = it.trim()
            folderDialog = null
        }
        null -> Unit
    }
}

private sealed interface FolderDialog {
    data object New : FolderDialog
    data class Rename(val name: String) : FolderDialog
}

@Composable
fun SearchField(value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, "Effacer") }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SelectionBar(count: Int, onClose: () -> Unit, onMove: () -> Unit, onRename: (() -> Unit)?, onDelete: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Annuler la sélection") }
            Text(if (count == 1) "1 livre" else "$count livres", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onMove) { Icon(Icons.Outlined.DriveFileMove, "Ranger dans un dossier") }
            if (onRename != null) IconButton(onClick = onRename) { Icon(Icons.Outlined.Edit, "Renommer") }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, "Retirer") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderChips(
    folders: List<String>,
    current: String?,
    counts: Map<String?, Int>,
    onSelect: (String?) -> Unit,
    onNew: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        item { FolderChip("Tous", current == null, onClick = { onSelect(null) }) }
        items(folders, key = { it }) { name ->
            var menu by remember { mutableStateOf(false) }
            Box {
                FolderChip("$name · ${counts[name] ?: 0}", current == name, onClick = { onSelect(name) }, onLongClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Renommer") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; onRename(name) })
                    DropdownMenuItem(text = { Text("Supprimer le dossier") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) }, onClick = { menu = false; onDelete(name) })
                }
            }
        }
        item {
            Surface(onClick = onNew, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.background, border = FilterChipDefaults.filterChipBorder(enabled = true, selected = false)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Dossier", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderChip(label: String, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color)
            .border(1.dp, if (selected) color else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Options du dossier")
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun MoveToFolderDialog(folders: List<String>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextDialog("Nouveau dossier", "", "Créer et ranger", onDismiss = { creating = false }) { onPick(it.trim()) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ranger dans…") },
        text = {
            Column {
                folders.forEach { name ->
                    Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { onPick(name) }.padding(vertical = 12.dp))
                }
                Text("Aucun dossier", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 12.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { creating = true }) {
                Icon(Icons.Outlined.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Nouveau dossier")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun TextDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun EmptyLibrary(modifier: Modifier, onImport: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
        Text("Ta bibliothèque est vide", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Importe un livre au format PDF depuis ton téléphone pour commencer à lire.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onImport) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Importer un PDF")
        }
    }
}

@Composable
private fun Cover(app: ReadabookApp, book: Book, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, book.id) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(app.library.coverFile(book.id).path)?.asImageBitmap() }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .aspectRatio(0.68f)
            .shadow(5.dp, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueCard(app: ReadabookApp, book: Book, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(app, book, Modifier.width(72.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Reprendre la lecture", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                Spacer(Modifier.height(2.dp))
                Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(progress = { book.progress }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                Spacer(Modifier.height(6.dp))
                Text("Page ${book.lastPage + 1} sur ${book.pageCount} · ${(book.progress * 100).toInt()} %", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(app: ReadabookApp, book: Book, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Sélectionner")) {
        Box {
            Cover(app, book, Modifier.fillMaxWidth())
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle, "Sélectionné",
                    Modifier.align(Alignment.TopEnd).padding(6.dp).background(MaterialTheme.colorScheme.background, CircleShape),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.started) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { book.progress }, Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {})
        }
    }
}
