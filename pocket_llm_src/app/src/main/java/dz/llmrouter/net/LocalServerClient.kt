package dz.llmrouter.net

import dz.llmrouter.agent.ProjectConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class LocalServerClient(private val config: ProjectConfig) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun ping(): Result<String> = listModels().map { models ->
        if (models.isEmpty()) "Aucun modèle chargé" else models.joinToString()
    }

    fun listModels(): Result<List<String>> = runCatching {
        require(config.isLocalConfigured()) { "Configurez le mot de passe du serveur local." }
        val request = Request.Builder()
            .url("${config.localBaseUrl()}/models")
            .header("Authorization", "Bearer ${config.localPassword}")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Serveur local : HTTP ${response.code}")
            val data = JSONObject(response.body?.string().orEmpty()).getJSONArray("data")
            (0 until data.length()).map { data.getJSONObject(it).getString("id") }.filter { it.isNotBlank() }
        }
    }

    fun health(): Result<Boolean> = runCatching {
        val request = Request.Builder().url("${config.localBaseUrl().removeSuffix("/v1")}/health").build()
        http.newCall(request).execute().use { it.code == 200 || it.code == 401 }
    }

    fun complete(prompt: String): Result<String> = runCatching {
        require(config.isLocalConfigured()) { "Configurez le mot de passe du serveur local." }
        require(prompt.isNotBlank()) { "Le texte à traiter est vide." }
        val model = listModels().getOrThrow().firstOrNull()
            ?: throw IOException("Aucun modèle local n'est chargé.")
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("max_tokens", 1024)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("${config.localBaseUrl()}/chat/completions")
            .header("Authorization", "Bearer ${config.localPassword}")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Serveur local : HTTP ${response.code} ${responseBody.take(300)}")
            JSONObject(responseBody).getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message").getString("content")
        }
    }
}
