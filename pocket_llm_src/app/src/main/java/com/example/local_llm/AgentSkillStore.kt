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

data class AgentSkillCatalogEntry(val name: String)

data class AgentSkillPreview(
    val name: String,
    val description: String,
    val license: String?,
    val instructions: String,
    val sourceUrl: String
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
        val parsed = AgentSkillDocumentParser.parse(content)
        val cleanName = name.trim()
        require(cleanName.length in 1..60) { "Skill names must contain 1 to 60 characters." }
        val instructions = parsed?.instructions ?: content
        require(instructions.length in 1..8_000) { "Imported skills must contain 1 to 8,000 characters." }
        val skill = AgentSkill(
            id = "imported_${java.util.UUID.randomUUID()}",
            name = cleanName,
            instructions = instructions,
            enabled = false,
            sourceUrl = url
        )
        saveCustom(load().filterNot(AgentSkill::builtIn) + skill)
        return skill
    }

    suspend fun catalogEntries(): List<AgentSkillCatalogEntry> =
        AgentSkillCatalogClient.catalogEntries()

    suspend fun previewCatalogSkill(entry: AgentSkillCatalogEntry): AgentSkillPreview {
        require(entry.name.matches(CATALOG_SKILL_NAME)) { "Invalid catalog skill name." }
        val url = "$CATALOG_SKILL_BASE/${entry.name}/SKILL.md"
        val document = AgentSkillDocumentParser.parse(AgentSkillCatalogClient.fetch(url))
            ?: error("This catalog entry is not a valid Agent Skill document.")
        require(document.name == entry.name) {
            "The skill name in its metadata does not match the catalog entry."
        }
        require(document.instructions.length in 1..8_000) {
            "Imported skills must contain 1 to 8,000 characters."
        }
        return AgentSkillPreview(
            name = document.name,
            description = document.description,
            license = document.license,
            instructions = document.instructions,
            sourceUrl = url
        )
    }

    fun installCatalogSkill(preview: AgentSkillPreview): AgentSkill {
        require(preview.name.matches(CATALOG_SKILL_NAME)) { "Invalid skill name." }
        require(preview.sourceUrl == "$CATALOG_SKILL_BASE/${preview.name}/SKILL.md") {
            "Catalog skills must use their verified source URL."
        }
        require(preview.instructions.length in 1..8_000) {
            "Imported skills must contain 1 to 8,000 characters."
        }
        val skill = AgentSkill(
            id = "imported_${java.util.UUID.randomUUID()}",
            name = preview.name,
            instructions = preview.instructions,
            enabled = false,
            sourceUrl = preview.sourceUrl
        )
        saveCustom(load().filterNot(AgentSkill::builtIn) + skill)
        return skill
    }

    suspend fun refresh(id: String): AgentSkill {
        val skill = load().firstOrNull { it.id == id && it.sourceUrl != null }
            ?: error("This skill has no refreshable source URL.")
        val sourceUrl = requireNotNull(skill.sourceUrl)
        val content = AgentSkillCatalogClient.fetch(sourceUrl)
        val refreshed = skill.copy(
            instructions = AgentSkillDocumentParser.parse(content)?.instructions ?: content
        )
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

    internal data class ParsedAgentSkillDocument(
        val name: String,
        val description: String,
        val license: String?,
        val instructions: String
    )

    internal object AgentSkillDocumentParser {
        fun parse(content: String): ParsedAgentSkillDocument? {
            val lines = content.trimStart().lines()
            if (lines.firstOrNull()?.trim() != "---") return null
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" }
            require(end >= 0) { "The Agent Skill frontmatter is not closed." }
            val metadataLines = lines.subList(1, end + 1)
            val metadata = mutableMapOf<String, String>()
            var index = 0
            while (index < metadataLines.size) {
                val line = metadataLines[index]
                val field = FRONTMATTER_FIELD.matchEntire(line)
                if (field == null) {
                    index++
                    continue
                }
                val key = field.groupValues[1]
                val rawValue = field.groupValues[2].trim()
                if (rawValue.matches(Regex("[|>][+-]?"))) {
                    val block = mutableListOf<String>()
                    index++
                    while (index < metadataLines.size &&
                        (metadataLines[index].isBlank() || metadataLines[index].firstOrNull()?.isWhitespace() == true)
                    ) {
                        block += metadataLines[index].trim()
                        index++
                    }
                    metadata[key] = if (rawValue.startsWith("|")) block.joinToString("\n").trim()
                    else block.joinToString(" ").trim()
                    continue
                }
                metadata[key] = parseScalar(rawValue)
                index++
            }

            val name = metadata["name"]?.trim().orEmpty()
            val description = metadata["description"]?.trim().orEmpty()
            require(
                name.length in 1..64 &&
                    name.all { it == '-' || it.isDigit() || it.isLetter() && it.isLowerCase() } &&
                    !name.startsWith('-') &&
                    !name.endsWith('-') &&
                    "--" !in name
            ) { "The Agent Skill name must be lowercase alphanumeric words separated by single hyphens." }
            require(description.length in 1..1_024) {
                "Agent Skill descriptions must contain 1 to 1,024 characters."
            }
            val instructions = lines.drop(end + 2).joinToString("\n").trim()
            require(instructions.isNotBlank()) { "The Agent Skill instructions are empty." }
            return ParsedAgentSkillDocument(
                name = name,
                description = description,
                license = metadata["license"]?.trim()?.takeIf(String::isNotEmpty),
                instructions = instructions
            )
        }

        private fun parseScalar(value: String): String {
            if (value.length >= 2 && value.first() == '\'' && value.last() == '\'') {
                return value.substring(1, value.lastIndex).replace("''", "'")
            }
            if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
                return value.substring(1, value.lastIndex)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\n", "\n")
            }
            return value.substringBefore(" #").trim()
        }

        private val FRONTMATTER_FIELD = Regex("^([A-Za-z][A-Za-z0-9_-]*):[ \\t]*(.*)$")
    }

    private object AgentSkillCatalogClient {
        suspend fun catalogEntries(): List<AgentSkillCatalogEntry> {
            val response = fetch(CATALOG_API_URL, maxBytes = MAX_CATALOG_BYTES)
            val items = JSONArray(response)
            return (0 until items.length())
                .mapNotNull { index ->
                    val item = items.optJSONObject(index) ?: return@mapNotNull null
                    val name = item.optString("name")
                    if (item.optString("type") == "dir" && name.matches(CATALOG_SKILL_NAME)) {
                        AgentSkillCatalogEntry(name)
                    } else {
                        null
                    }
                }
                .sortedBy(AgentSkillCatalogEntry::name)
        }

        suspend fun fetch(rawUrl: String, maxBytes: Int = MAX_CONTENT_BYTES): String =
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
                                require(output.size() + count <= maxBytes) {
                                    "The downloaded file exceeds the allowed size."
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
        private const val MAX_CATALOG_BYTES = 128_000
        private const val TIMEOUT_MILLIS = 10_000
        private const val CATALOG_API_URL =
            "https://api.github.com/repos/anthropics/skills/contents/skills"
    }

    companion object {
        private const val PREFS = "pocket_agent_skills"
        private const val KEY_CUSTOM = "custom_skills"
        private const val KEY_DISABLED = "disabled_built_in_skills"
        private const val CATALOG_SKILL_BASE =
            "https://raw.githubusercontent.com/anthropics/skills/main/skills"
        private val CATALOG_SKILL_NAME = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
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
                "Help design, explain, and review code. Create workspace files only with the available tool and user approval; do not claim to run commands or compile projects.",
                builtIn = true
            )
        )
        private val BUILT_IN_IDS = builtInSkills.map(AgentSkill::id).toSet()
    }
}
