package com.example.ui.map

import android.graphics.Bitmap
import com.example.core.common.AppResult
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.hardware.MbtilesMetadata
import com.example.core.hardware.MbtilesTileReader
import com.example.core.hardware.StorageInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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
}
