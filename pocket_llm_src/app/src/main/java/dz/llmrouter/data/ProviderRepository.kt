package dz.llmrouter.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import dz.llmrouter.agent.ProjectConfig

data class ApiKeyEntry(
    val id: String,
    val providerId: String,
    val key: String,
    val label: String,
    val enabled: Boolean = true,
    val status: String = "",
    val testedAt: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L,
    val cooldownUntil: Long = 0L,
    val requests: Int = 0,
    val successes: Int = 0,
    val failures: Int = 0,
    val tokens: Long = 0L,
    val latencySum: Long = 0L
)

data class RequestLog(
    val timestamp: Long,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val modelName: String,
    val success: Boolean,
    val latencyMs: Long,
    val message: String
)

data class ProviderHealth(
    val providerId: String,
    val name: String,
    val requests: Int,
    val successes: Int,
    val failures: Int,
    val tokens: Long,
    val avgLatencyMs: Long,
    val lastError: String,
    val lastUsedTs: Long,
    val cooldownRemainingSec: Long
)

class ProviderRepository(context: Context) {
    val projectConfig = ProjectConfig(context.applicationContext)
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "dz_llm_secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    private val logPrefs = context.getSharedPreferences("dz_llm_logs", Context.MODE_PRIVATE)
    private val statsPrefs = context.getSharedPreferences("dz_llm_stats", Context.MODE_PRIVATE)
    private val lock = Any()

    init { migrateLegacy() }

    private fun migrateLegacy() {
        synchronized(lock) {
            val existing = prefs.getString("keys_v2", null)
            if (!existing.isNullOrBlank() && existing != "[]") return
            val arr = JSONArray()
            val oldKeys = prefs.all.keys.filter { it.startsWith("key_") }
            for (k in oldKeys) {
                val pid = k.removePrefix("key_")
                val keyVal = prefs.getString(k, "") ?: ""
                val url = prefs.getString("url_$pid", null)
                if (keyVal.isBlank() && url.isNullOrBlank()) continue
                val e = ApiKeyEntry(
                    id = UUID.randomUUID().toString().take(12),
                    providerId = pid,
                    key = keyVal,
                    label = prefs.getString("label_$pid", "Clé $pid") ?: "Clé $pid",
                    enabled = prefs.getBoolean("enabled_$pid", true),
                    status = prefs.getString("status_$pid", "") ?: "",
                    testedAt = prefs.getString("tested_$pid", "") ?: "",
                    addedAt = System.currentTimeMillis()
                )
                arr.put(entryToJson(e))
            }
            prefs.edit().putString("keys_v2", arr.toString()).apply()
        }
    }

    private fun readKeysArray(): JSONArray = try {
        JSONArray(prefs.getString("keys_v2", "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }

    private fun writeKeysArray(arr: JSONArray) {
        prefs.edit().putString("keys_v2", arr.toString()).apply()
    }

    private fun entryToJson(e: ApiKeyEntry): JSONObject = JSONObject().apply {
        put("id", e.id); put("pid", e.providerId); put("key", e.key); put("label", e.label)
        put("enabled", e.enabled); put("status", e.status); put("testedAt", e.testedAt)
        put("addedAt", e.addedAt); put("lastUsedAt", e.lastUsedAt); put("cooldownUntil", e.cooldownUntil)
        put("req", e.requests); put("ok", e.successes); put("ko", e.failures)
        put("tok", e.tokens); put("latSum", e.latencySum)
    }

    private fun entryFromJson(o: JSONObject): ApiKeyEntry = ApiKeyEntry(
        id = o.optString("id"),
        providerId = o.optString("pid"),
        key = o.optString("key", ""),
        label = o.optString("label", ""),
        enabled = o.optBoolean("enabled", true),
        status = o.optString("status", ""),
        testedAt = o.optString("testedAt", ""),
        addedAt = o.optLong("addedAt", 0),
        lastUsedAt = o.optLong("lastUsedAt", 0),
        cooldownUntil = o.optLong("cooldownUntil", 0),
        requests = o.optInt("req", 0),
        successes = o.optInt("ok", 0),
        failures = o.optInt("ko", 0),
        tokens = o.optLong("tok", 0),
        latencySum = o.optLong("latSum", 0)
    )

    fun listKeys(providerId: String? = null): List<ApiKeyEntry> {
        synchronized(lock) {
            val arr = readKeysArray()
            val out = mutableListOf<ApiKeyEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val e = entryFromJson(o)
                if (providerId == null || e.providerId == providerId) out.add(e)
            }
            return out
        }
    }

    fun getKeyById(keyId: String): ApiKeyEntry? = listKeys().firstOrNull { it.id == keyId }

    fun addKey(providerId: String, key: String, label: String): ApiKeyEntry {
        synchronized(lock) {
            val arr = readKeysArray()
            val e = ApiKeyEntry(
                id = UUID.randomUUID().toString().take(12),
                providerId = providerId,
                key = key.trim(),
                label = label.trim().ifBlank { "Clé $providerId" }
            )
            arr.put(entryToJson(e))
            writeKeysArray(arr)
            return e
        }
    }

    fun updateKey(entry: ApiKeyEntry) {
        synchronized(lock) {
            val arr = readKeysArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") == entry.id) { arr.put(i, entryToJson(entry)); break }
            }
            writeKeysArray(arr)
        }
    }

    fun deleteKey(keyId: String) {
        synchronized(lock) {
            val arr = readKeysArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") != keyId) newArr.put(o)
            }
            writeKeysArray(newArr)
        }
    }

