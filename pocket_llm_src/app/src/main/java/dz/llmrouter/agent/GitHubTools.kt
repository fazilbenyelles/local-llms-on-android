package dz.llmrouter.agent

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GitHubTools(private val projectConfig: ProjectConfig) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val base = "https://api.github.com"

    private fun token(): String? = projectConfig.githubToken.takeIf { it.isNotBlank() }

    private fun req(path: String, method: String, body: JSONObject? = null): Result<String> {
        val t = token() ?: return Result.failure(IOException("Token GitHub manquant. Menu ⋮ → Publier sur GitHub → connecter."))
        val b = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer $t")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
        if (body != null) {
            b.method(method, body.toString().toRequestBody("application/json".toMediaType()))
        } else {
            b.method(method, null)
        }
        return try {
            http.newCall(b.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) Result.success(text)
                else Result.failure(IOException("HTTP ${resp.code}: ${text.take(200)}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun resolveRepo(owner: String?, repo: String?): Pair<String, String>? {
        val o = owner?.takeIf { it.isNotBlank() } ?: projectConfig.githubUser.takeIf { it.isNotBlank() }
        val r = repo?.takeIf { it.isNotBlank() } ?: projectConfig.githubRepo.takeIf { it.isNotBlank() }
        if (o.isNullOrBlank() || r.isNullOrBlank()) return null
        return o to r
    }

    fun repoTree(owner: String?, repo: String?, branch: String = "main"): String {
        val pair = resolveRepo(owner, repo) ?: return "ERREUR: owner/repo non configuré. Va dans ⋮ → Publier sur GitHub."
        val (o, r) = pair
        val res = req("/repos/$o/$r/git/trees/$branch?recursive=1", "GET")
        return res.fold(
            onSuccess = { text ->
                val arr = JSONObject(text).optJSONArray("tree") ?: JSONArray()
                val sb = StringBuilder("Arbre $o/$r@$branch (${arr.length()} entrées):\n")
                for (i in 0 until minOf(arr.length(), 200)) {
                    val item = arr.optJSONObject(i) ?: continue
                    val path = item.optString("path")
                    val type = item.optString("type")
                    val size = item.optLong("size", 0)
                    sb.appendLine(if (type == "tree") "[DIR]  $path/" else "[FILE] $path ($size o)")
                }
                sb.toString()
            },
            onFailure = { "ERREUR: ${it.message}" }
        )
    }

    fun readFile(owner: String?, repo: String?, path: String, branch: String = "main"): String {
        val pair = resolveRepo(owner, repo) ?: return "ERREUR: owner/repo non configuré."
        val (o, r) = pair
        val res = req("/repos/$o/$r/contents/$path?ref=$branch", "GET")
        return res.fold(
            onSuccess = { text ->
                val obj = JSONObject(text)
                val b64 = obj.optString("content", "").replace("\n", "")
                val decoded = try { String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8) } catch (_: Exception) { "" }
                "Fichier $path ($o/$r)\nSHA: ${obj.optString("sha")}\n---\n${decoded.take(12000)}"
            },
            onFailure = { "ERREUR: ${it.message}" }
        )
    }

    fun pushFile(owner: String?, repo: String?, path: String, content: String, message: String, branch: String = "main"): String {
        val pair = resolveRepo(owner, repo) ?: return "ERREUR: owner/repo non configuré."
        val (o, r) = pair

        var sha: String? = null
        val existing = req("/repos/$o/$r/contents/$path?ref=$branch", "GET")
        if (existing.isSuccess) {
            sha = try { JSONObject(existing.getOrThrow()).optString("sha") } catch (_: Exception) { null }
        }

        val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val body = JSONObject().apply {
            put("message", message.ifBlank { "Update $path from FazilBnLLMAPI" })
            put("content", b64)
            put("branch", branch)
            if (!sha.isNullOrBlank()) put("sha", sha)
        }
        return req("/repos/$o/$r/contents/$path", "PUT", body).fold(
            onSuccess = { "Fichier publié/mis à jour : https://github.com/$o/$r/blob/$branch/$path" },
            onFailure = { "ERREUR push: ${it.message}" }
        )
    }

    fun listUserRepos(): String {
        val res = req("/user/repos?per_page=50&sort=updated", "GET")
        return res.fold(
            onSuccess = { text ->
                val arr = JSONArray(text)
                val sb = StringBuilder("Dépôts (${arr.length()}):\n")
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    sb.appendLine("- ${o.optString("full_name")} (${o.optString("default_branch", "main")})")
                }
                sb.toString()
            },
            onFailure = { "ERREUR: ${it.message}" }
        )
    }
}
