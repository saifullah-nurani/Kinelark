package io.github.saifullah.nurani.kinelark.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Reads an image and makes it no bigger than it has to be. */
internal fun interface ImageLoader {
    /** Throws when the image cannot be read. */
    suspend fun load(uri: String, maxSizePx: Int): ImageBitmap
}

@Composable
internal expect fun rememberImageLoader(): ImageLoader

/** Keeps the last covers, so a list does not load them again while it scrolls. Main thread only. */
internal object ArtworkCache {
    const val SMALL_PX = 256
    const val LARGE_PX = 1_024
    private const val MAX_PIXELS = 6L * LARGE_PX * LARGE_PX

    private data class Key(val uri: String, val sizePx: Int)

    /** Oldest first. */
    private val images = LinkedHashMap<Key, ImageBitmap>()

    /** One lock per image on its way. Several views often show the same cover, and it should load once. */
    private val loading = HashMap<Key, Mutex>()

    /** A cached image, so nothing flashes when a screen comes back. */
    fun find(uri: String, sizePx: Int): ImageBitmap? = find(Key(uri, sizePx))

    private fun find(key: Key): ImageBitmap? = images.remove(key)?.also { images[key] = it }

    suspend fun load(uri: String, sizePx: Int, loader: ImageLoader): ImageBitmap? {
        val key = Key(uri, sizePx)
        val lock = loading.getOrPut(key) { Mutex() }
        return try {
            lock.withLock { find(key) ?: loadNow(key, loader) }
        } finally {
            // Still locked when somebody else waits for it.
            if (!lock.isLocked) loading -= key
        }
    }

    private suspend fun loadNow(key: Key, loader: ImageLoader): ImageBitmap? {
        val image = try {
            loader.load(key.uri, key.sizePx)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A cover is decoration. The player works without it.
            return null
        }
        images[key] = image
        while (images.size > 1 && images.values.sumOf { it.width.toLong() * it.height } > MAX_PIXELS) {
            images.remove(images.keys.first())
        }
        return image
    }
}

/** The strongest hue of a picture. An average of all pixels would turn a colourful cover grey. */
internal fun ImageBitmap.mainColor(): Color {
    // One entry per hue and a last one for grey: red, green, blue and weight.
    val sums = Array(HUES + 1) { FloatArray(4) }
    val line = IntArray(width)
    val rows = min(height, 24)
    for (row in 0 until rows) {
        readPixels(line, startY = row * height / rows, height = 1)
        for (x in line.indices step max(1, width / 24)) {
            val color = Color(line[x])
            val chroma = color.chroma()
            val isGrey = chroma < 0.08f
            // Grey counts so little that a small area of colour wins, but not a few pixels.
            val weight = if (isGrey) 0.02f else chroma
            val sum = sums[if (isGrey) HUES else color.hue()]
            sum[0] += color.red * weight
            sum[1] += color.green * weight
            sum[2] += color.blue * weight
            sum[3] += weight
        }
    }
    val main = sums.maxBy { it[3] }
    return if (main[3] == 0f) Color.Gray else Color(main[0] / main[3], main[1] / main[3], main[2] / main[3])
}

private const val HUES = 12

private fun Color.chroma() = max(red, max(green, blue)) - min(red, min(green, blue))

/** The place on the colour wheel, from 0 for red up to [HUES]. Each one is centred on its colour. */
private fun Color.hue(): Int {
    val sixths = when (max(red, max(green, blue))) {
        red -> (green - blue) / chroma()
        green -> 2f + (blue - red) / chroma()
        else -> 4f + (red - green) / chroma()
    }
    return (sixths * HUES / 6f).roundToInt().mod(HUES)
}

/** A background with the hue of this colour that is about as dark or light as [base], so text stays readable. */
internal fun Color.asBackgroundLike(base: Color): Color {
    val high = max(red, max(green, blue))
    // Black has no hue.
    val strong = if (high < 0.04f) Color.White else Color(red / high, green / high, blue / high)
    return if (base.luminance() < 0.3f) {
        // Blue and red look darker than yellow or green, so they may be stronger.
        lerp(Color.Black, lerp(strong, Color.White, 0.2f), 0.26f + 0.16f * (1f - strong.luminance()))
    } else {
        lerp(Color.White, strong, 0.2f)
    }
}
