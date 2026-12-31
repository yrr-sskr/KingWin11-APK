package com.king.win11

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object ArchiveManager {

    suspend fun processAndAutoClean(
        downloadedFile: File,
        targetDir: File,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (!downloadedFile.exists()) {
            onStatus("Error: Download file nahi mili.")
            return@withContext false
        }

        if (!targetDir.exists()) targetDir.mkdirs()

        val name = downloadedFile.name.lowercase()
        var success = false

        try {
            when {
                name.endsWith(".zip") -> {
                    onStatus("ZIP extract ho rahi hai: ${downloadedFile.name}...")
                    extractZip(downloadedFile, targetDir)
                    success = true
                }
                name.endsWith(".iso") || name.endsWith(".img") -> {
                    onStatus("ISO/IMG ready ki ja rahi hai: ${downloadedFile.name}...")
                    val destFile = File(targetDir, downloadedFile.name)
                    if (downloadedFile.canonicalPath != destFile.canonicalPath) {
                        downloadedFile.copyTo(destFile, overwrite = true)
                    }
                    success = true
                }
                else -> {
                    onStatus("Unsupported format: Sirf .zip, .iso, ya .img daalo.")
                    return@withContext false
                }
            }
        } catch (e: Exception) {
            onStatus("Error: ${e.message}")
            return@withContext false
        }

        if (success) {
            val cleaned = cleanupLeftoverFiles(downloadedFile, targetDir)
            if (cleaned) {
                onStatus("Done! Faltu archive delete ho gayi, storage double nahi hogi.")
            } else {
                onStatus("File ready hai, par temp file delete nahi ho payi.")
            }
        }
        return@withContext success
    }

    private fun extractZip(zipFile: File, targetDir: File) {
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            val buffer = ByteArray(64 * 1024)
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                    throw SecurityException("Invalid path: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var len: Int
                        while (zis.read(buffer).also { len = it } > 0) {
                            fos.write(buffer, 0, len)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun cleanupLeftoverFiles(originalArchive: File, targetDir: File): Boolean {
        var allCleared = true
        val lowerName = originalArchive.name.lowercase()
        // Sirf tabhi delete kare jab .zip ho ya copy ban chuki ho
        if (lowerName.endsWith(".zip") || lowerName.endsWith(".tmp") || originalArchive.parentFile != targetDir) {
            if (originalArchive.exists()) {
                allCleared = originalArchive.delete()
            }
        }

        // Koi bhi bachi hui .tmp, .part, ya .zip saaf kar do
        targetDir.walkBottomUp().forEach { file ->
            if (file.isFile) {
                val fName = file.name.lowercase()
                if (fName.endsWith(".tmp") || fName.endsWith(".part") || fName.endsWith(".zip")) {
                    file.delete()
                }
            }
        }
        return allCleared
    }
}
