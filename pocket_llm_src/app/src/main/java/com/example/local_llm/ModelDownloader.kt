package com.example.local_llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

private const val DOWNLOAD_BUFFER_SIZE = 128 * 1024

data class ModelDownloadProgress(
    val fileName: String,
    val bytesDownloaded: Long,
    val totalBytes: Long?
)

class ModelDownloader(
    private val modelFileResolver: ModelFileResolver
) {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_REDIRECTS = 6
        private const val PROGRESS_STEP_BYTES = 512 * 1024L
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    }

    suspend fun downloadModel(
        descriptor: ModelDescriptor,
        onProgress: (ModelDownloadProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        descriptor.downloadFiles.forEach { downloadFile ->
            coroutineContext.ensureActive()
            downloadFile(descriptor, downloadFile, onProgress)
        }
    }

    private suspend fun downloadFile(
        descriptor: ModelDescriptor,
        downloadFile: ModelDownloadFile,
        onProgress: (ModelDownloadProgress) -> Unit
    ) {
        val targetFile = modelFileResolver.getDownloadedFile(descriptor, downloadFile.localFileName)
        val modelDirectory = modelFileResolver.getModelDirectory(descriptor)
        val manifest = ModelDownloadManifest(modelDirectory)
        if (targetFile.exists() && targetFile.length() > 0L) {
            val expectedBytes = downloadFile.expectedBytes
            if (expectedBytes != null && targetFile.length() != expectedBytes) {
                if (!targetFile.delete() && targetFile.exists()) {
                    throw IOException("Could not remove incomplete ${downloadFile.localFileName}.")
                }
            } else {
                val expectedSha256 = downloadFile.expectedSha256
                if (expectedSha256 != null && !manifest.hasVerifiedSha256(
                        downloadFile.localFileName,
                        targetFile,
                        expectedSha256
                    )
                ) {
                    if (!matchesSha256(targetFile, expectedSha256)) {
                        if (!targetFile.delete() && targetFile.exists()) {
                            throw IOException(
                                "SHA-256 verification failed for ${downloadFile.localFileName}, and the invalid model file could not be discarded."
                            )
                        }
                    } else {
                        manifest.record(
                            downloadFile.localFileName,
                            targetFile.length(),
                            expectedSha256,
                            targetFile.lastModified()
                        )
                    }
                }
                if (targetFile.exists()) {
                    onProgress(
                        ModelDownloadProgress(
                            fileName = downloadFile.localFileName,
                            bytesDownloaded = targetFile.length(),
                            totalBytes = targetFile.length()
                        )
                    )
                    return
                }
            }
        }

        val tempFile = File(targetFile.absolutePath + ".download")
        tempFile.parentFile?.mkdirs()

        val resumeFromBytes = tempFile.length().takeIf { it > 0L } ?: 0L
        val connection = openConnection(downloadFile.downloadUrl, startByte = resumeFromBytes)
        val cancellationHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                connection.disconnect()
            }
        }
        try {
            val responseCode = connection.responseCode
            if (responseCode == HTTP_RANGE_NOT_SATISFIABLE && resumeFromBytes > 0L) {
                if (isCompletePartialDownload(downloadFile.expectedBytes, resumeFromBytes)) {
                    finishDownload(descriptor, downloadFile, tempFile, targetFile)
                    onProgress(ModelDownloadProgress(downloadFile.localFileName, resumeFromBytes, resumeFromBytes))
                    return
                }
                connection.disconnect()
                if (!tempFile.delete()) {
                    throw IOException("Could not restart download of ${downloadFile.localFileName}.")
                }
                downloadFile(descriptor, downloadFile, onProgress)
                return
            }

            if (responseCode !in 200..299) {
                throw IOException("Download failed with HTTP $responseCode for ${descriptor.displayName}.")
            }

            val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL
            val responseBytes = connection.contentLengthLong.takeIf { it >= 0L }
            val rangeTotal = if (isPartial) {
                validateDownloadContentRange(
                    connection.getHeaderField("Content-Range"),
                    resumeFromBytes,
                    responseBytes,
                    downloadFile.expectedBytes
                )
            } else {
                null
            }
            val isResuming = resumeFromBytes > 0L && isPartial
            if (resumeFromBytes > 0L && !isResuming) {
                if (!tempFile.delete()) {
                    throw IOException("Could not restart download of ${downloadFile.localFileName}.")
                }
            }
            val digest = downloadFile.expectedSha256?.let { MessageDigest.getInstance("SHA-256") }
            if (digest != null && isResuming) {
                tempFile.inputStream().buffered().use { input ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }

            val startingBytes = if (isResuming) resumeFromBytes else 0L
            val totalBytes = when {
                isPartial -> rangeTotal
                else -> responseBytes?.takeIf { it > 0L }
            }

            onProgress(
                ModelDownloadProgress(
                    fileName = downloadFile.localFileName,
                    bytesDownloaded = startingBytes,
                    totalBytes = totalBytes
                )
            )

            connection.inputStream.use { rawInput ->
                BufferedInputStream(rawInput).use { input ->
                    FileOutputStream(tempFile, isResuming).use { rawOutput ->
                        BufferedOutputStream(rawOutput).use { output ->
                            val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                            var bytesCopied = startingBytes
                            var lastReportedBytes = startingBytes

                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) {
                                    break
                                }

                                digest?.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                                bytesCopied += read

                                if (bytesCopied - lastReportedBytes >= PROGRESS_STEP_BYTES) {
                                    onProgress(
                                        ModelDownloadProgress(
                                            fileName = downloadFile.localFileName,
                                            bytesDownloaded = bytesCopied,
                                            totalBytes = totalBytes
                                        )
                                    )
                                    lastReportedBytes = bytesCopied
                                }
                            }

                            output.flush()
                            rawOutput.fd.sync()
                            if (totalBytes != null && bytesCopied != totalBytes) {
                                throw IOException(
                                    "Downloaded ${bytesCopied} bytes for ${downloadFile.localFileName}, expected ${totalBytes} bytes."
                                )
                            }
                            val expectedBytes = downloadFile.expectedBytes
                            if (expectedBytes != null && bytesCopied != expectedBytes) {
                                throw IOException(
                                    "Downloaded ${bytesCopied} bytes for ${downloadFile.localFileName}, expected ${expectedBytes} bytes."
                                )
                            }
                            downloadFile.expectedSha256?.let { expected ->
                                if (!sha256DigestHex(checkNotNull(digest)).equals(expected, ignoreCase = true)) {
                                    if (!tempFile.delete() && tempFile.exists()) {
                                        throw IOException(
                                            "SHA-256 verification failed for ${downloadFile.localFileName}, and the invalid partial file could not be discarded."
                                        )
                                    }
                                    throw IOException(
                                        "SHA-256 verification failed for ${downloadFile.localFileName}; the partial file was discarded."
                                    )
                                }
                            }
                            onProgress(
                                ModelDownloadProgress(
                                    fileName = downloadFile.localFileName,
                                    bytesDownloaded = bytesCopied,
                                    totalBytes = totalBytes ?: bytesCopied
                                )
                            )
                        }
                    }
                }
            }

            finishDownload(
                descriptor,
                downloadFile,
                tempFile,
                targetFile,
                checksumVerified = downloadFile.expectedSha256 != null
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            coroutineContext.ensureActive()
            throw error
        } finally {
            cancellationHandle?.dispose()
            connection.disconnect()
        }
    }

    private fun finishDownload(
        descriptor: ModelDescriptor,
        downloadFile: ModelDownloadFile,
        tempFile: File,
        targetFile: File,
        checksumVerified: Boolean = false
    ) {
        downloadFile.expectedSha256?.takeUnless { checksumVerified }?.let { expected ->
            if (!matchesSha256(tempFile, expected)) {
                if (!tempFile.delete() && tempFile.exists()) {
                    throw IOException(
                        "SHA-256 verification failed for ${downloadFile.localFileName}, and the invalid partial file could not be discarded."
                    )
                }
                throw IOException(
                    "SHA-256 verification failed for ${downloadFile.localFileName}; the partial file was discarded."
                )
            }
        }
        if (targetFile.exists() && !targetFile.delete()) {
            throw IOException("Could not replace ${downloadFile.localFileName}.")
        }
        if (!tempFile.renameTo(targetFile)) {
            throw IOException("Failed to move downloaded file into place: ${targetFile.absolutePath}")
        }
        ModelDownloadManifest(modelFileResolver.getModelDirectory(descriptor)).record(
            downloadFile.localFileName,
            targetFile.length(),
            downloadFile.expectedSha256,
            targetFile.lastModified()
        )
    }

    private fun openConnection(
        url: String,
        redirectCount: Int = 0,
        startByte: Long = 0L
    ): HttpURLConnection {
        require(redirectCount <= MAX_REDIRECTS) {
            "Too many redirects while downloading model files."
        }

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "Oria/1.0")
            setRequestProperty("Accept-Encoding", "identity")
            if (startByte > 0L) {
                setRequestProperty("Range", "bytes=$startByte-")
            }
        }

        return when (connection.responseCode) {
            HttpURLConnection.HTTP_MOVED_PERM,
            HttpURLConnection.HTTP_MOVED_TEMP,
            HttpURLConnection.HTTP_SEE_OTHER,
            307,
            308 -> {
                val nextUrl = connection.getHeaderField("Location")
                    ?: throw IOException("Redirect response did not include a Location header.")
                connection.disconnect()
                openConnection(URL(URL(url), nextUrl).toString(), redirectCount + 1, startByte)
            }
            else -> connection
        }
    }

}

