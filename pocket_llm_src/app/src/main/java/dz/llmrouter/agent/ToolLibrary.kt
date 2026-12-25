package dz.llmrouter.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ToolSpec(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val paramsHint: String,
    val builtin: Boolean = true,
    val httpMethod: String = "",
    val httpUrl: String = "",
    val httpHeaders: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)

class ToolLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("tool_library", Context.MODE_PRIVATE)

    val builtinTools: List<ToolSpec> = listOf(
        // Fichiers
        ToolSpec("read_file", "Lire fichier", "Fichiers", "Lit un fichier avec pagination", """{"path":"index.html","offset":0,"limit":200}"""),
        ToolSpec("write_file", "Écrire fichier", "Fichiers", "Crée ou remplace un fichier", """{"path":"a.html","content":"...","append":false}"""),
        ToolSpec("edit_file", "Modifier fichier", "Fichiers", "Remplace un motif (find → replace)", """{"path":"a.html","find":"x","replace":"y","count":1}"""),
        ToolSpec("list_files", "Lister fichiers", "Fichiers", "Liste le contenu d'un dossier", """{"path":""}"""),
        ToolSpec("delete_file", "Supprimer", "Fichiers", "Supprime fichier ou dossier", """{"path":"x"}"""),
        ToolSpec("rename_file", "Renommer", "Fichiers", "Renomme un fichier", """{"from":"a","to":"b"}"""),
        ToolSpec("copy_file", "Copier", "Fichiers", "Copie un fichier", """{"from":"a","to":"b"}"""),
        ToolSpec("grep_workspace", "Rechercher dans le code", "Fichiers", "Recherche texte/regex", """{"pattern":"score"}"""),

        // Snapshots
        ToolSpec("snapshot_create", "Snapshot créer", "Snapshots", "Sauvegarde l'état du workspace", """{"name":"avant-refactor"}"""),
        ToolSpec("snapshot_restore", "Snapshot restaurer", "Snapshots", "Restaure un snapshot", """{"name":"latest"}"""),
        ToolSpec("snapshot_list", "Snapshot lister", "Snapshots", "Liste les snapshots", """{}"""),
        ToolSpec("export_zip", "Export ZIP", "Snapshots", "Archive le projet en .zip", """{"path":""}"""),

        // Tests
        ToolSpec("run_verify", "Vérifier HTML/JS/JSON", "Tests", "Vérifie la syntaxe ou exécute dans le WebView", """{"kind":"html|js|html_run|json","path":"index.html"}"""),
        ToolSpec("run_shell", "Mini-shell", "Tests", "ls, cat, tree, head, tail, grep, mkdir, rm, echo, wc", """{"command":"ls snake"}"""),
        ToolSpec("kill_server", "Arrêter serveur", "Tests", "No-op dans le moteur interne", """{}"""),

        // Web
        ToolSpec("web_fetch", "Lire page web", "Web", "Récupère le texte d'une URL", """{"url":"https://..."}"""),
        ToolSpec("web_search", "Recherche web", "Web", "Recherche DuckDuckGo Instant", """{"query":"..."}"""),
        ToolSpec("wikipedia_search", "Wikipédia", "Web", "Résumé Wikipédia (fr/en)", """{"query":"...","lang":"fr"}"""),
        ToolSpec("weather", "Météo", "Web", "Météo actuelle via Open-Meteo", """{"city":"Alger"}"""),
        ToolSpec("currency", "Taux de change", "Web", "Convertir devise (Frankfurter)", """{"from":"EUR","to":"DZD","amount":100}"""),
        ToolSpec("http_request", "Requête HTTP brute", "Web", "GET/POST/etc vers n'importe quelle URL", """{"url":"https://...","method":"GET","headers":{},"body":""}"""),

        // Utilitaires
        ToolSpec("calc", "Calculatrice", "Utilitaires", "Évalue une expression mathématique", """{"expr":"(2+3)*4/2"}"""),
        ToolSpec("now", "Date / heure", "Utilitaires", "Date-heure actuelles", """{}"""),
        ToolSpec("uuid", "UUID", "Utilitaires", "Génère un UUID v4", """{}"""),
        ToolSpec("regex_test", "Tester regex", "Utilitaires", "Teste une regex sur un texte", """{"pattern":"\\\\d+","text":"abc123"}"""),
        ToolSpec("base64", "Base64", "Utilitaires", "Encode ou décode base64", """{"mode":"encode|decode","text":"hello"}"""),
        ToolSpec("json_format", "Formater JSON", "Utilitaires", "Reformate / valide un JSON", """{"text":"{...}"}"""),

        // Médias
        ToolSpec("inspect_media", "Info média", "Médias", "Dimensions / type / taille des images/vidéos", """{"path":"imports/photo.jpg"}"""),

        // Pocket LLM local
        ToolSpec("local_status", "État local", "Local", "Vérifie que le serveur Pocket LLM répond", """{}"""),
        ToolSpec("local_ocr", "OCR local", "Local", "Extrait le texte d'une image avec le moteur OCR intégré", """{"path":"imports/photo.jpg"}"""),
        ToolSpec("local_pdf_read", "Lire PDF local", "Local", "Extrait le texte d'un PDF hors-ligne", """{"path":"imports/doc.pdf"}"""),
        ToolSpec("local_stt", "Transcription locale", "Local", "Indique si la transcription audio locale est disponible", """{"path":"imports/audio.wav"}"""),
        ToolSpec("local_translate", "Traduction locale", "Local", "Traduit un texte avec le modèle Pocket LLM chargé", """{"text":"Bonjour","from":"fr","to":"en"}"""),
        ToolSpec("local_image_gen", "Image locale", "Local", "Ouvre Pocket LLM pour générer une image hors-ligne", """{"prompt":"un chat sur un toit","size":"512x512"}"""),

        // Skills
        ToolSpec("list_skills", "Lister skills", "Skills", "Liste les compétences (intégrées + personnalisées)", """{}"""),
        ToolSpec("read_skill", "Lire skill", "Skills", "Charge une compétence complète", """{"id":"html5_game"}"""),
        ToolSpec("write_skill", "Créer skill", "Skills", "Enregistre une nouvelle compétence réutilisable", """{"id":"mon_skill","title":"...","category":"Custom","description":"...","content":"..."}"""),

        // GitHub
        ToolSpec("github_list_repos", "GitHub : mes dépôts", "GitHub", "Liste tes dépôts GitHub", """{}"""),
        ToolSpec("github_repo_tree", "GitHub : arbre dépôt", "GitHub", "Liste les fichiers d'un dépôt (par défaut celui de l'agent)", """{"owner":"","repo":"","branch":"main"}"""),
        ToolSpec("github_read_file", "GitHub : lire fichier", "GitHub", "Lit un fichier depuis GitHub", """{"owner":"","repo":"","path":"app/build.gradle.kts","branch":"main"}"""),
        ToolSpec("github_push_file", "GitHub : modifier fichier", "GitHub", "Crée ou met à jour un fichier sur GitHub", """{"owner":"","repo":"","path":"README.md","content":"...","message":"...","branch":"main"}"""),

        // Agents
        ToolSpec("spawn_agents", "Sous-agents parallèles", "Agents", "Lance jusqu'à 4 sous-agents en parallèle, chacun avec sa propre clé API", """{"tasks":[{"goal":"..."},{"goal":"..."}]}"""),

        // Système
        ToolSpec("engine_status", "État moteur", "Système", "Info workspace & état interne", """{}"""),
        ToolSpec("list_tools", "Lister outils", "Système", "Liste les outils activés", """{}""")
    )

    fun isToolEnabled(id: String): Boolean {
        val d = prefs.getBoolean("disabled_$id", false)
        return !d
    }

    fun setToolEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean("disabled_$id", !enabled).apply()
    }

    fun getCustomTools(): List<ToolSpec> {
        val raw = prefs.getString("custom_tools", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<ToolSpec>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val headers = mutableMapOf<String, String>()
                val h = o.optJSONObject("headers")
                if (h != null) { val keys = h.keys(); while (keys.hasNext()) { val k = keys.next(); headers[k] = h.optString(k) } }
                out.add(
                    ToolSpec(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        category = o.optString("category", "Personnalisé"),
                        description = o.optString("description"),
                        paramsHint = o.optString("paramsHint"),
                        builtin = false,
                        httpMethod = o.optString("httpMethod", "POST"),
                        httpUrl = o.optString("httpUrl"),
                        httpHeaders = headers,
                        enabled = o.optBoolean("enabled", true)
                    )
                )
            }
            out
        } catch (_: Exception) { emptyList() }
    }

    fun addCustomTool(spec: ToolSpec) {
        val current = getCustomTools().toMutableList()
        val finalSpec = if (spec.id.isBlank()) spec.copy(id = "custom_${UUID.randomUUID().toString().take(8)}") else spec
        current.add(finalSpec)
        saveCustomTools(current)
    }

    fun removeCustomTool(id: String) {
        val current = getCustomTools().filter { it.id != id }
        saveCustomTools(current)
    }

    private fun saveCustomTools(list: List<ToolSpec>) {
        val arr = JSONArray()
        list.forEach { t ->
            val o = JSONObject().apply {
                put("id", t.id); put("name", t.name); put("category", t.category)
                put("description", t.description); put("paramsHint", t.paramsHint)
                put("httpMethod", t.httpMethod); put("httpUrl", t.httpUrl); put("enabled", t.enabled)
            }
            val h = JSONObject(); t.httpHeaders.forEach { (k, v) -> h.put(k, v) }
            o.put("headers", h)
            arr.put(o)
        }
        prefs.edit().putString("custom_tools", arr.toString()).apply()
    }

    fun allTools(): List<ToolSpec> {
        val builtins = builtinTools.map { it.copy(enabled = isToolEnabled(it.id)) }
        val customs = getCustomTools()
        return builtins + customs
    }

    fun enabledToolIds(): Set<String> {
        return allTools().filter { it.enabled }.map { it.id }.toSet()
    }

    fun findCustom(id: String): ToolSpec? = getCustomTools().firstOrNull { it.id == id }
}
