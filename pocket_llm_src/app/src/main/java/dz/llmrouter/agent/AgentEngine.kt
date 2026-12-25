package dz.llmrouter.agent

import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.net.ChatAttachment
import dz.llmrouter.router.FailoverEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AgentEngine(
    private val repo: ProviderRepository,
    private val router: FailoverEngine,
    private val tools: ToolExecutor,
    private val history: AgentHistory,
    private val toolLib: ToolLibrary,
    private val projectConfig: ProjectConfig,
    private val confirmTool: suspend (String, JSONObject) -> Boolean = { _, _ -> true },
    private val pinnedKeyId: String? = null,
    private val maxSteps: Int = 28,
    private val depth: Int = 0
) {
    @Volatile private var cancelRequested = false

    private val alwaysAllowed = setOf("engine_status", "list_tools")
    private val planSafeTools = setOf(
        "engine_status", "list_tools", "list_files", "read_file", "inspect_media",
        "grep_workspace", "web_fetch", "web_search", "wikipedia_search", "weather",
        "currency", "now", "calc", "uuid", "regex_test", "base64", "json_format",
        "list_skills", "read_skill", "github_list_repos", "github_repo_tree", "github_read_file"
    )
    private val destructiveTools = setOf(
        "write_file", "edit_file", "delete_file", "rename_file", "copy_file",
        "snapshot_restore", "run_shell", "github_push_file", "write_skill"
    )

    fun cancel() { cancelRequested = true }

    private fun allowedFor(planOnly: Boolean): Set<String> {
        var base = toolLib.enabledToolIds()
        if (planOnly) base = base intersect planSafeTools
        if (depth > 0) base = base - "spawn_agents"
        return base + alwaysAllowed
    }

    private fun buildSystemPrompt(attachments: List<ChatAttachment>, planOnly: Boolean): String {
        val enabled = toolLib.allTools().filter { it.enabled && (depth == 0 || it.id != "spawn_agents") }
        val toolLines = enabled.joinToString("\n") { "- ${it.id} (${it.category}): ${it.description} | args: ${it.paramsHint}" }
        val attInfo = if (attachments.isEmpty()) "" else {
            "\nFICHIERS JOINTS:\n" + attachments.joinToString("\n") { "- ${it.kind.uppercase()}: imports/${java.io.File(it.path).name}" }
        }
        val modeHint = when {
            planOnly -> "MODE PLAN: lecture seule, aucune écriture. Analyse et propose un plan structuré."
            projectConfig.workMode == WorkMode.REVIEW -> "MODE RÉVISER: l'utilisateur valide chaque création/modification/suppression avant exécution."
            else -> "MODE AUTO: applique les changements librement, arrête-toi seulement devant l'irréversible."
        }
        val multiAgentHint = if (depth == 0) {
            """
MULTI-AGENTS (spawn_agents) :
- Pour une tâche complexe, tu peux déléguer des sous-tâches à des sous-agents parallèles.
- Chaque sous-agent utilise automatiquement une clé API différente (rotation).
- Format: {"tool":"spawn_agents","args":{"tasks":[{"goal":"..."},{"goal":"..."}]}}
- Maximum 4 sous-agents par appel.
- Les sous-agents ne peuvent pas lancer d'autres sous-agents.
- Utilise spawn_agents pour : créer plusieurs fichiers indépendants en parallèle, tester plusieurs approches simultanément, analyser plusieurs sources en même temps.
""".trimIndent()
        } else {
            "Tu es un SOUS-AGENT (depth=$depth). Tu ne peux pas lancer d'autres sous-agents. Concentre-toi sur ta tâche assignée et termine rapidement."
        }

        return """
Tu es FazilBnAgent, agent de développement autonome (100% interne Android, sans Termux).

PROJET: ${projectConfig.projectName}
TYPE: ${projectConfig.projectType.title}
${projectConfig.projectType.promptHint}

$modeHint

WORKSPACE: ${tools.workspace.absolutePath}
IMPORTS: imports/ (fichiers/images/vidéos envoyés par l'utilisateur)

OUTILS ACTIVÉS (${enabled.size}/${toolLib.allTools().size}) :
$toolLines

$multiAgentHint

CAPACITÉS MULTIMODALES :
- Si le modèle actif est Agnes (agnes-3.0-flash / agnes-2.5-flash) : vision image/vidéo, tool calling natif, raisonnement long.
- Pour une image jointe : décris-la, extrais le texte ou reproduis en HTML/Canvas.
- Pour une vidéo jointe : une image clé est extraite automatiquement.

SKILLS (compétences réutilisables) :
- Utilise list_skills pour voir les compétences disponibles.
- Utilise read_skill avant une tâche complexe (ex: html5_game, android_compose, js_bug_fix, self_improve).
- Tu peux créer de nouvelles skills avec write_skill pour les réutiliser plus tard.

GITHUB (accès direct au code de l'agent et aux projets) :
- Le dépôt de l'agent est accessible via github_repo_tree / github_read_file / github_push_file.
- Utilise github_read_file pour lire ton propre code source (AgentEngine.kt, ToolExecutor.kt, ToolLibrary.kt, AgentScreen.kt).
- Utilise github_push_file pour proposer/appliquer des modifications (message de commit clair).
- Ne modifie jamais de fichier sans avoir lu son contenu avant.
- Pour l'auto-amélioration : lis d'abord le skill "self_improve" via read_skill.

FORMAT STRICT (obligatoire, sans balises XML) :
{"tool":"write_file","args":{"path":"snake/index.html","content":"..."}}
- Un seul outil par étape.
- Jamais de <tool_call>, jamais de texte avant/après un appel.
- Après chaque appel tu reçois "OBSERVATION (tool): ..." et tu continues.
- Quand tout est fini : texte commençant par "TERMINÉ:" + résumé court.

RÈGLES CRÉATION / CORRECTION:
- Créer un jeu/app HTML5 : write_file direct (ne fais PAS list_files sur dossier inexistant).
- Puis : run_verify kind="html", puis run_verify kind="html_run".
- Si HTML_RUNTIME_ERRORS → corrige avec edit_file → re-teste.
- Ne termine JAMAIS sans HTML_OK + HTML_RUNTIME_OK.
- Utilise edit_file (find/replace) pour modifier un fichier existant.
- Pour tâches complexes (>5 étapes) : snapshot_create d'abord.
- Chemins relatifs uniquement (ex: "snake/index.html", "imports/photo.jpg").
$attInfo
""".trimIndent()
    }

    suspend fun runTask(
        goalInput: String,
        modelId: String,
        existingSessionId: String?,
        planOnly: Boolean = false,
        attachments: List<ChatAttachment> = emptyList(),
        onSession: (AgentSession) -> Unit,
        onStep: (AgentEvent) -> Unit
    ): String {
        cancelRequested = false
        val session: AgentSession
        val existingEvents: List<AgentEvent>

        if (existingSessionId != null) {
            val loaded = withContext(Dispatchers.IO) { history.loadSession(existingSessionId) }
            if (loaded != null) { session = loaded.first; existingEvents = loaded.second }
            else { session = withContext(Dispatchers.IO) { history.createSession(goalInput.trim(), modelId) }; existingEvents = emptyList() }
        } else {
            session = withContext(Dispatchers.IO) { history.createSession(goalInput.trim(), modelId) }
            existingEvents = emptyList()
        }

        val sid = session.id
        onSession(session)
        withContext(Dispatchers.IO) { history.setStatus(sid, "running") }

        val isContinuation = existingSessionId != null && existingEvents.isNotEmpty()
        val effectivePlan = planOnly || projectConfig.workMode == WorkMode.PLAN
        val reviewMode = projectConfig.workMode == WorkMode.REVIEW && !effectivePlan
        val allowed = allowedFor(effectivePlan)

        val hasVisual = attachments.any { it.kind == "image" || it.kind == "video" }
        val requiredCapability = if (hasVisual) "vision" else null

        val goal = goalInput.trim().ifBlank { session.goal }
        val messages = mutableListOf<Pair<String, String>>()
        messages.add("system" to buildSystemPrompt(attachments, effectivePlan))

        if (isContinuation && !effectivePlan) {
            for (ev in existingEvents) {
                when (ev.role) {
                    "assistant" -> messages.add("assistant" to summarizeForReplay(ev.content))
                    "observation" -> messages.add("user" to "OBSERVATION:\n" + ev.content.take(2200))
                    "error" -> messages.add("user" to "ERREUR:\n" + ev.content.take(800))
                    else -> {}
                }
            }
            messages.add("user" to "NOUVEAU MESSAGE UTILISATEUR (poursuite de la tâche):\n$goal\n\nContinue le travail en tenant compte du contexte précédent.")
        } else {
            messages.add("user" to "OBJECTIF: $goal")
        }
        trimMessages(messages)

        val startTitle = when {
            effectivePlan -> "Mode PLAN"
            isContinuation -> "Suite"
            else -> "Objectif"
        }
        emit(sid, "system", startTitle, goal, if (hasVisual) "Vision auto-activée" else null, onStep)

        val steps = maxSteps
        var sameErrorCount = 0
        var lastErrorSig = ""
        var formatRetries = 0

        for (step in 1..steps) {
            if (cancelRequested) {
                emit(sid, "error", "Annulé", "Annulé par l'utilisateur.", null, onStep)
                withContext(Dispatchers.IO) { history.setStatus(sid, "cancelled") }
                return "Annulé."
            }
            val res = withContext(Dispatchers.IO) {
                router.ask(
                    messages = messages,
                    requestedModelId = modelId,
                    maxTokens = 2048,
                    requiredCapability = requiredCapability,
                    attachments = if (step == 1) attachments else emptyList(),
                    pinnedKeyId = pinnedKeyId
                )
            }
            if (res.error != null) {
                emit(sid, "error", "Erreur routeur", res.error, null, onStep)
                withContext(Dispatchers.IO) { history.setStatus(sid, "error") }
                return "Erreur: ${res.error}"
            }
            val answer = res.answer.trim()
            val meta = buildString {
                append(res.providerName).append(" · ").append(res.modelName)
                append(" · ").append(res.latencyMs).append(" ms")
                append(" · ~").append(res.tokensEstimated).append(" tok")
                res.keyLabel?.let { append(" · clé ").append(it) }
            }
            emit(sid, "assistant", "Étape $step", truncForStorage(answer, 12000), meta, onStep)

            val toolCall = parseToolCall(answer, allowed)
            if (toolCall == null) {
                val looksLikeToolAttempt = answer.contains("<tool_call>", true) || answer.contains("\"tool\"", true) || answer.contains("\"args\"", true)
                if (looksLikeToolAttempt && formatRetries < 2) {
                    formatRetries++
                    messages.add("assistant" to answer.take(800))
                    messages.add("user" to "FORMAT INVALIDE. Réponds UNIQUEMENT par un objet JSON strict : {\"tool\":\"write_file\",\"args\":{\"path\":\"...\",\"content\":\"...\"}} (sans XML).")
                    continue
                }
                withContext(Dispatchers.IO) { history.setStatus(sid, if (effectivePlan) "plan" else "done") }
                emit(sid, "final", if (effectivePlan) "Plan prêt" else "Terminé", truncForStorage(answer, 1500), meta, onStep)
                return answer
            }

            val (toolName, args) = toolCall

            if (reviewMode && toolName in destructiveTools) {
                emit(sid, "tool", "? $toolName", truncForStorage(args.toString(2), 2000), "demande de permission", onStep)
                val approved = confirmTool(toolName, args)
                if (!approved) {
                    emit(sid, "observation", "← Refusé", "L'utilisateur a refusé $toolName.", "refus", onStep)
                    messages.add("assistant" to compactAssistant(answer, toolName, args))
                    messages.add("user" to "REFUSÉ par l'utilisateur. Propose une autre approche ou demande confirmation différemment.")
                    continue
                }
            }

            emit(sid, "tool", "→ $toolName", truncForStorage(args.toString(2), 4000), null, onStep)

            val obsRaw = if (toolName == "spawn_agents") {
                val tasksArr = args.optJSONArray("tasks")
                if (tasksArr == null) "ERREUR: tasks manquant"
                else withContext(Dispatchers.Default) {
                    SubAgentRunner(repo, router, tools, history, toolLib, projectConfig, depth).run(tasksArr)
                }
            } else {
                withContext(Dispatchers.Default) { tools.execute(toolName, args) }
            }

            var obs = obsRaw
            if (toolName == "list_files" && obs.contains("dossier introuvable", true)) {
                obs += "\nCONSEIL: ce dossier n'existe pas. N'utilise PAS run_shell; fais directement write_file path='${args.optString("path")}/index.html' (créé automatiquement)."
            }

            emit(sid, "observation", "← $toolName", truncForStorage(obs, 6000), "sortie ${obs.length} car.", onStep)

            val isError = obs.contains("KO", true) || obs.contains("ERREUR", true) ||
                obs.contains("RUNTIME_ERRORS", true) || obs.contains("Traceback", true)
            if (isError) {
                val sig = toolName + "|" + obs.take(140)
                if (sig == lastErrorSig) {
                    sameErrorCount++
                    if (sameErrorCount >= 3) {
                        val msg = "Blocage: même erreur répétée 3 fois. Dernière: ${obs.take(300)}"
                        emit(sid, "error", "Arrêt anti-boucle", msg, null, onStep)
                        withContext(Dispatchers.IO) { history.setStatus(sid, "error") }
                        return msg
                    }
                } else { sameErrorCount = 1; lastErrorSig = sig }
            } else { sameErrorCount = 0; lastErrorSig = "" }

            messages.add("assistant" to compactAssistant(answer, toolName, args))
            messages.add("user" to "OBSERVATION ($toolName):\n" + truncForStorage(obs, 2500))
            trimMessages(messages)
        }

        val msg = "Limite de $steps étapes atteinte."
        emit(sid, "error", "Limite", msg, null, onStep)
        withContext(Dispatchers.IO) { history.setStatus(sid, "error") }
        return msg
    }

    private suspend fun emit(sid: String, role: String, title: String, content: String, meta: String?, onStep: (AgentEvent) -> Unit) {
        val ev = withContext(Dispatchers.IO) { history.appendEvent(sid, role, title, content, meta) }
        onStep(ev)
    }

    private fun truncForStorage(s: String, max: Int): String =
        if (s.length <= max) s else s.take(max) + "\n… (${s.length - max} car. tronqués)"

    private fun compactAssistant(answer: String, toolName: String, args: JSONObject): String {
        return try {
            val obj = JSONObject(); obj.put("tool", toolName)
            val a = JSONObject()
            when (toolName) {
                "write_file" -> { a.put("path", args.optString("path")); a.put("content", "... (${args.optString("content").length} car. écrits, omis)") }
                "edit_file" -> { a.put("path", args.optString("path")); a.put("find", args.optString("find").take(200)); a.put("replace", args.optString("replace").take(200)) }
                "github_push_file" -> { a.put("path", args.optString("path")); a.put("content", "... (${args.optString("content").length} car. omis)"); a.put("message", args.optString("message").take(200)) }
                else -> { val it = args.keys(); while (it.hasNext()) { val k = it.next(); val v = args.opt(k); a.put(k, if (v is String) v.take(250) else v) } }
            }
            obj.put("args", a); obj.toString()
        } catch (_: Exception) { answer.take(1500) }
    }

    private fun summarizeForReplay(content: String): String = try {
        val obj = JSONObject(content); val tool = obj.optString("tool", ""); val args = obj.optJSONObject("args")
        if (tool.isNotBlank() && args != null) compactAssistant(content, tool, args) else content.take(2000)
    } catch (_: Exception) { content.take(2000) }

    private fun trimMessages(messages: MutableList<Pair<String, String>>, maxChars: Int = 16000) {
        fun total() = messages.sumOf { it.first.length + it.second.length }
        var guard = 0
        while (total() > maxChars && messages.size > 4 && guard < 60) {
            messages.removeAt(1); if (messages.size > 4) messages.removeAt(1); guard++
        }
    }

    private fun parseToolCall(text: String, allowed: Set<String>): Pair<String, JSONObject>? {
        for (raw in extractJson(text)) {
            try {
                val obj = JSONObject(raw)
                val rawName = obj.optString("tool", obj.optString("name", "")).trim()
                if (rawName.isBlank()) continue
                val toolName = aliasTool(rawName)
                if (toolName !in allowed) continue
                val args = obj.optJSONObject("args") ?: obj.optJSONObject("arguments") ?: obj.optJSONObject("parameters") ?: JSONObject()
                return toolName to args
            } catch (_: Exception) {}
        }
        if (text.contains("<tool_call>", true)) {
            val mTool = Regex("<tool_call>\\s*([a-zA-Z0-9_]+)").find(text)
            val rawName = mTool?.groupValues?.getOrNull(1) ?: ""
            val toolName = aliasTool(rawName)
            if (toolName in allowed) {
                val args = JSONObject()
                val cmdMatch = Regex("\"command\"\\s*:\\s*\"([^\"]+)\"").find(text)
                if (cmdMatch != null) args.put("command", cmdMatch.groupValues[1])
                else {
                    val jc = extractJson(text).firstOrNull()
                    if (jc != null) try { val j = JSONObject(jc); val it = j.keys(); while (it.hasNext()) { val k = it.next(); args.put(k, j.opt(k)) } } catch (_: Exception) {}
                }
                if (toolName == "run_shell" && !args.has("command")) {
                    val after = text.substringAfter(">", "").trim()
                    if (after.isNotBlank()) args.put("command", after.take(300))
                }
                return toolName to args
            }
        }
        return null
    }

    private fun aliasTool(name: String): String {
        val c = name.trim().lowercase()
        return when {
            c.contains("shell") || c.contains("bash") || c.contains("terminal") || c.contains("exec") -> "run_shell"
            c.contains("write_file") || c.contains("create_file") || c.contains("save_file") -> "write_file"
            c.contains("edit_file") || c.contains("replace") || c.contains("patch") -> "edit_file"
            c.contains("read_file") || c == "cat" -> "read_file"
            c.contains("list_files") || c == "ls" || c.contains("list_dir") -> "list_files"
            c.contains("delete") || c.contains("remove") -> "delete_file"
            c.contains("rename") || c.contains("move") -> "rename_file"
            c.contains("copy") -> "copy_file"
            c.contains("verify") || c.contains("test_app") || c.contains("run_test") -> "run_verify"
            c.contains("grep") || c.contains("search_workspace") -> "grep_workspace"
            c.contains("snapshot_create") -> "snapshot_create"
            c.contains("snapshot_restore") -> "snapshot_restore"
            c.contains("inspect_media") || c.contains("media_info") -> "inspect_media"
            c.contains("web_fetch") || c.contains("fetch_url") -> "web_fetch"
            c.contains("web_search") || c.contains("search_web") -> "web_search"
            c.contains("wiki") -> "wikipedia_search"
            c.contains("spawn") || c.contains("subagent") || c.contains("delegate") -> "spawn_agents"
            c.contains("list_skills") -> "list_skills"
            c.contains("read_skill") -> "read_skill"
            c.contains("write_skill") -> "write_skill"
            c.contains("github_list_repos") -> "github_list_repos"
            c.contains("github_repo_tree") || c.contains("repo_tree") -> "github_repo_tree"
            c.contains("github_read_file") || c.contains("read_repo_file") -> "github_read_file"
            c.contains("github_push_file") || c.contains("push_file") -> "github_push_file"
            else -> c
        }
    }

    private fun extractJson(text: String): List<String> {
        val result = mutableListOf<String>()
        var depth = 0; var start = -1; var inStr = false; var esc = false
        for (i in text.indices) {
            val c = text[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            if (c == '"') { inStr = true; continue }
            if (c == '{') { if (depth == 0) start = i; depth++ }
            else if (c == '}') { if (depth > 0) { depth--; if (depth == 0 && start >= 0) { result.add(text.substring(start, i + 1)); start = -1 } } }
        }
        return result
    }
}
