package dz.llmrouter.agent

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File

class LocalWorkspace(context: Context) {
    val root: File = (context.getExternalFilesDir(null) ?: context.filesDir)
        .resolve("FazilAgent")
        .apply { mkdirs() }

    val importsDir: File = File(root, "imports").apply { mkdirs() }
    val snapshotsDir: File = File(root, ".snapshots").apply { mkdirs() }

    fun isReady(): Boolean = try {
        val test = File(root, ".ok")
        test.writeText("ok")
        val res = test.readText() == "ok"
        test.delete()
        res
    } catch (_: Exception) { false }

    fun countFiles(): Int = root.walkTopDown()
        .filter { it.isFile && !it.relativeTo(root).path.startsWith(".snapshots") }
        .count()

    fun mediaKind(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif" -> "image"
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v" -> "video"
            "mp3", "wav", "ogg", "m4a", "aac", "flac" -> "audio"
            "html", "htm", "css", "js", "json", "kt", "java", "py", "md", "txt", "xml", "csv", "svg" -> "text"
            else -> "file"
        }
    }

    fun mimeFor(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "html", "htm" -> "text/html"
            "js" -> "text/javascript"
            "json" -> "application/json"
            "css" -> "text/css"
            "txt", "md", "csv" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    fun inspectFile(file: File): String {
        if (!file.exists()) return "Fichier introuvable"
        val rel = try { file.relativeTo(root).path } catch (_: Exception) { file.name }
        val kind = mediaKind(file)
        val sb = StringBuilder()
        sb.appendLine("Fichier: $rel")
        sb.appendLine("Type: $kind (${mimeFor(file)})")
        sb.appendLine("Taille: ${file.length()} octets")
        if (kind == "image") {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            sb.appendLine("Dimensions: ${opts.outWidth} x ${opts.outHeight}")
        }
        return sb.toString().trim()
    }
}
