package app.readabook.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.readabook.data.ReadingThemeId

private val Light = lightColorScheme(
    primary = Color(0xFF2F4A43),
    onPrimary = Color(0xFFFBF8F1),
    primaryContainer = Color(0xFFDCE6DF),
    onPrimaryContainer = Color(0xFF1B2F29),
    secondary = Color(0xFF8A6D3B),
    secondaryContainer = Color(0xFFDCE6DF),
    onSecondaryContainer = Color(0xFF1B2F29),
    background = Color(0xFFFBF8F1),
    onBackground = Color(0xFF26241F),
    surface = Color(0xFFFBF8F1),
    onSurface = Color(0xFF26241F),
    surfaceVariant = Color(0xFFEDE7DA),
    onSurfaceVariant = Color(0xFF5F5A4E),
    surfaceContainerLow = Color(0xFFF5F0E5),
    surfaceContainer = Color(0xFFF1EBDE),
    surfaceContainerHigh = Color(0xFFEDE6D8),
    surfaceContainerHighest = Color(0xFFE8E0D0),
    outlineVariant = Color(0xFFD9D1BF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C9BC),
    onPrimary = Color(0xFF16302A),
    primaryContainer = Color(0xFF2F4A43),
    onPrimaryContainer = Color(0xFFDCE6DF),
    secondary = Color(0xFFD3B783),
    secondaryContainer = Color(0xFF2F4A43),
    onSecondaryContainer = Color(0xFFDCE6DF),
    background = Color(0xFF171614),
    onBackground = Color(0xFFE7E2D7),
    surface = Color(0xFF171614),
    onSurface = Color(0xFFE7E2D7),
    surfaceVariant = Color(0xFF2B2925),
    onSurfaceVariant = Color(0xFFB5AFA2),
    surfaceContainerLow = Color(0xFF1E1D1A),
    surfaceContainer = Color(0xFF23211E),
    surfaceContainerHigh = Color(0xFF2B2925),
    surfaceContainerHighest = Color(0xFF34322D),
    outlineVariant = Color(0xFF45423B),
)

private val AppTypography = Typography().run {
    copy(
        headlineLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp),
        titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    )
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
        content = content,
    )
}

/** Couleurs de lecture : le fond, le texte, et le filtre appliqué aux pages du PDF pour s'y fondre. */
class ReadingTheme(
    val id: ReadingThemeId,
    val label: String,
    val background: Color,
    val text: Color,
    val faint: Color,
    val accent: Color,
    val isDark: Boolean,
) {
    val pageFilter: ColorMatrix = if (isDark) invertInto(background, text) else multiplyBy(background, text)
}

val ReadingThemes = listOf(
    ReadingTheme(ReadingThemeId.PAPER, "Papier", Color(0xFFFBF8F1), Color(0xFF2A2822), Color(0xFF8D8778), Color(0xFF2F6B5B), false),
    ReadingTheme(ReadingThemeId.SEPIA, "Sépia", Color(0xFFF2E6CE), Color(0xFF47371F), Color(0xFF94805F), Color(0xFF8A5A1E), false),
    ReadingTheme(ReadingThemeId.DUSK, "Crépuscule", Color(0xFF26282B), Color(0xFFD5D2CA), Color(0xFF85857F), Color(0xFF8FC3B1), true),
    ReadingTheme(ReadingThemeId.NIGHT, "Nuit", Color(0xFF000000), Color(0xFFB9B5AC), Color(0xFF6E6B65), Color(0xFF8FC3B1), true),
)

val HighlightColors = listOf(Color(0xFFF2CF4A), Color(0xFF7CCB86), Color(0xFF79B4EE), Color(0xFFEE93BC))

fun readingTheme(id: ReadingThemeId) = ReadingThemes.first { it.id == id }

/** Barres et panneaux prennent les couleurs de la page : pas de bandeau clair en pleine lecture de nuit. */
fun readerColorScheme(t: ReadingTheme): ColorScheme {
    val bg = t.background
    val ink = t.text
    fun tone(f: Float) = lerp(bg, ink, f)
    val base = if (t.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = t.accent,
        onPrimary = bg,
        primaryContainer = lerp(bg, t.accent, 0.2f),
        onPrimaryContainer = ink,
        secondary = t.accent,
        onSecondary = bg,
        secondaryContainer = lerp(bg, t.accent, if (t.isDark) 0.42f else 0.24f),
        onSecondaryContainer = ink,
        background = bg,
        onBackground = ink,
        surface = bg,
        onSurface = ink,
        surfaceVariant = tone(0.12f),
        onSurfaceVariant = lerp(ink, bg, 0.25f),
        surfaceContainerLowest = bg,
        surfaceContainerLow = tone(0.05f),
        surfaceContainer = tone(0.07f),
        surfaceContainerHigh = tone(0.1f),
        surfaceContainerHighest = tone(0.14f),
        surfaceTint = t.accent,
        outline = tone(0.45f),
        outlineVariant = tone(0.2f),
    )
}

private fun Color.channels() = floatArrayOf(red * 255f, green * 255f, blue * 255f)

/** Blanc → fond, noir → texte, couleurs conservées. */
private fun multiplyBy(paper: Color, ink: Color): ColorMatrix {
    val b = paper.channels()
    val f = ink.channels()
    val k = FloatArray(3) { (b[it] - f[it]) / 255f }
    return ColorMatrix(
        floatArrayOf(
            k[0], 0f, 0f, 0f, f[0],
            0f, k[1], 0f, 0f, f[1],
            0f, 0f, k[2], 0f, f[2],
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/** Inverse la page (blanc → fond sombre, noir → texte clair), puis rétablit la teinte des images. */
private fun invertInto(paper: Color, ink: Color): ColorMatrix {
    val b = paper.channels()
    val f = ink.channels()
    val k = FloatArray(3) { (f[it] - b[it]) / 255f }
    // Rotation de teinte de 180° (formule CSS hue-rotate).
    val h = arrayOf(
        floatArrayOf(-0.574f, 1.430f, 0.144f),
        floatArrayOf(0.426f, 0.430f, 0.144f),
        floatArrayOf(0.426f, 1.430f, -0.856f),
    )
    return ColorMatrix(
        floatArrayOf(
            -k[0] * h[0][0], -k[0] * h[0][1], -k[0] * h[0][2], 0f, b[0] + 255f * k[0],
            -k[1] * h[1][0], -k[1] * h[1][1], -k[1] * h[1][2], 0f, b[1] + 255f * k[1],
            -k[2] * h[2][0], -k[2] * h[2][1], -k[2] * h[2][2], 0f, b[2] + 255f * k[2],
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}
