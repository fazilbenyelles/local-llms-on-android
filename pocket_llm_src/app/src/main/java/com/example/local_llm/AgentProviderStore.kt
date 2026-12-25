package com.example.local_llm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AgentProviderConfig(
    val name: String,
    val endpoint: String,
    val model: String
)

data class AgentCredential(
    val id: String,
    val name: String,
    val endpoint: String,
    val enabled: Boolean = true
)

data class AgentRemoteRequest(
    val credentialId: String,
    val providerName: String,
    val endpoint: String,
    val model: String,
    val task: String,
    val skillInstructions: String
) {
    fun approvalText(): String = buildString {
        append("Endpoint: $endpoint\nModel: $model\n\nTask:\n$task")
        if (skillInstructions.isNotBlank()) append("\n\nSkill instructions:\n$skillInstructions")
    }
}

class AgentProviderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadConfig(): AgentProviderConfig = AgentProviderConfig(
        name = prefs.getString(KEY_NAME, DEFAULT_NAME).orEmpty(),
        endpoint = prefs.getString(KEY_ENDPOINT, DEFAULT_ENDPOINT).orEmpty(),
        model = prefs.getString(KEY_MODEL, "").orEmpty()
    )

    fun hasApiKey(): Boolean = prefs.getString(KEY_ENCRYPTED_KEY, null) != null

    fun isConfigured(): Boolean =
        hasApiKey() && prefs.getBoolean(KEY_LEGACY_ENABLED, true) &&
            loadConfig().model.isNotBlank() && validEndpoint(loadConfig().endpoint)

    fun save(config: AgentProviderConfig, apiKey: String?) {
        require(config.name.trim().length in 1..48) { "Provider name must contain 1 to 48 characters." }
        require(config.model.trim().length in 1..100) { "Enter the provider's model identifier." }
        require(validEndpoint(config.endpoint)) {
            "Use a complete HTTPS OpenAI-compatible /chat/completions URL."
        }
        val cleanKey = apiKey?.trim().orEmpty()
        val encryptedKey = if (cleanKey.isBlank()) null else encrypt(cleanKey)
        val editor = prefs.edit()
            .putString(KEY_NAME, config.name.trim())
            .putString(KEY_ENDPOINT, config.endpoint.trim())
            .putString(KEY_MODEL, config.model.trim())
        if (encryptedKey != null) editor.putString(KEY_ENCRYPTED_KEY, encryptedKey)
        editor.apply()
    }

    fun removeApiKey() {
        prefs.edit().remove(KEY_ENCRYPTED_KEY).apply()
    }

    @Synchronized
    fun credentials(): List<AgentCredential> {
        val saved = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        val result = (0 until saved.length()).map { index ->
            val item = saved.getJSONObject(index)
            AgentCredential(
                item.getString("id"), item.getString("name"), item.getString("endpoint"),
                item.optBoolean("enabled", true)
            )
        }
        val legacy = loadConfig()
        return if (hasApiKey() && validEndpoint(legacy.endpoint) && legacy.name.isNotBlank()) {
            listOf(AgentCredential(LEGACY_ID, legacy.name, legacy.endpoint, prefs.getBoolean(KEY_LEGACY_ENABLED, true))) + result
        } else result
    }

    @Synchronized
    fun addCredential(name: String, endpoint: String, apiKey: String) {
        require(name.trim().length in 1..48) { "Key label must contain 1 to 48 characters." }
        require(validEndpoint(endpoint)) { "Use a complete HTTPS /chat/completions URL." }
        require(apiKey.isNotBlank()) { "Enter an API key." }
        val items = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        items.put(JSONObject()
            .put("id", java.util.UUID.randomUUID().toString())
            .put("name", name.trim())
            .put("endpoint", endpoint.trim())
            .put("key", encrypt(apiKey.trim()))
            .put("enabled", true))
        check(prefs.edit().putString(KEY_CREDENTIALS, items.toString()).commit()) {
            "Could not save the API key."
        }
    }

    @Synchronized
    fun updateCredential(id: String, name: String, endpoint: String, apiKey: String?) {
        require(id != LEGACY_ID) { "Edit the legacy provider in its own settings." }
        require(name.trim().length in 1..48) { "Key label must contain 1 to 48 characters." }
        require(validEndpoint(endpoint)) { "Use a complete HTTPS /chat/completions URL." }
        val items = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        var found = false
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            if (item.getString("id") == id) {
                item.put("name", name.trim()).put("endpoint", endpoint.trim())
                if (!apiKey.isNullOrBlank()) item.put("key", encrypt(apiKey.trim()))
                found = true
                break
            }
        }
        require(found) { "API key not found." }
        check(prefs.edit().putString(KEY_CREDENTIALS, items.toString()).commit()) {
            "Could not update the API key."
        }
    }

    @Synchronized
    fun setCredentialEnabled(id: String, enabled: Boolean) {
        if (id == LEGACY_ID) {
            require(hasApiKey()) { "API key not found." }
            check(prefs.edit().putBoolean(KEY_LEGACY_ENABLED, enabled).commit()) { "Could not update the API key." }
            return
        }
        val items = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        var found = false
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            if (item.getString("id") == id) {
                item.put("enabled", enabled)
                found = true
                break
            }
        }
        require(found) { "API key not found." }
        check(prefs.edit().putString(KEY_CREDENTIALS, items.toString()).commit()) { "Could not update the API key." }
    }

    @Synchronized
    fun deleteCredential(id: String) {
        if (id == LEGACY_ID) {
            check(prefs.edit().remove(KEY_ENCRYPTED_KEY).commit()) { "Could not remove the API key." }
            return
        }
        val items = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        val filtered = JSONArray()
        var found = false
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            if (item.getString("id") == id) found = true else filtered.put(item)
        }
        require(found) { "API key not found." }
        check(prefs.edit().putString(KEY_CREDENTIALS, filtered.toString()).commit()) {
            "Could not remove the API key."
        }
    }

    @Synchronized
    private fun encryptedCredential(id: String): Pair<AgentCredential, String> {
        val credential = credentials().firstOrNull { it.id == id } ?: error("API key not found.")
        check(credential.enabled) { "This API key is disabled." }
        if (id == LEGACY_ID) {
            return credential to requireNotNull(prefs.getString(KEY_ENCRYPTED_KEY, null))
        }
        val items = JSONArray(prefs.getString(KEY_CREDENTIALS, "[]"))
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            if (item.getString("id") == id) return credential to item.getString("key")
        }
        error("API key not found.")
    }

    suspend fun runSubtask(request: AgentRemoteRequest): String = withContext(Dispatchers.IO) {
        val task = request.task
        require(task.isNotBlank() && task.length <= MAX_TASK_CHARS) {
            "Subtasks must contain 1 to $MAX_TASK_CHARS characters."
        }
        require(request.model.isNotBlank() && request.model.length <= 100) { "Invalid model identifier." }
        require(validEndpoint(request.endpoint)) { "Invalid provider endpoint." }
        require(request.skillInstructions.length <= MAX_SKILL_CHARS) { "Selected skills are too large." }
        val (credential, encrypted) = encryptedCredential(request.credentialId)
        check(credential.endpoint == request.endpoint && credential.name == request.providerName) {
            "The provider changed after approval. Please approve the task again."
        }
        val key = decrypt(encrypted)
        val connection = (URL(request.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val requestBody = JSONObject()
                .put("model", request.model)
                .put("temperature", 0.2)
                .put("max_tokens", MAX_OUTPUT_TOKENS)
                .put(
                    "messages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("role", "system")
                                .put(
                                    "content",
                                    "You are a one-shot delegated assistant. Complete only the explicitly " +
                                        "approved task. Do not claim to use tools, run code, or change files.\n\n" +
                                        request.skillInstructions
                                )
                        )
                        .put(JSONObject().put("role", "user").put("content", task))
                )
            connection.outputStream.use { it.write(requestBody.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            require(status in 200..299) { "The ${credential.name} API returned HTTP $status." }
            val responseText = connection.inputStream.use { input ->
                val bytes = input.readBounded(MAX_RESPONSE_BYTES)
                bytes.toString(Charsets.UTF_8)
            }
            JSONObject(responseText)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .optString("content")
                .trim()
                .also { require(it.isNotBlank()) { "The delegated model returned an empty reply." } }
                .take(MAX_RESPONSE_CHARS)
        } finally {
            connection.disconnect()
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val packed = Base64.decode(value, Base64.NO_WRAP)
        require(packed.size > IV_BYTES) { "The saved API key is corrupted; please enter it again." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(GCM_TAG_BITS, packed.copyOfRange(0, IV_BYTES))
        )
        return cipher.doFinal(packed.copyOfRange(IV_BYTES, packed.size)).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
    }

    companion object {
        const val DEFAULT_NAME = "Mistral / compatible"
        const val DEFAULT_ENDPOINT = "https://api.mistral.ai/v1/chat/completions"
        const val MAX_TASK_CHARS = 4_000
        const val MAX_SKILL_CHARS = 24_000
        const val LEGACY_ID = "legacy_provider"
        private const val PREFS = "pocket_agent_provider"
        private const val KEY_NAME = "name"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_MODEL = "model"
        private const val KEY_ENCRYPTED_KEY = "encrypted_api_key"
        private const val KEY_CREDENTIALS = "credentials_v1"
        private const val KEY_LEGACY_ENABLED = "legacy_enabled"
        private const val KEY_ALIAS = "pocket_agent_provider_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val TIMEOUT_MILLIS = 60_000
        private const val MAX_OUTPUT_TOKENS = 1_200
        private const val MAX_RESPONSE_BYTES = 256 * 1024
        private const val MAX_RESPONSE_CHARS = 8_000

        fun validEndpoint(endpoint: String): Boolean = runCatching {
            val url = URL(endpoint.trim())
            url.protocol.equals("https", ignoreCase = true) &&
                url.userInfo == null &&
                url.host.isNotBlank() &&
                url.query == null &&
                url.ref == null &&
                url.path.endsWith("/chat/completions")
        }.getOrDefault(false)

        private fun java.io.InputStream.readBounded(limit: Int): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4_096)
            while (true) {
                val count = read(buffer)
                if (count < 0) break
                require(output.size() + count <= limit) { "The API response exceeds the allowed size." }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }
}

data class AgentSubtaskApproval(
    val id: String,
    val providerName: String,
    val task: String
)

object AgentSubtaskApprovalGate {
    private val pendingRequest = kotlinx.coroutines.flow.MutableStateFlow<AgentSubtaskApproval?>(null)
    private var activeApproval: Pair<String, kotlinx.coroutines.CompletableDeferred<Boolean>>? = null

    val pending: kotlinx.coroutines.flow.StateFlow<AgentSubtaskApproval?> = pendingRequest

    suspend fun request(providerName: String, task: String): Boolean {
        val (id, answer) = synchronized(this) {
            check(activeApproval == null) { "Another delegated task is awaiting your approval." }
            val requestId = java.util.UUID.randomUUID().toString()
            val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
            activeApproval = requestId to deferred
            pendingRequest.value = AgentSubtaskApproval(requestId, providerName, task)
            requestId to deferred
        }
        return try {
            answer.await()
        } finally {
            synchronized(this) {
                if (activeApproval?.first == id) {
                    activeApproval = null
                    pendingRequest.value = null
                }
            }
        }
    }

    fun respond(id: String, approved: Boolean) {
        synchronized(this) {
            val active = activeApproval ?: return
            if (active.first == id && active.second.complete(approved)) {
                pendingRequest.value = null
            }
        }
    }
}