internal fun sha256File(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return sha256DigestHex(digest)
}

private fun sha256DigestHex(digest: MessageDigest): String =
    digest.digest().joinToString("") { "%02x".format(it) }

internal fun matchesSha256(file: File, expectedSha256: String): Boolean =
    sha256File(file).equals(expectedSha256, ignoreCase = true)

internal fun isCompletePartialDownload(expectedBytes: Long?, downloadedBytes: Long): Boolean =
    downloadedBytes > 0L && expectedBytes != null && downloadedBytes == expectedBytes

internal fun validateDownloadContentRange(
    header: String?,
    requestedStart: Long,
    contentLength: Long?,
    expectedBytes: Long?
): Long {
    val match = header?.let { Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(it.trim()) }
        ?: throw IOException("Invalid Content-Range in model download response.")
    val start = match.groupValues[1].toLongOrNull()
    val end = match.groupValues[2].toLongOrNull()
    val total = match.groupValues[3].toLongOrNull()
    if (start == null || end == null || total == null || requestedStart < 0 ||
        start != requestedStart || total <= 0 || end != total - 1 || start > end ||
        (contentLength != null && contentLength != total - start) ||
        (expectedBytes != null && total != expectedBytes)
    ) {
        throw IOException("Model download response does not match the requested range.")
    }
    return total
}
