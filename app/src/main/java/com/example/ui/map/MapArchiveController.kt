package com.example.ui.map

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.common.AppResult
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.hardware.MbtilesMetadata
import com.example.core.hardware.MbtilesTileReader
import com.example.core.hardware.StorageInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Type-safe result of importing an MBTiles archive from a content URI. */
internal sealed interface MbtilesCopyResult {
    data class Success(val file: File) : MbtilesCopyResult
    data object InvalidArchive : MbtilesCopyResult
    data object TooLarge : MbtilesCopyResult
    data object Failed : MbtilesCopyResult
}

/** Encapsulates offline MBTiles archive inspection, reader lifecycle, and deletion. */
internal class MapArchiveController(
    private val storageInspector: StorageInspector,
) {
    private var tileReader: MbtilesTileReader? = null

    fun getTile(zoom: Int, x: Int, y: Int): Bitmap? = tileReader?.getTile(zoom, x, y)

    fun hasOpenReader(): Boolean = tileReader != null

    suspend fun inspect(): OfflineMapInfo = storageInspector.inspectOfflineMaps()

    fun findFirstMbtiles(info: OfflineMapInfo): File? {
        val fileName = info.archiveFiles.firstOrNull {
            it.endsWith(".mbtiles", ignoreCase = true) || it.endsWith(".sqlite", ignoreCase = true)
        } ?: return null
        return File(info.directoryPath, fileName)
    }

    suspend fun openArchive(file: File): AppResult<MbtilesMetadata> {
        return when (val result = withContext(Dispatchers.IO) { MbtilesTileReader.open(file) }) {
            is AppResult.Success -> {
                tileReader?.close()
                tileReader = result.data
                AppResult.Success(result.data.metadata)
            }
            is AppResult.Error -> result
        }
    }

    suspend fun deleteArchive(entry: MapArchiveEntry, activePath: String?): Pair<Boolean, Boolean> {
        val closedActive = if (activePath == entry.filePath) {
            close()
            true
        } else {
            false
        }
        val deleted = storageInspector.deleteOfflineMapArchive(entry.fileName)
        return closedActive to deleted
    }

    fun close() {
        tileReader?.close()
        tileReader = null
    }

    companion object {
        const val MAX_MBTILES_BYTES = 250L * 1024L * 1024L

        /** Validates SQLite header and streams an imported MBTiles document into app-specific storage. */
        suspend fun copyMbtilesFromUri(
            resolver: ContentResolver,
            uri: Uri,
            mapDir: File,
        ): MbtilesCopyResult = withContext(Dispatchers.IO) {
            runCatching<MbtilesCopyResult> {
                mapDir.mkdirs()
                val rawName = runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                val baseName = rawName
                    ?.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    ?.take(64)
                    ?.takeIf { it.isNotBlank() }
                    ?: "map_${System.currentTimeMillis()}.mbtiles"
                val normalizedName = if (
                    baseName.endsWith(".mbtiles", ignoreCase = true) ||
                    baseName.endsWith(".sqlite", ignoreCase = true)
                ) baseName else "$baseName.mbtiles"
                var destFile = File(mapDir, normalizedName)
                if (destFile.exists()) {
                    val stem = normalizedName.substringBeforeLast('.')
                    val ext = normalizedName.substringAfterLast('.', "mbtiles")
                    destFile = File(mapDir, "${stem}_${System.currentTimeMillis() % 10000}.$ext")
                }
                val input = resolver.openInputStream(uri) ?: return@runCatching MbtilesCopyResult.Failed
                input.use { stream ->
                    val header = ByteArray(16)
                    val headerRead = stream.read(header)
                    val magic = if (headerRead > 0) String(header, 0, headerRead, Charsets.US_ASCII) else ""
                    if (!magic.startsWith("SQLite format 3")) {
                        return@runCatching MbtilesCopyResult.InvalidArchive
                    }
                    var totalBytes = headerRead.toLong()
                    FileOutputStream(destFile).use { out ->
                        out.write(header, 0, headerRead)
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read == -1) break
                            totalBytes += read
                            if (totalBytes > MAX_MBTILES_BYTES) {
                                destFile.delete()
                                return@runCatching MbtilesCopyResult.TooLarge
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
                MbtilesCopyResult.Success(destFile)
            }.getOrDefault(MbtilesCopyResult.Failed)
        }
    }
}
