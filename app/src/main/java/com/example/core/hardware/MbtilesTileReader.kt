package com.example.core.hardware

import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.example.core.common.AppResult
import java.io.Closeable
import java.io.File

/** Metadata parsed from an `.mbtiles` archive's `metadata` and `tiles` tables. */
data class MbtilesMetadata(
    val archiveName: String,
    val filePath: String,
    val minZoom: Int,
    val maxZoom: Int,
    val centerLat: Double?,
    val centerLon: Double?,
    val centerZoom: Int?,
)

/**
 * Zero-dependency read-only SQLite MBTiles raster tile reader with an in-memory
 * bounded [LruCache]. Performs TMS row flipping (`(1 << z) - 1 - y`) so standard
 * Web Mercator XYZ tile coordinates map directly to stored PNG/JPEG blobs.
 */
class MbtilesTileReader private constructor(
    private val database: SQLiteDatabase,
    val metadata: MbtilesMetadata,
) : Closeable {

    @Volatile
    private var isClosed = false

    private val tileCache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Loads a raster tile at XYZ coordinates or returns `null` when absent. */
    fun getTile(zoom: Int, x: Int, y: Int): Bitmap? {
        if (isClosed) return null
        if (zoom !in metadata.minZoom..metadata.maxZoom) return null
        val maxIndex = (1 shl zoom) - 1
        if (x !in 0..maxIndex || y !in 0..maxIndex) return null

        val key = "$zoom/$x/$y"
        tileCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val tmsRow = maxIndex - y
        val blob = runCatching {
            if (isClosed || !database.isOpen) return null
            database.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(zoom.toString(), x.toString(), tmsRow.toString()),
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getBlob(0) else null
            }
        }.getOrNull() ?: return null

        if (!hasSupportedImageHeader(blob)) return null

        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(blob, 0, blob.size)
        }.getOrNull() ?: return null

        if (isClosed) return null
        tileCache.put(key, bitmap)
        return bitmap
    }

    private fun hasSupportedImageHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isPng = bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        val isJpeg = bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        val isWebp = bytes[0] == 0x52.toByte() &&
            bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() &&
            bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() &&
            bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() &&
            bytes[11] == 0x50.toByte()
        return isPng || isJpeg || isWebp
    }

    override fun close() {
        isClosed = true
        tileCache.evictAll()
        runCatching { database.close() }
    }

    companion object {
        private const val MAX_CACHE_BYTES = 16 * 1024 * 1024 // 16 MiB cap

        /** Validates and opens an `.mbtiles` / `.sqlite` archive in read-only mode. */
        fun open(file: File): AppResult<MbtilesTileReader> {
            if (!file.exists() || !file.isFile) {
                return AppResult.Error("Map archive not found.")
            }

            return try {
                val db = SQLiteDatabase.openDatabase(
                    file.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                )

                val hasTilesTable = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='tiles' LIMIT 1",
                    null,
                ).use { it.moveToFirst() }

                if (!hasTilesTable) {
                    db.close()
                    return AppResult.Error("Selected SQLite file does not contain a 'tiles' table.")
                }

                val metaMap = mutableMapOf<String, String>()
                runCatching {
                    db.rawQuery("SELECT name, value FROM metadata", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val k = cursor.getString(0) ?: continue
                            val v = cursor.getString(1) ?: continue
                            metaMap[k.lowercase()] = v
                        }
                    }
                }

                var minZoom = metaMap["minzoom"]?.toIntOrNull() ?: -1
                var maxZoom = metaMap["maxzoom"]?.toIntOrNull() ?: -1
                if (minZoom < 0 || maxZoom < 0 || minZoom > maxZoom) {
                    db.rawQuery("SELECT MIN(zoom_level), MAX(zoom_level) FROM tiles", null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            minZoom = cursor.getInt(0).coerceIn(0, 20)
                            maxZoom = cursor.getInt(1).coerceIn(minZoom, 20)
                        } else {
                            minZoom = 0
                            maxZoom = 18
                        }
                    }
                }

                val centerParts = metaMap["center"]?.split(",")?.map { it.trim() }
                val centerLon = centerParts?.getOrNull(0)?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
                val centerLat = centerParts?.getOrNull(1)?.toDoubleOrNull()?.takeIf { it in -85.0511..85.0511 }
                val centerZoom = centerParts?.getOrNull(2)?.toIntOrNull()?.coerceIn(minZoom, maxZoom)

                val metadata = MbtilesMetadata(
                    archiveName = metaMap["name"]?.ifBlank { null } ?: file.name,
                    filePath = file.absolutePath,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    centerLat = centerLat,
                    centerLon = centerLon,
                    centerZoom = centerZoom,
                )

                AppResult.Success(MbtilesTileReader(db, metadata))
            } catch (throwable: Throwable) {
                AppResult.Error(
                    throwable.localizedMessage ?: "Unable to open MBTiles archive.",
                    throwable,
                )
            }
        }
    }
}
