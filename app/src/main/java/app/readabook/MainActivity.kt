package app.readabook

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import app.readabook.ui.AppTheme
import app.readabook.ui.library.LibraryScreen
import app.readabook.ui.notes.NotesScreen
import app.readabook.ui.reader.ReaderScreen

class MainActivity : ComponentActivity() {

    /** Fichier reçu d'une autre application, en attente d'import. */
    private var incoming by mutableStateOf<Uri?>(null)

    /** Renvoie true si la touche a tourné la page. +1 = suivante, -1 = précédente. */
    var volumeHandler: ((Int) -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) incoming = uriFrom(intent)
        val app = application as ReadabookApp

        setContent {
            AppTheme {
                var openBookId by rememberSaveable { mutableStateOf<String?>(null) }
                var tab by rememberSaveable { mutableIntStateOf(0) }
                BackHandler(openBookId != null) { openBookId = null }

                AnimatedContent(
                    targetState = openBookId,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "navigation",
                ) { id ->
                    val book = id?.let { app.library.book(it) }
                    if (book != null) {
                        ReaderScreen(book = book, app = app, onClose = { openBookId = null })
                    } else {
                        // Hauteur de la barre d'onglets et de la barre de navigation du système.
                        val navHeight = 80.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        Box(Modifier.fillMaxSize()) {
                            if (tab == 0) {
                                LibraryScreen(
                                    app = app,
                                    incoming = incoming,
                                    onIncomingHandled = { incoming = null },
                                    onOpen = { openBookId = it },
                                    bottomPadding = navHeight,
                                )
                            } else {
                                NotesScreen(
                                    app = app,
                                    onOpenBook = { bookId, page ->
                                        app.library.moveTo(bookId, page)
                                        openBookId = bookId
                                    },
                                    bottomPadding = navHeight,
                                )
                            }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            ) {
                                NavigationBarItem(
                                    selected = tab == 0,
                                    onClick = { tab = 0 },
                                    icon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) },
                                    label = { Text("Livres") },
                                )
                                NavigationBarItem(
                                    selected = tab == 1,
                                    onClick = { tab = 1 },
                                    icon = { Icon(Icons.Outlined.EditNote, null) },
                                    label = { Text("Notes") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        uriFrom(intent)?.let { incoming = it }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
        val handler = volumeHandler
        if (direction != 0 && handler != null) {
            if (event.action == KeyEvent.ACTION_DOWN && handler(direction)) return true
            if (event.action == KeyEvent.ACTION_UP && handler(0)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun uriFrom(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }
}
