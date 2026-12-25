package dz.llmrouter.agent

import android.content.Context
import java.io.File

data class SkillSpec(
    val id: String,
    val title: String,
    val category: String,
    val description: String,
    val content: String,
    val builtin: Boolean = true
)

class SkillManager(context: Context, private val ws: LocalWorkspace) {
    /*
    id = "local_model_management",
    title = "Gestion des modèles locaux",
    category = "Local",
    description = "Utiliser le modèle local chargé dans Pocket LLM.",
    content = """
# Modèles locaux
- Le serveur LAN de Pocket LLM expose GET /v1/models et POST /v1/chat/completions.
- L'authentification utilise le mot de passe LAN comme Bearer.
- Pour changer ou charger un modèle, demander à l'utilisateur d'ouvrir Pocket LLM.
""".trimIndent()
),
SkillSpec(
    id = "offline_multimodal",
    title = "Outils multimodaux hors-ligne",
    category = "Local",
    description = "Identifier les fonctions multimodales disponibles dans Pocket LLM.",
    content = """
# Multimodal local
- Pocket LLM propose OCR, PDF, transcription, traduction et génération d'image dans son interface.
- Le serveur LAN ne fournit pas de routes dédiées pour ces opérations.
- Si un outil local n'est pas disponible, demander à l'utilisateur d'utiliser l'interface Pocket LLM.
""".trimIndent()
),
SkillSpec(
    id = "hybrid_routing",
    title = "Routage hybride cloud/local",
    category = "Meta",
    description = "Choisir entre cloud et local selon les besoins.",
    content = """
# Routage hybride
- Hybride : cloud puis local.
- Local d'abord : local prioritaire.
- Hors-ligne : modèle local uniquement.
- Pour des données sensibles, choisir explicitement le mode hors-ligne.
""".trimIndent()
    */
}

class SkillManager(context: Context, private val ws: LocalWorkspace) {
    private val skillsDir: File = File(ws.root, "skills").apply { mkdirs() }

