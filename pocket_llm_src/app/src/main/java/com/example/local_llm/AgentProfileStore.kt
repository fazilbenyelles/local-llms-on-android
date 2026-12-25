package com.example.local_llm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AgentProfile(
    val id: String,
    val name: String,
    val credentialId: String,
    val model: String,
    val skillIds: List<String>
)

class AgentProfileStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("pocket_agent_profiles", Context.MODE_PRIVATE)

    fun load(): List<AgentProfile> {
        val array = JSONArray(prefs.getString("profiles", "[]"))
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val skills = item.getJSONArray("skills")
            AgentProfile(
                item.getString("id"), item.getString("name"), item.getString("credential"),
                item.getString("model"), (0 until skills.length()).map(skills::getString)
            )
        }
    }

    fun save(id: String?, name: String, credentialId: String, model: String, skillIds: List<String>) {
        require(name.trim().length in 1..48) { "Agent names must contain 1 to 48 characters." }
        require(model.trim().length in 1..100) { "Enter a model identifier." }
        require(AgentProviderStore(app).credentials().any { it.id == credentialId && it.enabled }) {
            "Choose an enabled API key."
        }
        val skills = AgentSkillStore(app).load()
        require(skillIds.distinct().size == skillIds.size && skillIds.all { selected -> skills.any { it.id == selected } }) {
            "One of the selected skills no longer exists."
        }
        val selected = skills.filter { it.id in skillIds }
        require(selected.sumOf { it.name.length + it.instructions.length + 10 } <= AgentProviderStore.MAX_SKILL_CHARS) {
            "The selected skills are too large."
        }
        val existing = load()
        require(id == null || existing.any { it.id == id }) { "Agent not found." }
        val profile = AgentProfile(id ?: UUID.randomUUID().toString(), name.trim(), credentialId, model.trim(), skillIds)
        persist(if (id == null) existing + profile else existing.map { if (it.id == id) profile else it })
    }

    fun delete(id: String) {
        val existing = load()
        require(existing.any { it.id == id }) { "Agent not found." }
        persist(existing.filterNot { it.id == id })
    }

    fun prepareRequest(id: String, task: String): AgentRemoteRequest {
        val profile = load().firstOrNull { it.id == id } ?: error("Agent not found.")
        val credential = AgentProviderStore(app).credentials().firstOrNull { it.id == profile.credentialId }
            ?: error("This agent's API key no longer exists.")
        return buildRequest(profile, credential, AgentSkillStore(app).load(), task)
    }

    private fun persist(profiles: List<AgentProfile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(JSONObject().put("id", profile.id).put("name", profile.name)
                .put("credential", profile.credentialId).put("model", profile.model)
                .put("skills", JSONArray(profile.skillIds)))
        }
        check(prefs.edit().putString("profiles", array.toString()).commit()) { "Could not save agents." }
    }

    companion object {
        internal fun buildRequest(
            profile: AgentProfile,
            credential: AgentCredential,
            skills: List<AgentSkill>,
            task: String
        ): AgentRemoteRequest {
            require(profile.credentialId == credential.id) { "The assigned API key does not match." }
            require(credential.enabled) { "This agent's API key is disabled." }
            require(task.isNotBlank() && task.length <= AgentProviderStore.MAX_TASK_CHARS) { "Invalid subtask." }
            val byId = skills.associateBy(AgentSkill::id)
            val instructions = profile.skillIds.joinToString("\n\n") { skillId ->
                val skill = byId[skillId] ?: error("A skill assigned to this agent no longer exists.")
                "Skill: ${skill.name}\n${skill.instructions}"
            }
            require(instructions.length <= AgentProviderStore.MAX_SKILL_CHARS) { "The selected skills are too large." }
            return AgentRemoteRequest(
                credential.id, credential.name, credential.endpoint, profile.model, task, instructions
            )
        }
    }
}
