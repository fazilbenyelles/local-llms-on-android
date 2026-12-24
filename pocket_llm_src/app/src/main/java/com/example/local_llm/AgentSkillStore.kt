package com.example.local_llm

import android.content.Context
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class AgentSkill(
    val id: String,
    val name: String,
    val instructions: String,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val sourceUrl: String? = null
)

class AgentSkillStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): List<AgentSkill> {
        val custom = runCatching {
            val saved = JSONArray(prefs.getString(KEY_CUSTOM, "[]"))
            (0 until saved.length()).map { index ->
                val skill = saved.getJSONObject(index)
                AgentSkill(
                    id = skill.getString("id"),
                    name = skill.getString("name"),
                    instructions = skill.getString("instructions"),
                    enabled = skill.optBoolean("enabled", true),
                    sourceUrl = skill.optString("sourceUrl").takeIf(String::isNotBlank)
                )
            }
        }.getOrElse { emptyList() }
        val disabled = runCatching {
            JSONArray(prefs.getString(KEY_DISABLED, "[]"))
                .let { array -> (0 until array.length()).map(array::getString).toSet() }
        }.getOrElse { emptySet() }
        return builtInSkills.map { it.copy(enabled = it.id !in disabled) } + custom
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val disabled = load().filter { it.builtIn && !it.enabled }.map(AgentSkill::id).toMutableSet()
        if (id in BUILT_IN_IDS) {
            if (enabled) disabled.remove(id) else disabled.add(id)
            prefs.edit().putString(KEY_DISABLED, JSONArray(disabled.toList()).toString()).apply()
            return
        }
        val custom = load().filterNot(AgentSkill::builtIn)
        saveCustom(custom.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun add(name: String, instructions: String): AgentSkill {
        val cleanName = name.trim()
        val cleanInstructions = instructions.trim()
        require(cleanName.length in 1..60) { "Skill names must contain 1 to 60 characters." }
        require(cleanInstructions.length in 1..4_000) { "Skill instructions must contain 1 to 4,000 characters." }
        val skill = AgentSkill(
            id = "custom_${java.util.UUID.randomUUID()}",
            name = cleanName,
            instructions = cleanInstructions
        )
        saveCustom(load().filterNot(AgentSkill::builtIn) + skill)
        return skill
    }

    fun remove(id: String) {
        require(id !in BUILT_IN_IDS) { "Built-in skills cannot be removed." }
        saveCustom(load().filterNot { it.builtIn || it.id == id })
    }

    suspend fun importFromUrl(name: String, url: String): AgentSkill {
        val content = AgentSkillCatalogClient.fetch(url)
        val cleanName = name.trim()
        require(cleanName.length in 1..60) { "Skill names must contain 1 to 60 characters." }
        require(content.length in 1..8_000) { "Imported skills must contain 1 to 8,000 characters." }
        val skill = AgentSkill(
            id = "imported_${java.util.UUID.randomUUID()}",
            name = cleanName,
            instructions = content,
            sourceUrl = url
        )
        saveCustom(load().filterNot(AgentSkill::builtIn) + skill)
        return skill
    }

    suspend fun refresh(id: String): AgentSkill {
        val skill = load().firstOrNull { it.id == id && it.sourceUrl != null }
            ?: error("This skill has no refreshable source URL.")
        val sourceUrl = requireNotNull(skill.sourceUrl)
        val refreshed = skill.copy(instructions = AgentSkillCatalogClient.fetch(sourceUrl))
        require(refreshed.instructions.length <= 8_000) { "Imported skills must contain at most 8,000 characters." }
        saveCustom(load().filterNot(AgentSkill::builtIn).map { if (it.id == id) refreshed else it })
        return refreshed
    }

    fun enabledInstructions(): String = load()
        .filter(AgentSkill::enabled)
        .joinToString("\n\n") { "Skill: ${it.name}\n${it.instructions}" }

    private fun saveCustom(skills: List<AgentSkill>) {
        val json = JSONArray()
        skills.forEach { skill ->
            json.put(
                JSONObject()
                    .put("id", skill.id)
                    .put("name", skill.name)
                    .put("instructions", skill.instructions)
                    .put("enabled", skill.enabled)
                    .put("sourceUrl", skill.sourceUrl)
            )
        }
        prefs.edit().putString(KEY_CUSTOM, json.toString()).apply()
    }

    private object AgentSkillCatalogClient {
        suspend fun fetch(rawUrl: String): String =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var url = java.net.URL(rawUrl.trim())
                repeat(MAX_REDIRECTS + 1) { redirect ->
                    require(
                        url.protocol.equals("https", ignoreCase = true) &&
                            url.userInfo == null &&
                            url.query == null &&
                            url.ref == null
                    ) {
                        "Skills must use HTTPS and cannot include credentials, query parameters, or fragments."
                    }
                    val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = TIMEOUT_MILLIS
                        readTimeout = TIMEOUT_MILLIS
                        instanceFollowRedirects = false
                        setRequestProperty("Accept", "text/markdown, text/plain, application/octet-stream")
                        setRequestProperty("User-Agent", "PocketLLM-AgentSkills/1.0")
                    }
                    try {
                        val status = connection.responseCode
                        if (status in 300..399) {
                            require(redirect < MAX_REDIRECTS) { "The skill URL redirected too many times." }
                            val location = connection.getHeaderField("Location")
                                ?: error("The skill server returned an invalid redirect.")
                            url = java.net.URL(url, location)
                            return@repeat
                        }
                        require(status == java.net.HttpURLConnection.HTTP_OK) {
                            "The skill download failed with HTTP $status."
                        }
                        val mediaType = connection.contentType.orEmpty().substringBefore(';').trim()
                        require(mediaType != "text/html") {
                            "Open a raw Markdown or plain-text skill URL, not a web page."
                        }
                        val content = connection.inputStream.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(1_024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(output.size() + count <= MAX_CONTENT_BYTES) {
                                    "The skill file exceeds 8,000 bytes."
                                }
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray().toString(Charsets.UTF_8)
                        }.trim()
                        require(content.isNotBlank()) { "The downloaded skill is empty." }
                        return@withContext content
                    } finally {
                        connection.disconnect()
                    }
                }
                error("The skill could not be downloaded.")
            }

        private const val MAX_REDIRECTS = 3
        private const val MAX_CONTENT_BYTES = 8_000
        private const val TIMEOUT_MILLIS = 10_000
    }

    companion object {
        private const val PREFS = "pocket_agent_skills"
        private const val KEY_CUSTOM = "custom_skills"
        private const val KEY_DISABLED = "disabled_built_in_skills"
        private val builtInSkills = listOf(
            AgentSkill(
                "multi_step_planning",
                "Multi-step planning",
                "Break complex requests into ordered, verifiable steps. Use available tools when they add evidence, then summarize what was and was not completed.",
                builtIn = true
            ),
            AgentSkill(
                "document_analysis",
                "Document analysis",
                "When a document is attached, search its relevant passages and cite their page or section labels. Do not invent evidence.",
                builtIn = true
            ),
            AgentSkill(
                "coding_assistance",
                "Coding assistance",
                "Help design, explain, and review code supplied in the conversation. Do not claim to edit files, run commands, or compile projects.",
                builtIn = true
            )
        )
        private val BUILT_IN_IDS = builtInSkills.map(AgentSkill::id).toSet()
    }
}
