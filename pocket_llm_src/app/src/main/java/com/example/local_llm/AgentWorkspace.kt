package com.example.local_llm

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

internal class AgentWorkspace(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    fun list(): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val directory = legacyDirectory()
            return directory.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted()
                ?: if (directory.exists()) error("Cannot list the workspace.") else emptyList()
        }
        val names = mutableListOf<String>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
            arrayOf(RELATIVE_PATH, app.packageName),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) names.add(cursor.getString(0))
        } ?: error("Cannot list the workspace.")
        return names.sorted()
    }

    fun read(name: String): String {
        validateName(name)
        val bytes = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val file = legacyFile(name)
            require(file.isFile) { "File not found in the workspace." }
            file.inputStream().use { it.readBounded() }
        } else {
            val uri = findUri(name) ?: error("File not found in the workspace.")
            (resolver.openInputStream(uri) ?: error("Cannot open the workspace file."))
                .use { it.readBounded() }
        }
        return bytes.toString(Charsets.UTF_8)
    }

    fun create(name: String, content: String) {
        validateName(name)
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) { "Files must be at most $MAX_FILE_BYTES bytes." }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val directory = legacyDirectory()
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create the workspace." }
            val file = legacyFile(name)
            check(file.createNewFile()) { "A file with this name already exists." }
            try {
                file.outputStream().use { it.write(bytes) }
            } catch (error: Exception) {
                if (!file.delete()) error.addSuppressed(IllegalStateException("Cannot remove the incomplete file."))
                throw error
            }
            return
        }
        check(findUri(name) == null) { "A file with this name already exists." }
        val extension = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        val mimeType = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot create the workspace file.")
        try {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0) == name) {
                    "A file with this name already exists."
                }
            } ?: error("Cannot verify the workspace file name.")
            (resolver.openOutputStream(uri, "w") ?: error("Cannot write the workspace file."))
                .use { it.write(bytes) }
            check(resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) == 1) { "Cannot publish the workspace file." }
        } catch (error: Exception) {
            try {
                check(resolver.delete(uri, null, null) == 1) { "Cannot remove the incomplete file." }
            } catch (cleanup: Exception) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    private fun findUri(name: String): android.net.Uri? {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(RELATIVE_PATH, app.packageName, name),
            null
        )?.use { cursor ->
            return if (cursor.moveToFirst()) {
                ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0))
            } else null
        }
        error("Cannot search the workspace.")
    }

    private fun legacyDirectory(): File =
        File(requireNotNull(app.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)), "PocketLLM")

    private fun legacyFile(name: String): File {
        val directory = legacyDirectory().canonicalFile
        val file = File(directory, name)
        require(file.canonicalFile.parentFile == directory) { "Invalid workspace file." }
        return file
    }

    private fun java.io.InputStream.readBounded(): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_FILE_BYTES) { "The file exceeds $MAX_FILE_BYTES bytes." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        const val MAX_FILE_BYTES = 64 * 1024
        private const val RELATIVE_PATH = "Download/PocketLLM/"

        fun validateName(name: String) {
            require(name.length in 1..128 && name == name.trim() && !name.startsWith('.') &&
                name.none { it == '/' || it == '\\' || it.isISOControl() }) {
                "Use a file name without folders, slashes, control characters, or a leading dot."
            }
        }
    }
}

internal data class AgentFileApproval(val id: String, val name: String, val content: String)

internal object AgentFileApprovalGate {
    private val pendingRequest = MutableStateFlow<AgentFileApproval?>(null)
    private var active: Pair<String, CompletableDeferred<Boolean>>? = null
    val pending: StateFlow<AgentFileApproval?> = pendingRequest

    suspend fun request(name: String, content: String): Boolean {
        val (id, answer) = synchronized(this) {
            check(active == null) { "Another file is awaiting approval." }
            val requestId = java.util.UUID.randomUUID().toString()
            val deferred = CompletableDeferred<Boolean>()
            active = requestId to deferred
            pendingRequest.value = AgentFileApproval(requestId, name, content)
            requestId to deferred
        }
        return try {
            answer.await()
        } finally {
            synchronized(this) {
                if (active?.first == id) {
                    active = null
                    pendingRequest.value = null
                }
            }
        }
    }

    fun respond(id: String, approved: Boolean) {
        synchronized(this) {
            val request = active ?: return
            if (request.first == id && request.second.complete(approved)) pendingRequest.value = null
        }
    }
}
