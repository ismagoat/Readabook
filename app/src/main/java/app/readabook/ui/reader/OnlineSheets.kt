package app.readabook.ui.reader

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.readabook.data.AiProvider
import app.readabook.data.ReaderPrefs
import app.readabook.online.AiClient
import app.readabook.online.AiKeyException
import app.readabook.online.ChatMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

private fun copy(context: Context, text: String) {
    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clip.setPrimaryClip(ClipData.newPlainText("Readabook", text))
}

private fun openUrl(context: Context, url: String) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

// --- Traduire -------------------------------------------------------------------------------------

/**
 * Confie le texte à l'application Google Traduction, qui s'affiche par-dessus la lecture.
 * Si elle n'est pas installée, le site s'ouvre dans le navigateur. Renvoie false si rien n'a pu s'ouvrir.
 */
fun openTranslation(context: Context, text: String): Boolean {
    val app = Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        .setPackage("com.google.android.apps.translate")
    try {
        context.startActivity(app)
        return true
    } catch (_: ActivityNotFoundException) {
        // Pas d'application : on passe au site.
    }
    val target = Locale.getDefault().language
    val url = "https://translate.google.com/?sl=auto&tl=$target&op=translate&text=" + Uri.encode(text.take(3500))
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

// --- Demander à l'IA ------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskAiSheet(
    prefs: ReaderPrefs,
    bookTitle: String,
    passage: String?,
    pageText: String,
    onSettings: ((ReaderPrefs) -> ReaderPrefs) -> Unit,
    onSaveToNotes: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var waiting by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    val system = remember(bookTitle, passage, pageText) {
        buildString {
            append("Tu aides une personne à lire le livre « $bookTitle ». Réponds simplement, de façon concise, dans la langue de sa question.")
            if (!passage.isNullOrBlank()) append("\n\nPassage sélectionné :\n").append(passage.take(4000))
            else if (pageText.isNotBlank()) append("\n\nTexte de la page en cours :\n").append(pageText)
        }
    }

    fun send(question: String) {
        val q = question.trim()
        if (q.isEmpty() || busy) return
        messages += ChatMessage("user", q)
        input = ""
        error = null
        busy = true
        scope.launch {
            try {
                val answer = AiClient.ask(
                    listOf(ChatMessage("system", system)) + messages,
                    prefs.aiProvider,
                    prefs.aiKey,
                    onWaiting = { waiting = it },
                )
                messages += ChatMessage("assistant", answer)
                list.animateScrollToItem(messages.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: AiKeyException) {
                error = "Cette clé n'est pas acceptée par le service. Vérifie-la dans les réglages."
            } catch (_: Exception) {
                error = "Pas de réponse pour le moment. Vérifie ta connexion et réessaie, ou ouvre DeepSeek."
            }
            busy = false
            waiting = 0
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), properties = themedSheetProperties()) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Demander à l'IA", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { showSettings = !showSettings }) { Icon(Icons.Outlined.Settings, "Choisir le service d'IA") }
            }
            if (showSettings) {
                AiSettings(prefs, onSettings)
            } else {
                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    item {
                        if (!passage.isNullOrBlank()) {
                            Text(
                                passage,
                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (messages.isEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val prompts = if (passage.isNullOrBlank()) {
                                    listOf("Résume cette page", "Qui sont les personnages ici ?", "Explique les idées clés")
                                } else {
                                    listOf("Explique ce passage", "Simplifie-le", "Quel est le sens de ce mot ?")
                                }
                                prompts.forEach { p ->
                                    Surface(
                                        onClick = { send(p) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) { Text(p, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
                                }
                            }
                        }
                    }
                    items(messages) { m ->
                        if (m.role == "user") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(m.content, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                }
                            }
                        } else {
                            Column {
                                SelectionContainer { Text(renderLight(m.content), style = MaterialTheme.typography.bodyMedium) }
                                Row {
                                    TextButton(onClick = { onSaveToNotes(m.content) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Ajouter aux notes") }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(onClick = { copy(context, m.content) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Copier") }
                                }
                            }
                        }
                    }
                    if (busy) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    if (waiting > 0) "Le service gratuit limite le rythme : réponse dans $waiting s…" else "Réflexion…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    error?.let { e -> item { Text(e, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
                }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Ta question") },
                        maxLines = 4,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(enabled = input.isNotBlank() && !busy, onClick = { send(input) }) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Envoyer")
                    }
                }
                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Ta question et l'extrait sont envoyés au service.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        // DeepSeek n'accepte pas de question pré-remplie : on la met dans le presse-papiers.
                        val question = (if (!passage.isNullOrBlank()) "« ${passage.take(3000)} »\n\n" else "") + input.ifBlank { "Explique ce passage du livre « $bookTitle »." }
                        copy(context, question)
                        openUrl(context, "https://chat.deepseek.com/")
                    }) { Text("Ouvrir DeepSeek") }
                }
            }
        }
    }
}

@Composable
private fun AiSettings(prefs: ReaderPrefs, onSettings: ((ReaderPrefs) -> ReaderPrefs) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
        AiProvider.entries.forEach { provider ->
            Row(
                Modifier.fillMaxWidth().clickable { onSettings { it.copy(aiProvider = provider) } }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = prefs.aiProvider == provider, onClick = { onSettings { it.copy(aiProvider = provider) } })
                Text(AiClient.providerNames.getValue(provider), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (prefs.aiProvider == AiProvider.FREE) {
            Text(
                "Aucun compte à créer. Le service limite à une réponse toutes les 45 secondes environ : l'application attend et réessaie toute seule.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            OutlinedTextField(
                value = prefs.aiKey,
                onValueChange = { v -> onSettings { it.copy(aiKey = v.trim()) } },
                label = { Text("Clé API") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "La clé reste sur ce téléphone et n'est envoyée qu'au service choisi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Les réponses arrivent souvent avec du gras en Markdown : on l'affiche plutôt que de montrer les astérisques. */
private fun renderLight(text: String): AnnotatedString = buildAnnotatedString {
    val parts = text.split("**")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}
