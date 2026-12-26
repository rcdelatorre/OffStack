package com.example.ui.map

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Non-blocking memory cache that loads MBTiles raster tiles on [Dispatchers.IO],
 * converts decoded [Bitmap]s to [ImageBitmap] once off the UI thread, and avoids
 * repeatedly querying missing tiles during pan/zoom gestures.
 */
internal class AsyncMapTileCache(
    private val tileProvider: (zoom: Int, x: Int, y: Int) -> Bitmap?,
    private val onTileReady: () -> Unit,
) {
    private var scope: CoroutineScope = newScope()
    private val imageCache = object : LruCache<String, ImageBitmap>(MAX_CACHED_TILES) {}
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val missingKeys = ConcurrentHashMap.newKeySet<String>()
    private var currentArchiveKey: String? = null

    /** Resets cached tiles whenever the active archive changes. */
    fun bindArchive(archiveKey: String?) {
        if (currentArchiveKey == archiveKey) return
        currentArchiveKey = archiveKey
        clear()
    }

    /** Returns a cached [ImageBitmap] immediately or schedules an async IO fetch on miss. */
    fun getOrRequest(zoom: Int, x: Int, y: Int): ImageBitmap? {
        val key = "$zoom/$x/$y"
        imageCache.get(key)?.let { return it }
        if (missingKeys.contains(key)) return null
        if (!inFlightKeys.add(key)) return null

        val archiveSnapshot = currentArchiveKey
        scope.launch {
            val loaded: ImageBitmap? = withContext(Dispatchers.IO) {
                runCatching { tileProvider(zoom, x, y)?.asImageBitmap() }.getOrNull()
            }
            inFlightKeys.remove(key)
            if (currentArchiveKey != archiveSnapshot) return@launch

            if (loaded != null) {
                imageCache.put(key, loaded)
                onTileReady()
            } else {
                if (missingKeys.size >= MAX_MISSING_KEYS) {
                    missingKeys.clear()
                }
                missingKeys.add(key)
            }
        }
        return null
    }

    fun clear() {
        scope.cancel()
        scope = newScope()
        inFlightKeys.clear()
        missingKeys.clear()
        imageCache.evictAll()
    }

    fun dispose() {
        scope.cancel()
        inFlightKeys.clear()
        missingKeys.clear()
        imageCache.evictAll()
    }

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private companion object {
        const val MAX_CACHED_TILES = 96
        const val MAX_MISSING_KEYS = 512
    }
}