    fun setKeyEnabled(keyId: String, enabled: Boolean) {
        getKeyById(keyId)?.let { updateKey(it.copy(enabled = enabled)) }
    }

    fun setKeyTestResult(keyId: String, ok: Boolean, time: String) {
        getKeyById(keyId)?.let {
            updateKey(it.copy(status = if (ok) "SAINE" else "ERREUR", testedAt = time))
        }
    }

    fun resetKeyCooldown(keyId: String) {
        getKeyById(keyId)?.let { updateKey(it.copy(cooldownUntil = 0)) }
    }

    fun clearAllCooldowns() {
        synchronized(lock) {
            val arr = readKeysArray()
            val newArr = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                newArr.put(entryToJson(entryFromJson(o).copy(cooldownUntil = 0)))
            }
            writeKeysArray(newArr)
        }
    }

    fun recordKeySuccess(keyId: String, tokens: Int, latencyMs: Long) {
        val e = getKeyById(keyId) ?: return
        updateKey(e.copy(
            requests = e.requests + 1,
            successes = e.successes + 1,
            tokens = e.tokens + tokens,
            latencySum = e.latencySum + latencyMs,
            lastUsedAt = System.currentTimeMillis(),
            cooldownUntil = 0,
            status = "SAINE"
        ))
    }

    fun recordKeyFailure(keyId: String, code: Int, msg: String) {
        val e = getKeyById(keyId) ?: return
        val dur = when {
            code == 429 -> 60_000L
            code == 402 -> 3_600_000L
            code == 401 || code == 403 -> 1_800_000L
            code in 500..599 || code == 0 -> 15_000L
            code == 404 || code == 400 -> 0L
            else -> 5_000L
        }
        val newCooldown = if (dur > 0L) System.currentTimeMillis() + dur else e.cooldownUntil
        val newStatus = if (code == 401 || code == 403) "ERREUR" else e.status
        updateKey(e.copy(
            requests = e.requests + 1,
            failures = e.failures + 1,
            lastUsedAt = System.currentTimeMillis(),
            cooldownUntil = newCooldown,
            status = newStatus
        ))
    }

    fun cooldownRemainingSec(keyId: String): Long {
        val e = getKeyById(keyId) ?: return 0
        val rem = e.cooldownUntil - System.currentTimeMillis()
        return if (rem > 0) (rem + 999) / 1000 else 0
    }

    fun getActiveKeysForProvider(providerId: String): List<ApiKeyEntry> {
        val now = System.currentTimeMillis()
        return listKeys(providerId)
            .filter { it.enabled && it.cooldownUntil <= now }
            .sortedWith(compareByDescending<ApiKeyEntry> { it.successes }
                .thenBy { it.failures }
                .thenBy { it.addedAt })
    }

    fun getSoonestCooldownSec(providerId: String): Long {
        val now = System.currentTimeMillis()
        val cds = listKeys(providerId).filter { it.enabled && it.cooldownUntil > now }
        if (cds.isEmpty()) return 0
        return cds.minOf { (it.cooldownUntil - now + 999) / 1000 }
    }

    // Compat ancien écran Clés
    fun saveKey(providerId: String, apiKey: String, label: String, customBaseUrl: String? = null) {
        synchronized(lock) {
            val existing = listKeys(providerId)
            if (existing.isEmpty()) addKey(providerId, apiKey, label.ifBlank { "Clé $providerId" })
            else updateKey(existing.first().copy(key = apiKey.trim(), label = label.trim().ifBlank { existing.first().label }, enabled = true, status = "", testedAt = "", cooldownUntil = 0))
            if (!customBaseUrl.isNullOrBlank()) saveProviderCustomUrl(providerId, customBaseUrl)
        }
    }
    fun getKey(providerId: String): String? = listKeys(providerId).firstOrNull()?.key
    fun getLabel(providerId: String): String? = listKeys(providerId).firstOrNull()?.label
    fun removeKey(providerId: String) {
        synchronized(lock) {
            listKeys(providerId).map { it.id }.forEach { deleteKey(it) }
            prefs.edit().remove("url_$providerId").apply()
        }
    }
    fun saveProviderCustomUrl(providerId: String, url: String?) {
        prefs.edit().apply { if (url.isNullOrBlank()) remove("url_$providerId") else putString("url_$providerId", url) }.apply()
    }
    fun getCustomBaseUrl(providerId: String): String? = prefs.getString("url_$providerId", null)
    fun getProviderCustomUrl(providerId: String): String? = getCustomBaseUrl(providerId)
    fun isProviderEnabled(providerId: String): Boolean {
        val keys = listKeys(providerId)
        return keys.isEmpty() || keys.any { it.enabled }
    }
    fun setProviderEnabled(providerId: String, enabled: Boolean) { listKeys(providerId).forEach { updateKey(it.copy(enabled = enabled)) } }
    fun getTestStatus(providerId: String): String {
        val keys = listKeys(providerId)
        if (keys.isEmpty()) return ""
        return if (keys.any { it.status == "SAINE" }) "SAINE" else keys.first().status
    }
    fun getTestedAt(providerId: String): String = listKeys(providerId).firstOrNull()?.testedAt ?: ""
    fun setTestResult(providerId: String, ok: Boolean, time: String) { listKeys(providerId).firstOrNull()?.let { setKeyTestResult(it.id, ok, time) } }
    fun listConfiguredKeyedProviders(): List<String> = listKeys().map { it.providerId }.distinct()
    fun listConfiguredProviders(): List<String> {
        val set = listConfiguredKeyedProviders().toMutableSet()
        DefaultProviders.list.filter { !it.requiresKey && it.baseUrl.isNotBlank() }.forEach { set.add(it.id) }
        return set.toList()
    }

    fun maskKey(key: String?): String {
        if (key.isNullOrBlank()) return "sans clé"
        return if (key.length <= 4) "....$key" else "....${key.takeLast(4)}"
    }

    fun getSelectedModelId(): String = prefs.getString("selected_model", "auto") ?: "auto"
    fun setSelectedModelId(modelId: String) { prefs.edit().putString("selected_model", modelId).apply() }

    fun saveSyncedModels(providerId: String, models: List<String>) {
        val arr = JSONArray(); models.forEach { arr.put(it) }
        prefs.edit().putString("synced_$providerId", arr.toString()).apply()
    }
    fun getSyncedModels(providerId: String): List<String> {
        val raw = prefs.getString("synced_$providerId", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw); val out = mutableListOf<String>()
            for (i in 0 until arr.length()) { val s = arr.optString(i, ""); if (s.isNotBlank()) out.add(s) }
            out
        } catch (_: Exception) { emptyList() }
    }
    fun getAllSyncedModels(): List<AiModel> {
        val out = mutableListOf<AiModel>()
        for (pid in listConfiguredProviders()) getSyncedModels(pid).forEach { out.add(DefaultModels.dynamicModel(pid, it)) }
        return out.distinctBy { it.id }
    }
    fun getLastSyncTime(): String = prefs.getString("last_sync_time", "") ?: ""
    fun setLastSyncTime(time: String) { prefs.edit().putString("last_sync_time", time).apply() }

    fun exportConfig(): String {
        val keysArr = JSONArray()
        listKeys().forEach { keysArr.put(entryToJson(it)) }
        val root = JSONObject().apply {
            put("app", "FazilBnLLMAPI"); put("version", 2); put("keys", keysArr)
        }
        return root.toString(2)
    }

    fun importConfig(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("keys")
            if (arr != null) {
                val newArr = readKeysArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val e = entryFromJson(o)
                    if (newArr.toString().contains("\"id\":\"${e.id}\"")) continue
                    newArr.put(entryToJson(e))
                }
                writeKeysArray(newArr); true
            } else {
                val providers = root.optJSONObject("providers") ?: return false
                val it = providers.keys()
                while (it.hasNext()) {
                    val pid = it.next(); val o = providers.getJSONObject(pid)
                    addKey(pid, o.optString("key", ""), o.optString("label", "Clé $pid"))
                    if (o.optString("url", "").isNotBlank()) saveProviderCustomUrl(pid, o.optString("url"))
                }
                true
            }
        } catch (_: Exception) { false }
    }

    fun addLog(entry: RequestLog) {
        val arr = try { JSONArray(logPrefs.getString("logs", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val obj = JSONObject().apply {
            put("ts", entry.timestamp); put("pid", entry.providerId); put("pname", entry.providerName)
            put("mid", entry.modelId); put("mname", entry.modelName); put("ok", entry.success)
            put("lat", entry.latencyMs); put("msg", entry.message.take(200))
        }
        val newArr = JSONArray(); newArr.put(obj)
        val max = minOf(arr.length(), 49)
        for (i in 0 until max) newArr.put(arr.get(i))
        logPrefs.edit().putString("logs", newArr.toString()).apply()
    }

    fun getLogs(): List<RequestLog> {
        val result = mutableListOf<RequestLog>()
        try {
            val arr = JSONArray(logPrefs.getString("logs", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                result.add(RequestLog(
                    timestamp = o.optLong("ts"), providerId = o.optString("pid"),
                    providerName = o.optString("pname"), modelId = o.optString("mid"),
                    modelName = o.optString("mname"), success = o.optBoolean("ok"),
                    latencyMs = o.optLong("lat"), message = o.optString("msg")
                ))
            }
        } catch (_: Exception) {}
        return result
    }
    fun clearLogs() { logPrefs.edit().putString("logs", "[]").apply() }

    private fun loadStats(): JSONObject = try { JSONObject(statsPrefs.getString("stats", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
    private fun saveStats(o: JSONObject) { statsPrefs.edit().putString("stats", o.toString()).apply() }

    fun recordProviderSuccess(providerId: String, apiModelId: String, latencyMs: Long, tokens: Int) {
        synchronized(lock) {
            val stats = loadStats()
            val o = stats.optJSONObject(providerId) ?: JSONObject()
            o.put("req", o.optInt("req") + 1); o.put("ok", o.optInt("ok") + 1)
            o.put("tok", o.optLong("tok") + tokens); o.put("lat", o.optLong("lat") + latencyMs)
            o.put("lastTs", System.currentTimeMillis()); o.put("lastErr", "")
            stats.put(providerId, o); saveStats(stats)
        }
    }

    fun recordProviderFailure(providerId: String, apiModelId: String, errorCode: Int, message: String) {
        synchronized(lock) {
            val stats = loadStats()
            val o = stats.optJSONObject(providerId) ?: JSONObject()
            o.put("req", o.optInt("req") + 1); o.put("ko", o.optInt("ko") + 1)
            o.put("lastErr", message.take(200)); o.put("lastTs", System.currentTimeMillis())
            stats.put(providerId, o); saveStats(stats)
        }
    }

    fun clearCooldowns() { clearAllCooldowns() }
    fun resetStats() { statsPrefs.edit().remove("stats").apply() }

    fun getProviderHealthList(): List<ProviderHealth> {
        val stats = loadStats()
        return DefaultProviders.list.map { p ->
            val keys = listKeys(p.id)
            val req = keys.sumOf { it.requests }
            val ok = keys.sumOf { it.successes }
            val ko = keys.sumOf { it.failures }
            val tok = keys.sumOf { it.tokens }
            val lat = keys.sumOf { it.latencySum }
            val o = stats.optJSONObject(p.id)
            ProviderHealth(
                providerId = p.id, name = p.name,
                requests = req, successes = ok, failures = ko, tokens = tok,
                avgLatencyMs = if (req > 0) lat / req else 0,
                lastError = o?.optString("lastErr", "") ?: "",
                lastUsedTs = keys.maxOfOrNull { it.lastUsedAt } ?: 0,
                cooldownRemainingSec = keys.map { cooldownRemainingSec(it.id) }.maxOrNull() ?: 0
            )
        }.sortedWith(compareByDescending<ProviderHealth> { it.requests }.thenBy { it.name })
    }
}
