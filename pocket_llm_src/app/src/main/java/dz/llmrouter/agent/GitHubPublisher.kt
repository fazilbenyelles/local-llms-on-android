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

class GitHubPublisher(private val token: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val base = "https://api.github.com"

    private fun req(path: String, method: String, body: JSONObject? = null): Result<String> {
        val b = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer $token")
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

    fun getCurrentUser(): Result<String> =
        req("/user", "GET").mapCatching { JSONObject(it).getString("login") }

    fun listRepos(): Result<List<String>> =
        req("/user/repos?per_page=50&sort=updated", "GET").mapCatching {
            val arr = JSONArray(it)
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).getString("full_name"))
            out
        }

    fun ensureRepo(user: String, repo: String, description: String, isPrivate: Boolean): Result<String> {
        val check = req("/repos/$user/$repo", "GET")
        if (check.isSuccess) return Result.success("exists")
        val json = JSONObject().apply {
            put("name", repo)
            put("description", description)
            put("private", isPrivate)
            put("auto_init", false)
        }
        return req("/user/repos", "POST", json).map { "created" }
    }

    fun publishFiles(
        user: String,
        repo: String,
        files: Map<String, String>,
        message: String,
        description: String = "Published via FazilBnLLMAPI",
        isPrivate: Boolean = false,
        branch: String = "main"
    ): Result<String> {
        val ensure = ensureRepo(user, repo, description, isPrivate)
        if (ensure.isFailure) return ensure

        var parentCommitSha: String? = null
        var parentTreeSha: String? = null
        val refRes = req("/repos/$user/$repo/git/ref/heads/$branch", "GET")
        if (refRes.isSuccess) {
            parentCommitSha = JSONObject(refRes.getOrThrow()).getJSONObject("object").getString("sha")
            val commitRes = req("/repos/$user/$repo/git/commits/$parentCommitSha", "GET")
            if (commitRes.isSuccess) {
                parentTreeSha = JSONObject(commitRes.getOrThrow()).getJSONObject("tree").getString("sha")
            }
        }

        val treeItems = JSONArray()
        for ((path, content) in files) {
            val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val blobJson = JSONObject().apply {
                put("content", b64)
                put("encoding", "base64")
            }
            val blobRes = req("/repos/$user/$repo/git/blobs", "POST", blobJson)
            if (blobRes.isFailure) return blobRes
            val blobSha = JSONObject(blobRes.getOrThrow()).getString("sha")
            treeItems.put(JSONObject().apply {
                put("path", path)
                put("mode", "100644")
                put("type", "blob")
                put("sha", blobSha)
            })
        }

        val treeJson = JSONObject().apply {
            if (parentTreeSha != null) put("base_tree", parentTreeSha)
            put("tree", treeItems)
        }
        val treeRes = req("/repos/$user/$repo/git/trees", "POST", treeJson)
        if (treeRes.isFailure) return treeRes
        val treeSha = JSONObject(treeRes.getOrThrow()).getString("sha")

        val commitJson = JSONObject().apply {
            put("message", message)
            put("tree", treeSha)
            if (parentCommitSha != null) put("parents", JSONArray().put(parentCommitSha))
        }
        val commitRes = req("/repos/$user/$repo/git/commits", "POST", commitJson)
        if (commitRes.isFailure) return commitRes
        val newCommitSha = JSONObject(commitRes.getOrThrow()).getString("sha")

        if (parentCommitSha != null) {
            val updateJson = JSONObject().apply {
                put("sha", newCommitSha)
                put("force", false)
            }
            req("/repos/$user/$repo/git/refs/heads/$branch", "PATCH", updateJson)
                .onFailure { return Result.failure(it) }
        } else {
            val createRefJson = JSONObject().apply {
                put("ref", "refs/heads/$branch")
                put("sha", newCommitSha)
            }
            req("/repos/$user/$repo/git/refs", "POST", createRefJson)
                .onFailure { return Result.failure(it) }
        }

        return Result.success("https://github.com/$user/$repo")
    }
}
