package dz.llmrouter.agent

import android.content.Context

class ProjectConfig(context: Context) {
    private val prefs = context.getSharedPreferences("project_config", Context.MODE_PRIVATE)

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
