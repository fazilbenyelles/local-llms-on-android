package dz.llmrouter

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

object FileImportUtil {
    fun copyUriToImports(context: Context, uri: Uri, destDir: File): String? {
        return try {
            var name = "import_${System.currentTimeMillis()}"
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = cursor.getString(idx)
                        if (!n.isNullOrBlank()) name = n
                    }
                }
            }
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            var dest = File(destDir, safe)
            var i = 1
            while (dest.exists()) {
                val base = safe.substringBeforeLast('.')
                val ext = safe.substringAfterLast('.', "")
                dest = File(destDir, if (ext.isBlank()) "${base}_$i" else "${base}_$i.$ext")
                i++
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            dest.name
        } catch (_: Exception) {
            null
        }
    }
}
