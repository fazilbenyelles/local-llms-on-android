package com.example.local_llm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

internal data class AgentProject(val id: String, val name: String, val treeUri: Uri, val ownsGrant: Boolean)
internal data class AgentProjectEntry(val name: String, val isDirectory: Boolean, val documentId: String)

internal class AgentProjects(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val prefs = app.getSharedPreferences("pocket_agent_projects", Context.MODE_PRIVATE)

    fun load(): List<AgentProject> {
        val saved = JSONArray(prefs.getString("projects", "[]"))
        return (0 until saved.length()).map { index ->
            val item = saved.getJSONObject(index)
            AgentProject(
                item.getString("id"), item.getString("name"), Uri.parse(item.getString("uri")),
                item.optBoolean("ownsGrant", false)
            )
        }
    }

    fun add(uri: Uri): AgentProject {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank()) { "Invalid project folder." }
        val existing = load()
        require(existing.none { it.treeUri == uri }) { "This folder is already in your projects." }
        val rootId = DocumentsContract.getTreeDocumentId(uri)
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, rootId)
        val name = resolver.query(
            root, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            check(cursor.moveToFirst()) { "Cannot read the project folder." }
            cursor.getString(0)?.takeIf(String::isNotBlank) ?: error("The project folder has no name.")
        } ?: error("Cannot read the project folder.")

        val hadGrant = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val project = AgentProject(UUID.randomUUID().toString(), name, uri, !hadGrant)
            persist(existing + project)
            return project
        } catch (error: Exception) {
            if (!hadGrant) {
                try {
                    resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (cleanup: Exception) {
                    error.addSuppressed(cleanup)
                }
            }
            throw error
        }
    }

    fun remove(id: String) {
        val projects = load()
        val project = projects.firstOrNull { it.id == id } ?: error("Project not found.")
        if (project.ownsGrant && resolver.persistedUriPermissions.any { it.uri == project.treeUri && it.isReadPermission }) {
            resolver.releasePersistableUriPermission(project.treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        persist(projects.filterNot { it.id == id })
    }

    fun list(projectId: String, path: String): List<AgentProjectEntry> {
        val project = project(projectId)
        val segments = projectPathSegments(path)
        val directory = resolve(project, segments, requireDirectory = true)
        return children(project, directory)
    }

    fun read(projectId: String, path: String): String {
        val project = project(projectId)
        val segments = projectPathSegments(path)
        require(segments.isNotEmpty()) { "Choose a project file." }
        val documentId = resolve(project, segments, requireDirectory = false)
        val uri = DocumentsContract.buildDocumentUriUsingTree(project.treeUri, documentId)
        val bytes = (resolver.openInputStream(uri) ?: error("Cannot open the project file.")).use { input ->
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(result.size() + count <= MAX_FILE_BYTES) { "The project file exceeds 64 KiB." }
                result.write(buffer, 0, count)
            }
            result.toByteArray()
        }
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun project(id: String): AgentProject =
        load().firstOrNull { it.id == id } ?: error("Project not found.")

    private fun resolve(project: AgentProject, segments: List<String>, requireDirectory: Boolean): String {
        var id = DocumentsContract.getTreeDocumentId(project.treeUri)
        segments.forEachIndexed { index, segment ->
            val matches = children(project, id).filter { it.name == segment }
            require(matches.size == 1) { "Project path is missing or ambiguous." }
            val entry = matches.single()
            val needsDirectory = index < segments.lastIndex || requireDirectory
            require(entry.isDirectory == needsDirectory) {
                if (needsDirectory) "Expected a project folder." else "Expected a project file."
            }
            id = entry.documentId
        }
        return id
    }

    private fun children(project: AgentProject, documentId: String): List<AgentProjectEntry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(project.treeUri, documentId)
        val entries = mutableListOf<AgentProjectEntry>()
        resolver.query(
            uri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                check(entries.size < MAX_DIRECTORY_ENTRIES) { "The project folder has too many entries." }
                val id = cursor.getString(0) ?: error("A project entry has no document ID.")
                val name = cursor.getString(1) ?: error("A project entry has no name.")
                entries += AgentProjectEntry(name, cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, id)
            }
        } ?: error("Cannot list the project folder.")
        return entries.sortedWith(compareBy<AgentProjectEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun persist(projects: List<AgentProject>) {
        val array = JSONArray()
        projects.forEach { project ->
            array.put(
                JSONObject().put("id", project.id).put("name", project.name)
                    .put("uri", project.treeUri.toString()).put("ownsGrant", project.ownsGrant)
            )
        }
        check(prefs.edit().putString("projects", array.toString()).commit()) { "Cannot save the project list." }
    }

    companion object {
        private const val MAX_FILE_BYTES = 64 * 1024
        private const val MAX_DIRECTORY_ENTRIES = 500
    }
}

internal fun projectPathSegments(path: String): List<String> {
    require(path.length <= 2048) { "Project path is too long." }
    if (path.isEmpty()) return emptyList()
    val segments = path.split('/')
    require(segments.size <= 32 && segments.all { segment ->
        segment.isNotEmpty() && segment != "." && segment != ".." &&
            segment.length <= 255 && segment.none { it == '\\' || it.isISOControl() }
    }) { "Invalid project path." }
    return segments
}
