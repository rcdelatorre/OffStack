package com.example.core.hardware

import android.content.Context
import android.os.Environment
import com.example.core.data.local.OffStackDatabase
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.domain.model.StorageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Computes real disk usage across OffStack's local directories and inspects
 * the app-specific `osmdroid` folder for user-supplied `.mbtiles` or `.sqlite`
 * offline map archives.
 */
class StorageInspector(private val context: Context) {

    /** Returns the app-specific folder where offline map archives should be placed. */
    fun getOfflineMapDirectory(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "osmdroid").apply { mkdirs() }
    }

    /** Scans the local offline map directory for supported archive files. */
    suspend fun inspectOfflineMaps(): OfflineMapInfo = withContext(Dispatchers.IO) {
        val dir = getOfflineMapDirectory()
        val entries = dir.listFiles().orEmpty()
            .filter { file ->
                file.isFile && (
                    file.name.endsWith(".mbtiles", ignoreCase = true) ||
                        file.name.endsWith(".sqlite", ignoreCase = true) ||
                        file.name.endsWith(".zip", ignoreCase = true)
                    )
            }
            .sortedBy { it.name.lowercase() }
            .map { file ->
                MapArchiveEntry(
                    fileName = file.name,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                )
            }

        OfflineMapInfo(
            directoryPath = dir.absolutePath,
            archiveFiles = entries.map { it.fileName },
            archiveEntries = entries,
        )
    }

    /** Safely removes a map archive inside the app-specific offline maps folder. */
    suspend fun deleteOfflineMapArchive(fileName: String): Boolean = withContext(Dispatchers.IO) {
        val dir = getOfflineMapDirectory().canonicalFile
        val target = File(dir, File(fileName).name).canonicalFile
        if (target.parentFile != dir || !target.isFile) return@withContext false
        target.delete()
    }

    /** Calculates total local bytes consumed by recordings, logs DB, and map archives. */
    suspend fun computeStorageSummary(
        recordingCount: Int,
        logCount: Int,
    ): StorageSummary = withContext(Dispatchers.IO) {
        val musicBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        val audioDir = File(musicBase, "offstack_audio")
        val mapDir = getOfflineMapDirectory()
        val dbFile = context.getDatabasePath(OffStackDatabase.DATABASE_NAME)

        val audioBytes = directorySizeBytes(audioDir)
        val mapBytes = directorySizeBytes(mapDir)
        val dbBytes = if (dbFile.exists()) dbFile.length() else 0L

        StorageSummary(
            totalBytes = audioBytes + mapBytes + dbBytes,
            recordingsBytes = audioBytes,
            databaseBytes = dbBytes,
            mapArchivesBytes = mapBytes,
            recordingCount = recordingCount,
            logCount = logCount,
        )
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }
}
