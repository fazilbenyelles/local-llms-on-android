package dz.llmrouter.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.local_llm.AttachmentDescriptor
import com.example.local_llm.AttachmentKind
import com.example.local_llm.AttachmentProcessingRoute
import com.example.local_llm.AttachmentStatus
import com.example.local_llm.OcrInput
import com.example.local_llm.WhisperAttachmentTranscriber
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dz.llmrouter.net.LocalServerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ToolExecutor(
    private val context: Context,
    private val workspaceManager: LocalWorkspace,
    private val jsRunner: InternalJsRunner,
    private val toolLib: ToolLibrary
) {
    val workspace: File = workspaceManager.root
    private val snapshotsDir: File = workspaceManager.snapshotsDir
    private val importsDir: File = workspaceManager.importsDir

    private val skillManager: SkillManager by lazy { SkillManager(context, workspaceManager) }
    private val githubTools: GitHubTools by lazy { GitHubTools(ProjectConfig(context)) }
    private val projectConfig: ProjectConfig by lazy { ProjectConfig(context) }
    private val localClient: LocalServerClient by lazy { LocalServerClient(projectConfig) }

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun trunc(s: String, max: Int): String =
        if (s.length <= max) s else s.take(max) + "\n… (tronqué: ${s.length - max} car.)"

    private fun normalizePathArg(raw: String): String {
        var p = raw.trim().trim('"', '\'')
        if (p.startsWith(workspace.absolutePath)) p = p.removePrefix(workspace.absolutePath)
        p = p.removePrefix("/storage/emulated/0/Android/data/dz.llmrouter/files/FazilAgent")
        p = p.removePrefix("/sdcard/FazilAgent")
        p = p.removePrefix("FazilAgent/")
        p = p.removePrefix("/")
        return p
    }

    private fun resolve(path: String): File {
        val clean = normalizePathArg(path)
        if (clean.contains("..")) throw IllegalArgumentException("Chemin interdit: $path")
        val target = File(workspace, clean)
        val wsPath = workspace.canonicalPath
        if (!target.canonicalPath.startsWith(wsPath)) throw IllegalArgumentException("Hors workspace: $path")
        return target
    }

    suspend fun execute(tool: String, args: JSONObject): String = try {
        when (tool) {
            "engine_status" -> engineStatus()
            "list_tools" -> listTools()
            "local_status" -> withContext(Dispatchers.IO) {
                localClient.ping().fold(
                    { "Serveur local OK : $it" },
                    { "Serveur local indisponible : ${it.message}" }
                )
            }
            "local_ocr" -> localOcr(args.optString("path"))
            "local_pdf_read" -> localPdfRead(args.optString("path"))
            "local_stt" -> localStt(args.optString("path"))
            "local_translate" -> withContext(Dispatchers.IO) {
                val text = args.optString("text")
                val from = args.optString("from", "auto")
                val to = args.optString("to", "fr")
                localClient.complete("Traduis le texte de $from vers $to. Réponds uniquement avec la traduction.\n\n$text")
                    .getOrElse { "ERREUR: ${it.message}" }
            }
            "local_image_gen" -> openLocalImageGenerator(args.optString("prompt"))

            // Skills
            "list_skills" -> {
                val skills = skillManager.listSkills()
                "Skills (${skills.size}):\n" + skills.joinToString("\n") { "- ${it.id} [${it.category}] : ${it.title} — ${it.description}" }
            }
            "read_skill" -> {
                val id = args.optString("id")
                val s = skillManager.getSkill(id)
                if (s == null) "ERREUR: skill introuvable: $id"
                else "# ${s.title} (${s.category})\n${s.description}\n\n${s.content}"
            }
            "write_skill" -> skillManager.addOrUpdateCustomSkill(
                id = args.optString("id"),
                title = args.optString("title"),
                category = args.optString("category", "Personnalisé"),
                description = args.optString("description"),
                content = args.optString("content")
            )

            // GitHub
            "github_list_repos" -> githubTools.listUserRepos()
            "github_repo_tree" -> githubTools.repoTree(args.optString("owner"), args.optString("repo"), args.optString("branch", "main"))
            "github_read_file" -> githubTools.readFile(args.optString("owner"), args.optString("repo"), args.optString("path"), args.optString("branch", "main"))
            "github_push_file" -> githubTools.pushFile(
                args.optString("owner"), args.optString("repo"), args.optString("path"),
                args.optString("content"), args.optString("message"), args.optString("branch", "main")
            )

            // Fichiers
            "write_file" -> writeFile(args.optString("path"), args.optString("content"), args.optBoolean("append", false))
            "edit_file" -> editFile(args.optString("path"), args.optString("find"), args.optString("replace"), args.optInt("count", 1))
            "read_file" -> readFile(args.optString("path"), args.optInt("offset", 0), args.optInt("limit", 200))
            "list_files" -> listFiles(args.optString("path", ""))
            "delete_file" -> deleteFile(args.optString("path"))
            "rename_file" -> renameFile(args.optString("from"), args.optString("to"))
            "copy_file" -> copyFile(args.optString("from"), args.optString("to"))
            "inspect_media" -> inspectMedia(args.optString("path", "imports"))
            "grep_workspace" -> grepWorkspace(args.optString("pattern"), args.optString("path", ""), args.optBoolean("caseSensitive", false))
            "snapshot_create" -> snapshotCreate(args.optString("name", ""))
            "snapshot_restore" -> snapshotRestore(args.optString("name", "latest"))
            "snapshot_list" -> snapshotList()
            "export_zip" -> exportZip(args.optString("path", ""))

            // Web
            "web_fetch" -> webFetch(args.optString("url"))
            "web_search" -> webSearch(args.optString("query"))
            "wikipedia_search" -> wikiSearch(args.optString("query"), args.optString("lang", "fr"))
            "weather" -> weatherTool(args.optString("city", ""), args.optDouble("lat", 0.0), args.optDouble("lon", 0.0))
            "currency" -> currencyTool(args.optString("from", "EUR"), args.optString("to", "DZD"), args.optDouble("amount", 1.0))
            "http_request" -> httpRequestTool(args)

            // Utils
            "calc" -> calcTool(args.optString("expr"))
            "now" -> SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.getDefault()).format(Date())
            "uuid" -> java.util.UUID.randomUUID().toString()
            "regex_test" -> regexTest(args.optString("pattern"), args.optString("text"))
            "base64" -> base64Tool(args.optString("mode", "encode"), args.optString("text"))
            "json_format" -> jsonFormat(args.optString("text"))

            // Tests
            "run_shell" -> runShell(args.optString("command"))
            "run_verify" -> runVerify(args)
            "kill_server" -> "Aucun serveur externe nécessaire."
            "spawn_agents" -> "ERREUR: spawn_agents est géré par l'agent principal, pas par ToolExecutor."

            else -> {
                val custom = toolLib.findCustom(tool)
                if (custom != null) callCustomHttpTool(custom, args)
                else "Outil inconnu: $tool"
            }
        }
    } catch (e: Exception) {
        "ERREUR outil $tool: ${e.message ?: "inconnue"}"
    }

    private suspend fun localOcr(path: String): String = withContext(Dispatchers.IO) {
        val file = resolve(path)
        require(file.isFile && file.length() in 1..12_000_000L) { "Image introuvable ou trop volumineuse." }
        val input = OcrInput(context.applicationContext)
        try {
            trunc(input.recognizeImageUriText(Uri.fromFile(file)), 4000)
        } finally {
            input.close()
        }
    }

    private suspend fun localPdfRead(path: String): String = withContext(Dispatchers.IO) {
        val file = resolve(path)
        require(file.isFile && file.length() in 1..30_000_000L) { "PDF introuvable ou trop volumineux." }
        PDFBoxResourceLoader.init(context.applicationContext)
        val text = PDDocument.load(file).use { document ->
            require(!document.isEncrypted && document.numberOfPages in 1..80) {
                "PDF chiffré ou dépassant 80 pages."
            }
            PDFTextStripper().apply { sortByPosition = true }.getText(document)
        }
        trunc(text, 4000)
    }

    private suspend fun localStt(path: String): String = withContext(Dispatchers.IO) {
        val file = resolve(path)
        require(file.isFile && file.length() in 1..100_000_000L) { "Fichier audio introuvable ou trop volumineux." }
        val descriptor = AttachmentDescriptor(
            sessionId = "agent-studio-local",
            displayName = file.name,
            mimeType = when (file.extension.lowercase()) {
                "wav" -> "audio/wav"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                else -> "audio/*"
            },
            kind = AttachmentKind.AUDIO,
            status = AttachmentStatus.READY,
            processingRoute = AttachmentProcessingRoute.SHERPA_WHISPER,
            sourcePath = file.absolutePath,
            sizeBytes = file.length()
        )
        trunc(WhisperAttachmentTranscriber(context.applicationContext).transcribe(descriptor)
            .joinToString("\n") { it.text }, 4000)
    }

    private fun openLocalImageGenerator(prompt: String): String {
        require(prompt.isNotBlank() && prompt.length <= 2000) { "Saisissez une description d'image de 1 à 2000 caractères." }
        val intent = Intent(context, com.example.local_llm.PocketChatActivity::class.java).apply {
            action = ACTION_OPEN_LOCAL_IMAGE_GENERATOR
            putExtra(EXTRA_LOCAL_IMAGE_PROMPT, prompt)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
        return "Générateur d'image local ouvert. Le prompt est prérempli dans la zone de saisie de Pocket LLM ; confirme la génération dans son interface."
    }

    private companion object {
        const val ACTION_OPEN_LOCAL_IMAGE_GENERATOR = "dz.llmrouter.OPEN_LOCAL_IMAGE_GENERATOR"
        const val EXTRA_LOCAL_IMAGE_PROMPT = "dz.llmrouter.EXTRA_LOCAL_IMAGE_PROMPT"
    }

    private fun engineStatus(): String {
        return "Moteur interne prêt ✅\nWorkspace: ${workspace.absolutePath}\nFichiers: ${workspaceManager.countFiles()}\nOutils activés: ${toolLib.enabledToolIds().size}/${toolLib.allTools().size}\nSkills: ${skillManager.listSkills().size}\nVision: images + frames vidéo"
    }

    private fun listTools(): String {
        val enabled = toolLib.allTools().filter { it.enabled }
        return "Outils activés (${enabled.size}):\n" + enabled.joinToString("\n") { "- ${it.id} (${it.category}) : ${it.description}" }
    }

    private fun writeFile(path: String, content: String, append: Boolean): String {
        if (path.isBlank()) return "ERREUR: chemin vide"
        if (content.length > 500_000) return "ERREUR: fichier trop volumineux"
        val f = resolve(path)
        f.parentFile?.mkdirs()
        if (append) f.appendText(content, Charsets.UTF_8) else f.writeText(content, Charsets.UTF_8)
        return (if (append) "Ajouté: " else "Écrit: ") + f.relativeTo(workspace).path + " (${content.length} car.)"
    }

    private fun editFile(path: String, find: String, replace: String, count: Int): String {
        if (path.isBlank() || find.isEmpty()) return "ERREUR: path ou find vide"
        val f = resolve(path)
        if (!f.exists()) return "ERREUR: fichier introuvable: $path"
        val original = f.readText(Charsets.UTF_8)
        if (!original.contains(find)) return "ERREUR: motif introuvable dans $path"
        val newText = if (count <= 0) original.replace(find, replace) else replaceFirstN(original, find, replace, count)
        f.writeText(newText, Charsets.UTF_8)
        return "Remplacé dans ${f.relativeTo(workspace).path}"
    }

    private fun replaceFirstN(text: String, find: String, replace: String, n: Int): String {
        var result = text
        var remaining = n
        var idx = result.indexOf(find)
        while (idx >= 0 && remaining > 0) {
            result = result.substring(0, idx) + replace + result.substring(idx + find.length)
            idx = result.indexOf(find, idx + replace.length)
            remaining--
        }
        return result
    }

    private fun readFile(path: String, offset: Int, limit: Int): String {
        if (path.isBlank()) return "ERREUR: chemin vide"
        val f = resolve(path)
        if (!f.exists()) return "ERREUR: fichier introuvable: $path"
        val lines = f.readLines(Charsets.UTF_8)
        val total = lines.size
        if (total == 0) return "(fichier vide)"
        val start = offset.coerceIn(0, maxOf(0, total - 1))
        val end = minOf(total, start + limit.coerceIn(1, 400))
        val body = lines.subList(start, end).mapIndexed { i, l -> "${start + i + 1}: $l" }.joinToString("\n")
        return "Lignes ${start + 1}-$end sur $total\n" + trunc(body, 6000)
    }

    private fun listFiles(path: String): String {
        val dir = if (path.isBlank()) workspace else resolve(path)
        if (!dir.exists()) return "ERREUR: dossier introuvable: $path"
        val items = dir.listFiles()?.sortedBy { it.name }?.take(300)?.joinToString("\n") { f ->
            val rel = f.relativeTo(workspace).path
            if (f.isDirectory) "[DIR]  $rel/" else "[FILE] $rel (${f.length()} o)"
        } ?: "(vide)"
        return trunc(items.ifBlank { "(vide)" }, 4000)
    }

    private fun deleteFile(path: String): String {
        if (path.isBlank()) return "ERREUR: chemin vide"
        val f = resolve(path)
        if (f == workspace) return "ERREUR: impossible de supprimer la racine"
        if (!f.exists()) return "ERREUR: introuvable: $path"
        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
        return if (ok) "Supprimé: $path" else "Échec suppression: $path"
    }

    private fun renameFile(from: String, to: String): String {
        val src = resolve(from)
        val dst = resolve(to)
        if (!src.exists()) return "ERREUR: source introuvable: $from"
        dst.parentFile?.mkdirs()
        return if (src.renameTo(dst)) "Renommé: $from -> $to" else "ERREUR renommage"
    }

    private fun copyFile(from: String, to: String): String {
        val src = resolve(from)
        val dst = resolve(to)
        if (!src.exists()) return "ERREUR: source introuvable: $from"
        dst.parentFile?.mkdirs()
        return try {
            src.copyTo(dst, overwrite = true)
            "Copié: $from -> $to"
        } catch (e: Exception) {
            "ERREUR copie: ${e.message}"
        }
    }

    private fun inspectMedia(path: String): String {
        val target = if (path.isBlank()) importsDir else resolve(path)
        if (!target.exists()) return "ERREUR: introuvable $path"
        val sb = StringBuilder()
        if (target.isDirectory) {
            val files = target.listFiles()?.filter { it.isFile }?.take(30) ?: emptyList()
            if (files.isEmpty()) return "(dossier vide)"
            files.forEach { f -> sb.appendLine(workspaceManager.inspectFile(f)); sb.appendLine() }
        } else sb.appendLine(workspaceManager.inspectFile(target))
        return trunc(sb.toString(), 4000)
    }

    private fun grepWorkspace(pattern: String, path: String, caseSensitive: Boolean): String {
        if (pattern.isBlank()) return "ERREUR: motif vide"
        val root = if (path.isBlank()) workspace else resolve(path)
        if (!root.exists()) return "ERREUR: dossier introuvable"
        val regex = try { Regex(pattern, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)) } catch (e: Exception) { return "ERREUR regex: ${e.message}" }
        val results = mutableListOf<String>(); var filesScanned = 0
        root.walkTopDown().maxDepth(8).forEach { f ->
            if (results.size < 80 && f.isFile && !f.name.startsWith(".") && f.length() < 512_000) {
                val rel = f.relativeTo(workspace).path
                if (!rel.startsWith(".snapshots") && !f.name.endsWith(".zip")) {
                    try {
                        filesScanned++
                        f.useLines { lines -> lines.forEachIndexed { idx, line ->
                            if (results.size < 80 && regex.containsMatchIn(line)) results.add("$rel:${idx + 1}: ${line.take(180)}")
                        } }
                    } catch (_: Exception) {}
                }
            }
        }
        return if (results.isEmpty()) "Aucun résultat ($filesScanned fichiers)" else "Résultats:\n" + results.joinToString("\n")
    }

    private fun snapshotCreate(name: String): String {
        snapshotsDir.mkdirs()
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = name.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").take(30).ifBlank { "snap" }
        val dest = File(snapshotsDir, "${ts}_${safeName}")
        copyFiltered(workspace, dest) { rel -> !rel.startsWith(".snapshots") && !rel.startsWith("imports/") }
        return "Snapshot créé: ${dest.name}"
    }

    private fun copyFiltered(src: File, dest: File, filterRel: (String) -> Boolean) {
        dest.mkdirs()
        src.listFiles()?.forEach { f ->
            val rel = f.relativeTo(workspace).path
            if (filterRel(rel)) {
                val target = File(dest, f.name)
                if (f.isDirectory) copyFiltered(f, target, filterRel) else f.copyTo(target, overwrite = true)
            }
        }
    }

    private fun snapshotRestore(name: String): String {
        val snap: File = (
            if (name.isBlank() || name == "latest") {
                snapshotsDir.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
            } else {
                snapshotsDir.listFiles()?.firstOrNull { it.isDirectory && it.name.contains(name) }
            }
        ) ?: return "ERREUR: snapshot introuvable"

        workspace.listFiles()?.forEach { f ->
            val rel = f.relativeTo(workspace).path
            if (!rel.startsWith(".snapshots")) {
                if (f.isDirectory) f.deleteRecursively() else f.delete()
            }
        }
        copyRaw(snap, workspace)
        return "Restauré depuis ${snap.name}"
    }

    private fun copyRaw(src: File, dest: File) {
        dest.mkdirs()
        src.listFiles()?.forEach { f ->
            val target = File(dest, f.name)
            if (f.isDirectory) copyRaw(f, target) else f.copyTo(target, overwrite = true)
        }
    }

    private fun snapshotList(): String {
        val items = snapshotsDir.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name }?.map { it.name } ?: emptyList()
        return if (items.isEmpty()) "Aucun snapshot" else "Snapshots:\n" + items.joinToString("\n")
    }

    private fun exportZip(path: String): String {
        val target = if (path.isBlank()) workspace else resolve(path)
        if (!target.exists()) return "ERREUR: introuvable $path"
        val baseName = if (target == workspace) "workspace" else target.nameWithoutExtension.ifBlank { target.name }
        val zipFile = File(workspace, "${baseName}_${System.currentTimeMillis() / 1000}.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            target.walkTopDown().forEach { f ->
                if (f.isFile && f != zipFile) {
                    val rel = f.relativeTo(target).path
                    if (!rel.startsWith(".snapshots") && !f.name.endsWith(".zip")) {
                        zos.putNextEntry(ZipEntry(rel))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
        return "ZIP créé: ${zipFile.absolutePath} (${zipFile.length()} o)"
    }

    // ============ WEB TOOLS ============

    private fun httpGetText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "FazilBn/1.0 (Android)").get().build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return "HTTP ${resp.code}"
                resp.body?.string() ?: ""
            }
        } catch (e: Exception) { "ERREUR réseau: ${e.message}" }
    }

    private fun webFetch(url: String): String {
        if (url.isBlank()) return "ERREUR: url vide"
        val body = httpGetText(url)
        if (body.startsWith("HTTP ") || body.startsWith("ERREUR ")) return body
        val text = body.replace(Regex("<script[\\s\\S]*?</script>"), " ")
            .replace(Regex("<style[\\s\\S]*?</style>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ").trim()
        return trunc(text, 6000)
    }

    private fun webSearch(query: String): String {
        if (query.isBlank()) return "ERREUR: query vide"
        val url = "https://api.duckduckgo.com/?q=${java.net.URLEncoder.encode(query, "UTF-8")}&format=json&no_html=1&skip_disambig=1"
        val body = httpGetText(url)
        if (body.startsWith("HTTP ") || body.startsWith("ERREUR ")) return body
        return try {
            val json = JSONObject(body)
            val sb = StringBuilder()
            val abstract = json.optString("AbstractText", "")
            if (abstract.isNotBlank()) sb.appendLine("Résumé: $abstract")
            if (json.has("AbstractURL")) sb.appendLine("Source: ${json.optString("AbstractURL")}")
            val related = json.optJSONArray("RelatedTopics")
            if (related != null) {
                for (i in 0 until minOf(related.length(), 8)) {
                    val item = related.optJSONObject(i) ?: continue
                    val text = item.optString("Text", "")
                    val url2 = item.optString("FirstURL", "")
                    if (text.isNotBlank()) sb.appendLine("• $text${if (url2.isNotBlank()) " ($url2)" else ""}")
                }
            }
            sb.toString().ifBlank { "Aucun résultat pour: $query" }
        } catch (e: Exception) { "ERREUR parsing: ${e.message}\n$body" }
    }

    private fun wikiSearch(query: String, lang: String): String {
        if (query.isBlank()) return "ERREUR: query vide"
        val l = lang.ifBlank { "fr" }.lowercase()
        val url = "https://$l.wikipedia.org/api/rest_v1/page/summary/${java.net.URLEncoder.encode(query, "UTF-8")}"
        val body = httpGetText(url)
        if (body.startsWith("HTTP ") || body.startsWith("ERREUR ")) return body
        return try {
            val json = JSONObject(body)
            val extract = json.optString("extract", "")
            val title = json.optString("title", query)
            val link = json.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page", "") ?: ""
            "Wikipédia — $title\n\n$extract\n\n$link".trim()
        } catch (e: Exception) { "ERREUR: ${e.message}" }
    }

    private fun weatherTool(city: String, lat: Double, lon: Double): String {
        var latitude = lat
        var longitude = lon
        var displayName = if (city.isNotBlank()) city else "($lat,$lon)"
        if (latitude == 0.0 && longitude == 0.0) {
            if (city.isBlank()) return "ERREUR: fournir city ou lat/lon"
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(city, "UTF-8")}&count=1&language=fr"
            val geoBody = httpGetText(geoUrl)
            if (geoBody.startsWith("HTTP ") || geoBody.startsWith("ERREUR ")) return geoBody
            try {
                val arr = JSONObject(geoBody).optJSONArray("results")
                if (arr == null || arr.length() == 0) return "Ville introuvable: $city"
                val r = arr.getJSONObject(0)
                latitude = r.optDouble("latitude", 0.0)
                longitude = r.optDouble("longitude", 0.0)
                displayName = r.optString("name", city) + ", " + r.optString("country", "")
            } catch (e: Exception) { return "ERREUR geocoding: ${e.message}" }
        }
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,weather_code,wind_speed_10m,relative_humidity_2m"
        val body = httpGetText(url)
        if (body.startsWith("HTTP ") || body.startsWith("ERREUR ")) return body
        return try {
            val current = JSONObject(body).getJSONObject("current")
            val t = current.optDouble("temperature_2m", 0.0)
            val w = current.optInt("weather_code", 0)
            val wind = current.optDouble("wind_speed_10m", 0.0)
            val hum = current.optInt("relative_humidity_2m", 0)
            "Météo — $displayName\nTempérature: ${"%.1f".format(t)} °C\nCode: $w (${weatherCodeLabel(w)})\nVent: ${"%.1f".format(wind)} km/h\nHumidité: $hum %"
        } catch (e: Exception) { "ERREUR: ${e.message}" }
    }

    private fun weatherCodeLabel(code: Int): String = when (code) {
        0 -> "Ciel dégagé"; 1, 2, 3 -> "Partiellement nuageux"
        45, 48 -> "Brouillard"; 51, 53, 55 -> "Bruine"; 61, 63, 65 -> "Pluie"
        71, 73, 75 -> "Neige"; 80, 81, 82 -> "Averses"; 95, 96, 99 -> "Orage"
        else -> "Inconnu"
    }

    private fun currencyTool(from: String, to: String, amount: Double): String {
        val f = from.uppercase(); val t = to.uppercase()
        if (f == t) return "$amount $f = $amount $f"
        val url = "https://api.frankfurter.app/latest?from=$f&to=$t&amount=$amount"
        val body = httpGetText(url)
        if (body.startsWith("HTTP ") || body.startsWith("ERREUR ")) return body
        return try {
            val json = JSONObject(body)
            val result = json.optJSONObject("rates")?.optDouble(t, 0.0) ?: 0.0
            "%.2f %s = %.2f %s (taux: 1 %s = %.4f %s)".format(amount, f, result, t, f, result / amount, t)
        } catch (e: Exception) { "ERREUR: ${e.message}" }
    }

    private fun httpRequestTool(args: JSONObject): String {
        val url = args.optString("url")
        if (url.isBlank()) return "ERREUR: url vide"
        val method = args.optString("method", "GET").uppercase()
        val headers = args.optJSONObject("headers")
        val bodyStr = args.optString("body", "")
        val builder = Request.Builder().url(url)
        if (headers != null) { val k = headers.keys(); while (k.hasNext()) { val key = k.next(); builder.addHeader(key, headers.optString(key)) } }
        when (method) {
            "POST" -> builder.post(bodyStr.toRequestBody("application/json".toMediaType()))
            "PUT" -> builder.put(bodyStr.toRequestBody("application/json".toMediaType()))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        return try {
            http.newCall(builder.build()).execute().use { resp ->
                val txt = resp.body?.string() ?: ""
                "[${resp.code}] ${trunc(txt, 4000)}"
            }
        } catch (e: Exception) { "ERREUR: ${e.message}" }
    }

    // ============ UTILS TOOLS ============

    private fun calcTool(expr: String): String {
        if (expr.isBlank()) return "ERREUR: expr vide"
        return try {
            val v = CalcParser(expr).parse()
            "= $v"
        } catch (e: Exception) { "ERREUR calc: ${e.message}" }
    }

    private class CalcParser(private val s: String) {
        private var i = 0
        fun parse(): Double { val v = expr(); skipWs(); if (i != s.length) throw IllegalArgumentException("Caractère inattendu à $i"); return v }
        private fun expr(): Double {
            var v = term()
            while (true) {
                skipWs()
                if (i >= s.length) break
                val c = s[i]
                if (c == '+') { i++; v += term() }
                else if (c == '-') { i++; v -= term() }
                else break
            }
            return v
        }
        private fun term(): Double {
            var v = factor()
            while (true) {
                skipWs()
                if (i >= s.length) break
                val c = s[i]
                if (c == '*') { i++; v *= factor() }
                else if (c == '/') { i++; val d = factor(); if (d == 0.0) throw ArithmeticException("Division par 0"); v /= d }
                else if (c == '%') { i++; v %= factor() }
                else break
            }
            return v
        }
        private fun factor(): Double {
            skipWs()
            if (i >= s.length) throw IllegalArgumentException("Fin inattendue")
            val c = s[i]
            if (c == '-') { i++; return -factor() }
            if (c == '+') { i++; return factor() }
            if (c == '(') { i++; val v = expr(); skipWs(); if (i >= s.length || s[i] != ')') throw IllegalArgumentException(") manquant"); i++; return v }
            return number()
        }
        private fun number(): Double {
            skipWs(); val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (i == start) throw IllegalArgumentException("Nombre attendu à $i")
            return s.substring(start, i).toDouble()
        }
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
    }

    private fun regexTest(pattern: String, text: String): String {
        if (pattern.isBlank()) return "ERREUR: pattern vide"
        return try {
            val r = Regex(pattern)
            val matches = r.findAll(text).take(30).toList()
            if (matches.isEmpty()) "Aucune correspondance"
            else "Trouvé ${matches.size}:\n" + matches.joinToString("\n") { "• ${it.value} (pos ${it.range.first})" }
        } catch (e: Exception) { "ERREUR regex: ${e.message}" }
    }

    private fun base64Tool(mode: String, text: String): String {
        return try {
            when (mode.lowercase()) {
                "decode" -> String(android.util.Base64.decode(text, android.util.Base64.DEFAULT), Charsets.UTF_8)
                else -> android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
            }
        } catch (e: Exception) { "ERREUR base64: ${e.message}" }
    }

    private fun jsonFormat(text: String): String {
        if (text.isBlank()) return "ERREUR: text vide"
        return try {
            val t = text.trim()
            if (t.startsWith("[")) org.json.JSONArray(t).toString(2)
            else JSONObject(t).toString(2)
        } catch (e: Exception) { "JSON_KO: ${e.message}" }
    }

    // ============ CUSTOM HTTP TOOL ============

    private fun callCustomHttpTool(spec: ToolSpec, args: JSONObject): String {
        if (spec.httpUrl.isBlank()) return "ERREUR: custom tool ${spec.id} sans URL"
        val builder = Request.Builder().url(spec.httpUrl)
        spec.httpHeaders.forEach { (k, v) -> builder.addHeader(k, v) }
        val method = spec.httpMethod.uppercase().ifBlank { "POST" }
        when (method) {
            "GET" -> {
                val q = args.keys().asSequence().joinToString("&") { k -> "$k=${java.net.URLEncoder.encode(args.optString(k), "UTF-8")}" }
                val finalUrl = if (q.isBlank()) spec.httpUrl else if (spec.httpUrl.contains("?")) "${spec.httpUrl}&$q" else "${spec.httpUrl}?$q"
                val b2 = Request.Builder().url(finalUrl); spec.httpHeaders.forEach { (k, v) -> b2.addHeader(k, v) }; b2.get()
                val resp = http.newCall(b2.build()).execute()
                return "[${resp.code}] ${trunc(resp.body?.string() ?: "", 4000)}"
            }
            "DELETE" -> builder.delete()
            "PUT" -> builder.put(args.toString().toRequestBody("application/json".toMediaType()))
            else -> builder.post(args.toString().toRequestBody("application/json".toMediaType()))
        }
        return try {
            http.newCall(builder.build()).execute().use { resp ->
                val txt = resp.body?.string() ?: ""
                "[${resp.code}] ${trunc(txt, 4000)}"
            }
        } catch (e: Exception) { "ERREUR custom HTTP: ${e.message}" }
    }

    // ============ SHELL / VERIFY ============

    private fun runShell(command: String): String {
        val normalized = command.replace(Regex("/storage/emulated/0/Android/data/dz\\.llmrouter/files/FazilAgent/?|/sdcard/FazilAgent/?"), "").trim()
        val parts = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return "ERREUR: commande vide"
        return when (parts[0]) {
            "pwd" -> workspace.absolutePath
            "ls", "dir" -> listFiles(normalizePathArg(parts.drop(1).firstOrNull { !it.startsWith("-") } ?: ""))
            "cat" -> readFile(normalizePathArg(parts.drop(1).firstOrNull { !it.startsWith("-") } ?: return "ERREUR: cat <fichier>"), 0, 400)
            "head" -> {
                val f = resolve(normalizePathArg(parts.drop(1).firstOrNull { !it.startsWith("-") } ?: return "ERREUR: head <fichier>"))
                if (!f.exists()) "ERREUR: introuvable" else f.readLines().take(30).joinToString("\n")
            }
            "tail" -> {
                val f = resolve(normalizePathArg(parts.drop(1).firstOrNull { !it.startsWith("-") } ?: return "ERREUR: tail <fichier>"))
                if (!f.exists()) "ERREUR: introuvable" else f.readLines().takeLast(30).joinToString("\n")
            }
            "mkdir" -> { val t = parts.drop(1).firstOrNull { !it.startsWith("-") } ?: return "ERREUR: mkdir <dossier>"; resolve(normalizePathArg(t)).mkdirs(); "Dossier créé: $t" }
            "rm" -> deleteFile(normalizePathArg(parts.drop(1).lastOrNull { !it.startsWith("-") } ?: return "ERREUR: rm <fichier>"))
            "echo" -> parts.drop(1).joinToString(" ")
            "wc" -> { val f = resolve(normalizePathArg(parts.drop(1).firstOrNull { !it.startsWith("-") } ?: return "ERREUR: wc <fichier>")); if (!f.exists()) "ERREUR: introuvable" else "${f.readLines().size} lignes, ${f.length()} octets" }
            "tree" -> { val sb = StringBuilder(); workspace.walkTopDown().maxDepth(4).forEach { f -> val rel = f.relativeTo(workspace).path; if (!rel.startsWith(".snapshots")) { sb.append("  ".repeat(rel.count { it == '/' })); if (f.isDirectory) sb.appendLine("${f.name}/") else sb.appendLine(f.name) } }; sb.toString().take(4000) }
            else -> "Commande non supportée: ${parts[0]}. Utilise les outils (list_files, read_file, run_verify...)."
        }
    }

    private suspend fun runVerify(args: JSONObject): String {
        val kind = args.optString("kind", "").lowercase()
        val path = args.optString("path", "")
        return when (kind) {
            "html" -> {
                val f = resolve(path); if (!f.exists()) return "ERREUR: fichier introuvable $path"
                val content = f.readText(); if (content.isBlank()) return "HTML_KO: fichier vide"
                val openS = Regex("<script", RegexOption.IGNORE_CASE).findAll(content).count()
                val closeS = Regex("</script>", RegexOption.IGNORE_CASE).findAll(content).count()
                val openSt = Regex("<style", RegexOption.IGNORE_CASE).findAll(content).count()
                val closeSt = Regex("</style>", RegexOption.IGNORE_CASE).findAll(content).count()
                val issues = mutableListOf<String>()
                if (openS != closeS) issues.add("balises <script> non équilibrées ($openS/$closeS)")
                if (openSt != closeSt) issues.add("balises <style> non équilibrées ($openSt/$closeSt)")
                if (issues.isNotEmpty()) "HTML_KO: ${issues.joinToString("; ")}" else "HTML_OK: ${content.length} octets"
            }
            "js" -> { val f = resolve(path); if (!f.exists()) return "ERREUR: fichier introuvable $path"; jsRunner.validateJsSyntax(f.readText()) }
            "html_run", "run_app" -> { val f = resolve(path); if (!f.exists()) return "ERREUR: fichier introuvable $path"; jsRunner.runHtmlRuntimeCheck(f.readText()) }
            "json" -> {
                val f = resolve(path); if (!f.exists()) return "ERREUR: fichier introuvable $path"
                try { JSONObject(f.readText()); "JSON_OK" } catch (_: Exception) {
                    try { org.json.JSONArray(f.readText()); "JSON_OK" } catch (e: Exception) { "JSON_KO: ${e.message}" }
                }
            }
            "js_code" -> jsRunner.validateJsSyntax(args.optString("code", ""))
            else -> "Type inconnu: $kind (html, js, html_run, json, js_code)"
        }
    }
}
