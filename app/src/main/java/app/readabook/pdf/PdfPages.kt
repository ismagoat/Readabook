package app.readabook.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.ParcelFileDescriptor
import android.util.LruCache
import app.readabook.data.PageRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Extrémité d'une sélection : un caractère précis si on le connaît, sinon un point de la page (fractions). */
data class SelectionAnchor(val index: Int, val x: Float, val y: Float)

data class PageTextSelection(val text: String, val rects: List<PageRect>, val start: SelectionAnchor, val stop: SelectionAnchor)

/** Recolle les lignes du PDF : retours à la ligne, tirets de césure et caractères de contrôle. */
fun cleanPdfText(raw: String): String = raw
    .replace("\uFFFE", "-").replace("\u0002", "-").replace("\u00AD", "-")
    .replace(Regex("-\\s*\\r?\\n\\s*(?=\\p{Ll})"), "")
    .replace(Regex("\\s*\\r?\\n\\s*"), " ")
    .trim()

/**
 * Rendu des pages avec le moteur PDF d'Android. PdfRenderer n'ouvre qu'une page à la fois :
 * tout passe par une file séquentielle.
 */
class PdfPages private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val closeScope: CoroutineScope,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val queue = Dispatchers.IO.limitedParallelism(1)

    val pageCount: Int = renderer.pageCount

    private data class Key(val page: Int, val width: Int, val crop: Boolean)

    private val cache = object : LruCache<Key, Bitmap>(192 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    private val ratios = ConcurrentHashMap<Long, Float>()
    private val regions = ConcurrentHashMap<Long, RectF>()
    private val ownBounds = HashMap<Int, RectF>()
    private var oddCrop: RectF? = null
    private var evenCrop: RectF? = null
    private var closed = false

    private fun ratioKey(page: Int, crop: Boolean) = page * 2L + if (crop) 1 else 0

    /** Largeur / hauteur, connue ou estimée d'après les pages déjà rendues. */
    fun knownRatio(page: Int, crop: Boolean): Float =
        ratios[ratioKey(page, crop)]
            ?: ratios[ratioKey(page - 1, crop)]
            ?: ratios[ratioKey(0, crop)]
            ?: 0.72f

    fun cached(page: Int, width: Int, crop: Boolean): Bitmap? = cache.get(Key(page, width, crop))

    suspend fun render(page: Int, width: Int, crop: Boolean): Bitmap? {
        val key = Key(page, width, crop)
        cache.get(key)?.let { return it }
        return withContext(queue) {
            if (closed || page !in 0 until pageCount || width <= 0) return@withContext null
            cache.get(key)?.let { return@withContext it }
            try {
                val region = if (crop) cropFor(page) else FULL
                regions[ratioKey(page, crop)] = region
                renderer.openPage(page).use { p ->
                    val rw = region.width() * p.width
                    val rh = region.height() * p.height
                    val scale = width / rw
                    val height = (rh * scale).roundToInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = Matrix().apply {
                        postTranslate(-region.left * p.width, -region.top * p.height)
                        postScale(scale, scale)
                    }
                    p.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    ratios[ratioKey(page, crop)] = width.toFloat() / height
                    cache.put(key, bitmap)
                    bitmap
                }
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                cache.evictAll()
                null
            }
        }
    }

    /** Zone de la page réellement affichée, en fractions de la page entière. */
    fun knownRegion(page: Int, crop: Boolean): RectF? = regions[ratioKey(page, crop)]

    /** Sélectionne le texte entre deux extrémités. Deux points identiques : le mot touché. */
    suspend fun select(page: Int, a: SelectionAnchor, b: SelectionAnchor): PageTextSelection? = withContext(queue) {
        if (closed) return@withContext null
        try {
            renderer.openPage(page).use { p ->
                fun boundary(s: SelectionAnchor) = if (s.index >= 0) {
                    SelectionBoundary(s.index)
                } else {
                    SelectionBoundary(Point((s.x * p.width).roundToInt(), (s.y * p.height).roundToInt()))
                }
                val selection = p.selectContent(boundary(a), boundary(b)) ?: return@use null
                val contents = selection.selectedTextContents
                val text = cleanPdfText(contents.joinToString("") { it.text.orEmpty() })
                if (text.isBlank()) return@use null
                PageTextSelection(
                    text,
                    contents.flatMap { c -> c.bounds.map { it.toPageRect(p) } },
                    a.copy(index = selection.start?.index ?: -1),
                    b.copy(index = selection.stop?.index ?: -1),
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Toutes les occurrences d'un texte sur la page. */
    suspend fun findRects(page: Int, query: String): List<PageRect> = withContext(queue) {
        if (closed || query.isBlank()) return@withContext emptyList()
        try {
            renderer.openPage(page).use { p ->
                p.searchText(query).flatMap { match -> match.bounds.map { it.toPageRect(p) } }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Rang, parmi les occurrences de [text] sur la page, de celle qui se trouve à cet endroit. */
    suspend fun occurrenceAt(page: Int, text: String, at: PageRect): Int = withContext(queue) {
        if (closed) return@withContext 0
        try {
            renderer.openPage(page).use { p ->
                val centerX = (at.l + at.r) / 2 * p.width
                val centerY = (at.t + at.b) / 2 * p.height
                p.searchText(text).indexOfFirst { m -> m.bounds.any { it.contains(centerX, centerY) } }.coerceAtLeast(0)
            }
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Retrouve sur la page un passage surligné en mode Texte. On cherche d'abord le passage entier ;
     * si une coupure de ligne l'empêche, on repère ses premiers et ses derniers mots, à condition
     * qu'ils soient à une distance compatible avec la longueur du passage.
     *
     * [continuation] : le passage a commencé sur la page précédente, on n'en cherche que la fin.
     */
    suspend fun locatePassage(page: Int, text: String, occurrence: Int = 0, continuation: Boolean = false): List<PageRect> = withContext(queue) {
        if (closed) return@withContext emptyList()
        try {
            renderer.openPage(page).use { p ->
                val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (words.isEmpty()) return@use emptyList()
                if (!continuation) {
                    val whole = p.searchText(words.joinToString(" "))
                    (whole.getOrNull(occurrence) ?: whole.firstOrNull())?.let { m -> return@use m.bounds.map { it.toPageRect(p) } }
                }
                // Trop court pour être coupé proprement : mieux vaut ne rien marquer que marquer au hasard.
                if (words.size < 6) return@use emptyList()
                fun find(chunk: List<String>) = p.searchText(chunk.joinToString(" "))
                val heads = find(words.take(4))
                val tails = find(words.takeLast(4))
                val maxSpan = text.length + text.length / 4 + 40
                val head = heads.firstOrNull { h -> tails.any { it.textStartIndex in h.textStartIndex..(h.textStartIndex + maxSpan) } }
                val tail = head?.let { h -> tails.first { it.textStartIndex >= h.textStartIndex } }
                val start: Point
                val end: Point
                when {
                    head != null && tail != null -> {
                        val a = head.bounds.first()
                        val b = tail.bounds.last()
                        start = Point(a.left.roundToInt() + 1, a.centerY().roundToInt())
                        end = Point(b.right.roundToInt() - 1, b.centerY().roundToInt())
                    }
                    // Le passage déborde sur la page suivante : de son début jusqu'au bas de la page.
                    !continuation && heads.size == 1 -> {
                        val a = heads[0].bounds.first()
                        start = Point(a.left.roundToInt() + 1, a.centerY().roundToInt())
                        end = Point(p.width, p.height)
                    }
                    // Suite du passage : du haut de la page jusqu'à sa fin.
                    continuation && tails.size == 1 && heads.isEmpty() -> {
                        val b = tails[0].bounds.last()
                        start = Point(0, 0)
                        end = Point(b.right.roundToInt() - 1, b.centerY().roundToInt())
                    }
                    else -> return@use emptyList()
                }
                val selection = p.selectContent(SelectionBoundary(start), SelectionBoundary(end)) ?: return@use emptyList()
                selection.selectedTextContents.flatMap { c -> c.bounds.map { it.toPageRect(p) } }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun RectF.toPageRect(p: PdfRenderer.Page) =
        PageRect(left / p.width, top / p.height, right / p.width, bottom / p.height)

    /** Vignette de couverture, sans recadrage. */
    suspend fun thumbnail(page: Int, width: Int): Bitmap? = render(page, width, crop = false)

    fun close() {
        closeScope.launch(queue) {
            closed = true
            cache.evictAll()
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }

    // --- Recadrage -------------------------------------------------------------------------------

    /**
     * Les marges sont mesurées sur un échantillon du livre, séparément pour les pages paires et impaires,
     * pour que le texte garde la même taille d'une page à l'autre. Une page qui déborde de ces marges
     * (illustration pleine page) conserve son contenu entier.
     */
    private fun cropFor(page: Int): RectF {
        if (oddCrop == null) measureBookMargins()
        val base = if (page % 2 == 0) evenCrop!! else oddCrop!!
        val own = ownBounds.getOrPut(page) { contentBounds(page) ?: base }
        val union = RectF(base)
        val slack = 0.004f
        if (own.left < base.left - slack) union.left = own.left
        if (own.top < base.top - slack) union.top = own.top
        if (own.right > base.right + slack) union.right = own.right
        if (own.bottom > base.bottom + slack) union.bottom = own.bottom
        return pad(union)
    }

    private fun measureBookMargins() {
        val first = (pageCount * 0.05f).toInt()
        val last = (pageCount * 0.95f).toInt().coerceAtLeast(first)
        val samples = (first..last).let { range ->
            val count = range.count()
            val step = (count / 24).coerceAtLeast(1)
            range.step(step).toList()
        }
        val measured = samples.mapNotNull { page -> contentBounds(page)?.let { ownBounds[page] = it; page to it } }
        evenCrop = combine(measured.filter { it.first % 2 == 0 }.map { it.second })
            ?: combine(measured.map { it.second }) ?: FULL
        oddCrop = combine(measured.filter { it.first % 2 == 1 }.map { it.second })
            ?: combine(measured.map { it.second }) ?: FULL
    }

    private fun combine(bounds: List<RectF>): RectF? {
        if (bounds.isEmpty()) return null
        fun low(sel: (RectF) -> Float) = bounds.map(sel).sorted().let { it[(it.size * 0.2f).toInt().coerceAtMost(it.lastIndex)] }
        fun high(sel: (RectF) -> Float) = bounds.map(sel).sortedDescending().let { it[(it.size * 0.2f).toInt().coerceAtMost(it.lastIndex)] }
        return RectF(
            low { it.left }.coerceAtMost(MAX_CROP),
            low { it.top }.coerceAtMost(MAX_CROP),
            high { it.right }.coerceAtLeast(1 - MAX_CROP),
            high { it.bottom }.coerceAtLeast(1 - MAX_CROP),
        )
    }

    private fun pad(r: RectF) = RectF(
        (r.left - PADDING).coerceAtLeast(0f),
        (r.top - PADDING).coerceAtLeast(0f),
        (r.right + PADDING).coerceAtMost(1f),
        (r.bottom + PADDING).coerceAtMost(1f),
    )

    private fun contentBounds(page: Int): RectF? = try {
        renderer.openPage(page).use { p ->
            val w = 180
            val h = (w * p.height.toFloat() / p.width).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, Matrix().apply { setScale(w.toFloat() / p.width, h.toFloat() / p.height) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            bmp.recycle()
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            for (y in 0 until h) for (x in 0 until w) {
                val c = px[y * w + x]
                val lum = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
                if (lum < 225) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
            if (maxX < 0) null else RectF(minX.toFloat() / w, minY.toFloat() / h, (maxX + 1f) / w, (maxY + 1f) / h)
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        private val FULL = RectF(0f, 0f, 1f, 1f)
        private const val MAX_CROP = 0.3f
        private const val PADDING = 0.018f

        /** @throws SecurityException si le PDF est protégé par un mot de passe. */
        fun open(file: File, closeScope: CoroutineScope): PdfPages {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                return PdfPages(pfd, PdfRenderer(pfd), closeScope)
            } catch (e: Exception) {
                runCatching { pfd.close() }
                throw e
            }
        }
    }
}
