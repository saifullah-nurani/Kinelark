package io.github.saifullah.nurani.kinelark.compose.internal

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        ImageLoader { uri, maxSizePx ->
            withContext(Dispatchers.IO) {
                val bytes = context.open(uri).use(InputStream::readBytes)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                // Only powers of two are fast, so the result is between one and two times the wanted size.
                options.inSampleSize = Integer.highestOneBit((minOf(options.outWidth, options.outHeight) / maxSizePx).coerceAtLeast(1))
                options.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap() ?: throw IOException("Not an image: $uri")
            }
        }
    }
}

/** The same kinds of addresses as `VideoSource.uri`. */
private fun Context.open(uri: String): InputStream {
    val address = uri.toUri()
    return when {
        address.scheme == "http" || address.scheme == "https" -> {
            val connection = URL(uri).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.inputStream
        }
        address.scheme == "asset" -> assets.open(address.path.orEmpty().trimStart('/'))
        uri.startsWith(ASSET_FILE) -> assets.open(Uri.decode(uri.removePrefix(ASSET_FILE)))
        address.scheme == null -> File(uri).inputStream()
        else -> contentResolver.openInputStream(address) ?: throw IOException("Cannot open $uri")
    }
}

private const val ASSET_FILE = "file:///android_asset/"
