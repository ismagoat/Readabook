package app.readabook.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(load())
    val prefs: StateFlow<ReaderPrefs> = _prefs

    fun update(change: (ReaderPrefs) -> ReaderPrefs) {
        val next = change(_prefs.value)
        _prefs.value = next
        sp.edit()
            .putString("mode", next.mode.name)
            .putString("layout", next.layout.name)
            .putString("theme", next.theme.name)
            .putString("font", next.font.name)
            .putInt("fontSize", next.fontSize)
            .putFloat("lineHeight", next.lineHeight)
            .putInt("marginDp", next.marginDp)
            .putBoolean("justify", next.justify)
            .putBoolean("cropMargins", next.cropMargins)
            .putBoolean("tapZones", next.tapZones)
            .putBoolean("volumeKeys", next.volumeKeys)
            .putBoolean("keepScreenOn", next.keepScreenOn)
            .putFloat("brightness", next.brightness)
            .putString("aiProvider", next.aiProvider.name)
            .putString("aiKey", next.aiKey)
            .putBoolean("hintsSeen", next.hintsSeen)
            .putFloat("notesStripY", next.notesStripY)
            .putInt("speedWpm", next.speedWpm)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOf(key: String, default: T): T =
        runCatching { enumValueOf<T>(sp.getString(key, default.name)!!) }.getOrDefault(default)

    private fun load(): ReaderPrefs {
        val d = ReaderPrefs()
        return ReaderPrefs(
            mode = enumOf("mode", d.mode),
            layout = enumOf("layout", d.layout),
            theme = enumOf("theme", d.theme),
            font = enumOf("font", d.font),
            fontSize = sp.getInt("fontSize", d.fontSize),
            lineHeight = sp.getFloat("lineHeight", d.lineHeight),
            marginDp = sp.getInt("marginDp", d.marginDp),
            justify = sp.getBoolean("justify", d.justify),
            cropMargins = sp.getBoolean("cropMargins", d.cropMargins),
            tapZones = sp.getBoolean("tapZones", d.tapZones),
            volumeKeys = sp.getBoolean("volumeKeys", d.volumeKeys),
            keepScreenOn = sp.getBoolean("keepScreenOn", d.keepScreenOn),
            brightness = sp.getFloat("brightness", d.brightness),
            aiProvider = enumOf("aiProvider", d.aiProvider),
            aiKey = sp.getString("aiKey", d.aiKey)!!,
            hintsSeen = sp.getBoolean("hintsSeen", d.hintsSeen),
            notesStripY = sp.getFloat("notesStripY", d.notesStripY),
            speedWpm = sp.getInt("speedWpm", d.speedWpm),
        )
    }
}
