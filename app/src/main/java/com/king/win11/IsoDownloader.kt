package com.king.win11

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

object IsoDownloader {
    suspend fun downloadWithResume(
        urlStr: String,
        destFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val existingBytes = if (destFile.exists()) destFile.length() else 0L
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000

        if (existingBytes > 0) {
            conn.setRequestProperty("Range", "bytes=$existingBytes-")
        }

        val responseCode = conn.responseCode
        val isResuming = responseCode == HttpURLConnection.HTTP_PARTIAL
        val totalBytes = if (isResuming) {
            existingBytes + conn.contentLengthLong
        } else {
            conn.contentLengthLong
        }

        val raf = RandomAccessFile(destFile, "rw")
        if (isResuming) {
            raf.seek(existingBytes)
        } else {
            raf.setLength(0)
        }

        val buffer = ByteArray(64 * 1024)
        var downloaded = if (isResuming) existingBytes else 0L

        conn.inputStream.use { input ->
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                raf.write(buffer, 0, bytesRead)
                downloaded += bytesRead
                onProgress(downloaded, totalBytes)
            }
        }
        raf.close()
        conn.disconnect()
    }
}