    val builtinSkills: List<SkillSpec> = listOf(
        SkillSpec(
            id = "html5_game",
            title = "Jeu HTML5 Canvas",
            category = "Game",
            description = "Boucle de jeu Canvas complète (update, render, input, restart, score).",
            content = """
# Jeu HTML5 Canvas
- Structure : index.html unique, CSS dans <style>, JS dans <script>.
- Canvas plein écran ou centré responsive.
- Boucle : requestAnimationFrame + delta time.
- Contrôles : clavier (flèches/WASD) + boutons tactiles (touchstart/touchend) + swipe.
- États : menu / playing / gameover / paused.
- Score + high score localStorage + bouton Restart.
- Éviter les dépendances externes (tout inline).
- Tester ensuite via run_verify kind="html" puis kind="html_run".
""".trimIndent()
        ),
        SkillSpec(
            id = "android_compose",
            title = "App Android Jetpack Compose",
            category = "Android",
            description = "Générer un projet Android Kotlin/Compose propre (Gradle, Manifest, écrans).",
            content = """
# App Android Compose
- Fichiers : settings.gradle.kts, build.gradle.kts, app/build.gradle.kts, AndroidManifest.xml, MainActivity.kt, ui/*.kt.
- Material3, NavigationBar ou BottomBar, état avec remember/mutableStateOf.
- Stockage local : SharedPreferences ou DataStore.
- Permissions dans AndroidManifest.
- Fournir un workflow GitHub Actions pour compiler APK.
""".trimIndent()
        ),
        SkillSpec(
            id = "js_bug_fix",
            title = "Débogage JS/HTML",
            category = "Debug",
            description = "Méthode d’auto-correction sur erreurs JS/HTML.",
            content = """
# Débogage JS/HTML
1. run_verify kind="html" (vérifie balises).
2. run_verify kind="html_run" (capture window.onerror / console.error).
3. Lire l'erreur exacte, utiliser edit_file (find/replace) pour corriger ciblé.
4. Re-tester jusqu'à HTML_RUNTIME_OK.
5. Tuer les erreurs de syntaxe avant logique.
""".trimIndent()
        ),
        SkillSpec(
            id = "python_cli",
            title = "Outil CLI Python",
            category = "Python",
            description = "Script Python autonome avec argparse et tests.",
            content = """
# CLI Python
- Un seul fichier .py avec `if __name__ == "__main__":`.
- argparse pour les options, sortie propre, codes d'erreur.
- Tester via run_verify kind="python" path="script.py".
- Corriger toute Traceback avant de terminer.
""".trimIndent()
        ),
        SkillSpec(
            id = "self_improve",
            title = "Auto-amélioration de l'agent",
            category = "Meta",
            description = "Lire son propre code sur GitHub et proposer des patchs.",
            content = """
# Auto-amélioration
1. Utiliser github_repo_tree pour lister le dépôt de l'agent (owner/repo).
2. Lire les fichiers clés (AgentEngine.kt, ToolExecutor.kt, ToolLibrary.kt, AgentScreen.kt).
3. Identifier 1 à 3 améliorations concrètes (nouvelles méthodes, nouveaux outils, UX).
4. Modifier via github_push_file avec message clair.
5. Ne jamais supprimer de fichiers sans snapshot_create local.
""".trimIndent()
        ),
        SkillSpec(
            id = "local_model_management",
            title = "Gestion des modèles locaux",
            category = "Local",
            description = "Utiliser le modèle local chargé dans Pocket LLM.",
            content = """
# Modèles locaux
- Le serveur LAN de Pocket LLM expose GET /v1/models et POST /v1/chat/completions.
- L'authentification utilise le mot de passe LAN comme Bearer.
- Pour changer ou charger un modèle, demander à l'utilisateur d'ouvrir Pocket LLM.
""".trimIndent()
        ),
        SkillSpec(
            id = "offline_multimodal",
            title = "Outils multimodaux hors-ligne",
            category = "Local",
            description = "Identifier les fonctions multimodales disponibles dans Pocket LLM.",
            content = """
# Multimodal local
- Pocket LLM propose OCR, PDF, transcription, traduction et génération d'image dans son interface.
- Le serveur LAN ne fournit pas de routes dédiées pour ces opérations.
- Si un outil local n'est pas disponible, demander à l'utilisateur d'utiliser l'interface Pocket LLM.
""".trimIndent()
        ),
        SkillSpec(
            id = "hybrid_routing",
            title = "Routage hybride cloud/local",
            category = "Meta",
            description = "Choisir entre cloud et local selon les besoins.",
            content = """
# Routage hybride
- Hybride : cloud puis local.
- Local d'abord : local prioritaire.
- Hors-ligne : modèle local uniquement.
- Pour des données sensibles, choisir explicitement le mode hors-ligne.
""".trimIndent()
        )
    )

    fun listSkills(): List<SkillSpec> {
        val custom = loadCustomSkills()
        return builtinSkills + custom
    }

    fun getSkill(id: String): SkillSpec? {
        return listSkills().firstOrNull { it.id == id }
    }

    fun addOrUpdateCustomSkill(id: String, title: String, category: String, description: String, content: String): String {
        val safeId = id.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifBlank { "custom_skill" }
        val f = File(skillsDir, "$safeId.md")
        val text = buildString {
            appendLine("TITLE: $title")
            appendLine("CATEGORY: $category")
            appendLine("DESC: $description")
            appendLine("---")
            appendLine(content)
        }
        f.writeText(text, Charsets.UTF_8)
        return "Skill enregistré: ${f.name}"
    }

    fun deleteCustomSkill(id: String): String {
        val f = File(skillsDir, "$id.md")
        return if (f.exists() && f.delete()) "Skill supprimé: $id" else "ERREUR: skill introuvable"
    }

    private fun loadCustomSkills(): List<SkillSpec> {
        val out = mutableListOf<SkillSpec>()
        skillsDir.listFiles()?.filter { it.isFile && it.extension == "md" }?.forEach { f ->
            val raw = try { f.readText(Charsets.UTF_8) } catch (_: Exception) { "" }
            val parts = raw.split("---", limit = 2)
            val header = parts.getOrNull(0) ?: ""
            val body = parts.getOrNull(1)?.trim() ?: raw
            val map = header.lines().mapNotNull { line ->
                val i = line.indexOf(':')
                if (i > 0) line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim() else null
            }.toMap()
            out.add(
                SkillSpec(
                    id = f.nameWithoutExtension,
                    title = map["TITLE"] ?: f.nameWithoutExtension,
                    category = map["CATEGORY"] ?: "Personnalisé",
                    description = map["DESC"] ?: "",
                    content = body,
                    builtin = false
                )
            )
        }
        return out
    }
}
