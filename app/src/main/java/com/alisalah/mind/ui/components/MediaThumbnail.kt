package com.alisalah.mind.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ThumbnailLoader {
    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(path: String, maxSizePx: Int = 360): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$path@$maxSizePx"
        cache.get(key)?.let { return@withContext it }
        val file = File(path)
        if (!file.exists()) return@withContext null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > maxSizePx * 2) sample *= 2
            val bmp = BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return@runCatching null
            cache.put(key, bmp)
            bmp
        }.getOrNull()
    }
}

@Composable
fun rememberVaultImage(path: String?, maxSizePx: Int = 360): ImageBitmap? {
    val state = produceState<ImageBitmap?>(initialValue = null, key1 = path, key2 = maxSizePx) {
        value = if (path.isNullOrBlank()) null else ThumbnailLoader.load(path, maxSizePx)?.asImageBitmap()
    }
    return state.value
}
