package dz.llmrouter.agent

import android.content.Context
import com.example.local_llm.LanServerStateStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

enum class LocalRoutingMode(val id: String, val title: String) {
    HYBRID("hybrid", "Hybride (cloud puis local)"),
    LOCAL_FIRST("local_first", "Local d'abord"),
    OFFLINE_ONLY("offline_only", "Hors-ligne uniquement");

    companion object {
        fun fromId(id: String): LocalRoutingMode = entries.firstOrNull { it.id == id } ?: HYBRID
    }
}

class ProjectConfig(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("project_config", Context.MODE_PRIVATE)
    private val secrets by lazy {
        EncryptedSharedPreferences.create(
            appContext,
            "agent_studio_secrets",
            MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var localHost: String
        get() = prefs.getString("local_host", "127.0.0.1") ?: "127.0.0.1"
        set(value) {
            require(value.matches(Regex("[A-Za-z0-9.-]{1,253}"))) { "Hôte local invalide." }
            prefs.edit().putString("local_host", value).apply()
        }

    var localPort: Int
        get() = prefs.getInt("local_port", 8080)
        set(value) { require(value in 1..65535); prefs.edit().putInt("local_port", value).apply() }

    var localPassword: String
        get() = secrets.getString("local_password", "") ?: ""
        set(value) { secrets.edit().putString("local_password", value).apply() }

    var localApiToken: String
        get() = secrets.getString("local_api_token", "") ?: ""
        set(value) { secrets.edit().putString("local_api_token", value).apply() }

    var localRoutingMode: LocalRoutingMode
        get() = LocalRoutingMode.fromId(prefs.getString("local_routing", "hybrid") ?: "hybrid")
        set(value) { prefs.edit().putString("local_routing", value.id).apply() }

    fun localBaseUrl(): String = "http://$localHost:$localPort/v1"
    fun isLocalConfigured(): Boolean = localPassword.isNotBlank()

    fun syncFromPocketPrefs() {
        if (localPassword.isBlank()) {
            LanServerStateStore.getPassword(appContext)?.takeIf(String::isNotBlank)?.let { localPassword = it }
        }
    }

    var workMode: WorkMode
        get() = WorkMode.fromId(prefs.getString("work_mode", "auto") ?: "auto")
        set(v) = prefs.edit().putString("work_mode", v.id).apply()

    var projectType: ProjectType
        get() = ProjectType.fromId(prefs.getString("project_type", "unknown") ?: "unknown")
        set(v) = prefs.edit().putString("project_type", v.id).apply()

    var projectName: String
        get() = prefs.getString("project_name", "mon-projet") ?: "mon-projet"
        set(v) = prefs.edit().putString("project_name", v).apply()

    var githubToken: String
        get() = prefs.getString("github_token", "") ?: ""
        set(v) = prefs.edit().putString("github_token", v).apply()

    var githubUser: String
        get() = prefs.getString("github_user", "") ?: ""
        set(v) = prefs.edit().putString("github_user", v).apply()

    var githubRepo: String
        get() = prefs.getString("github_repo", "") ?: ""
        set(v) = prefs.edit().putString("github_repo", v).apply()

    fun hasGithubToken(): Boolean = githubToken.isNotBlank()
}
