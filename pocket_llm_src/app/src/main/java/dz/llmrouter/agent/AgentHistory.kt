package dz.llmrouter.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class AgentSession(
    val id: String,
    val title: String,
    val goal: String,
    val modelId: String,
    val createdAt: Long,
    val updatedAt: Long,
    val status: String,
    val eventCount: Int
)

data class AgentEvent(
    val sessionId: String,
    val index: Int,
    val role: String,
    val title: String,
    val content: String,
    val meta: String? = null,
    val ts: Long = System.currentTimeMillis()
)

class AgentHistory(context: Context) {
    private val dir = File(context.filesDir, "agent_sessions").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val lock = Any()

    private fun readIndex(): JSONArray =
        try { JSONArray(indexFile.readText()) } catch (_: Exception) { JSONArray() }

    private fun writeIndex(arr: JSONArray) {
        indexFile.writeText(arr.toString())
    }

    private fun summaryJson(s: AgentSession): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("title", s.title)
        put("goal", s.goal)
        put("modelId", s.modelId)
        put("createdAt", s.createdAt)
        put("updatedAt", s.updatedAt)
        put("status", s.status)
        put("eventCount", s.eventCount)
    }

    private fun sessionFromJson(o: JSONObject): AgentSession = AgentSession(
        id = o.optString("id"),
        title = o.optString("title", "Session"),
        goal = o.optString("goal", ""),
        modelId = o.optString("modelId", "auto"),
        createdAt = o.optLong("createdAt", 0),
        updatedAt = o.optLong("updatedAt", 0),
        status = o.optString("status", "done"),
        eventCount = o.optInt("eventCount", 0)
    )

    private fun eventToJson(e: AgentEvent): JSONObject = JSONObject().apply {
        put("sessionId", e.sessionId)
        put("index", e.index)
        put("role", e.role)
        put("title", e.title)
        put("content", e.content)
        put("meta", e.meta ?: "")
        put("ts", e.ts)
    }

    private fun eventFromJson(o: JSONObject): AgentEvent = AgentEvent(
        sessionId = o.optString("sessionId"),
        index = o.optInt("index"),
        role = o.optString("role"),
        title = o.optString("title"),
        content = o.optString("content"),
        meta = o.optString("meta").ifBlank { null },
        ts = o.optLong("ts")
    )

    private fun sessionFile(id: String) = File(dir, "$id.json")

    private fun writeSession(session: AgentSession, events: List<AgentEvent>) {
        val root = JSONObject().apply {
            put("session", summaryJson(session))
            put("events", JSONArray().apply { events.forEach { put(eventToJson(it)) } })
        }
        sessionFile(session.id).writeText(root.toString())
    }

    private fun readSessionFile(id: String): Pair<AgentSession, List<AgentEvent>>? {
        val f = sessionFile(id)
        if (!f.exists()) return null
        return try {
            val root = JSONObject(f.readText())
            val s = sessionFromJson(root.getJSONObject("session"))
            val arr = root.optJSONArray("events") ?: JSONArray()
            val list = mutableListOf<AgentEvent>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(eventFromJson(it)) }
            }
            s to list
        } catch (_: Exception) {
            null
        }
    }

    private fun updateIndexSummary(session: AgentSession) {
        val idx = readIndex()
        var replaced = false
        for (i in 0 until idx.length()) {
            val o = idx.optJSONObject(i) ?: continue
            if (o.optString("id") == session.id) {
                idx.put(i, summaryJson(session))
                replaced = true
                break
            }
        }
        if (!replaced) idx.put(summaryJson(session))
        writeIndex(idx)
    }

    fun createSession(goal: String, modelId: String): AgentSession {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString().replace("-", "").take(12)
            val title = goal.trim().replace("\n", " ").take(60).ifBlank { "Session sans titre" }
            val s = AgentSession(id, title, goal.trim(), modelId, now, now, "running", 0)
            writeSession(s, emptyList())
            updateIndexSummary(s)
            return s
        }
    }

    fun appendEvent(
        sessionId: String,
        role: String,
        title: String,
        content: String,
        meta: String?
    ): AgentEvent {
        synchronized(lock) {
            val loaded = readSessionFile(sessionId)
            val session = loaded?.first
                ?: AgentSession(sessionId, "Session", "", "", System.currentTimeMillis(), System.currentTimeMillis(), "running", 0)
            val events = (loaded?.second ?: emptyList()).toMutableList()
            val now = System.currentTimeMillis()
            val ev = AgentEvent(sessionId, events.size, role, title, content, meta, now)
            events.add(ev)

            if (events.size > 320) {
                val keepFirst = events.take(2)
                val tail = events.takeLast(300)
                events.clear()
                events.addAll(keepFirst)
                events.addAll(tail)
                for (i in events.indices) {
                    val e = events[i]
                    events[i] = e.copy(index = i)
                }
            }

            val updated = session.copy(updatedAt = now, eventCount = events.size)
            writeSession(updated, events)
            updateIndexSummary(updated)
            return ev
        }
    }

    fun setStatus(sessionId: String, status: String) {
        synchronized(lock) {
            val loaded = readSessionFile(sessionId) ?: return
            val updated = loaded.first.copy(status = status, updatedAt = System.currentTimeMillis())
            writeSession(updated, loaded.second)
            updateIndexSummary(updated)
        }
    }

    fun renameSession(sessionId: String, title: String) {
        synchronized(lock) {
            val loaded = readSessionFile(sessionId) ?: return
            val updated = loaded.first.copy(title = title.take(80), updatedAt = System.currentTimeMillis())
            writeSession(updated, loaded.second)
            updateIndexSummary(updated)
        }
    }

    fun listSessions(): List<AgentSession> {
        synchronized(lock) {
            val idx = readIndex()
            val out = mutableListOf<AgentSession>()
            for (i in 0 until idx.length()) {
                idx.optJSONObject(i)?.let { out.add(sessionFromJson(it)) }
            }
            return out.sortedByDescending { it.updatedAt }
        }
    }

    fun loadSession(sessionId: String): Pair<AgentSession, List<AgentEvent>>? {
        synchronized(lock) { return readSessionFile(sessionId) }
    }

    fun deleteSession(sessionId: String) {
        synchronized(lock) {
            sessionFile(sessionId).delete()
            val idx = readIndex()
            val newArr = JSONArray()
            for (i in 0 until idx.length()) {
                val o = idx.optJSONObject(i) ?: continue
                if (o.optString("id") != sessionId) newArr.put(o)
            }
            writeIndex(newArr)
        }
    }

    fun exportSession(sessionId: String): String {
        synchronized(lock) {
            val loaded = readSessionFile(sessionId) ?: return "Session introuvable"
            val sb = StringBuilder()
            sb.appendLine("FazilBnLLMAPI — Session ${loaded.first.id}")
            sb.appendLine("Titre: ${loaded.first.title}")
            sb.appendLine("Modèle: ${loaded.first.modelId}")
            sb.appendLine("Statut: ${loaded.first.status}")
            sb.appendLine("Objectif: ${loaded.first.goal}")
            sb.appendLine("—".repeat(20))
            loaded.second.forEach { e ->
                sb.appendLine("[${e.index}] ${e.role.uppercase()} — ${e.title}" + (e.meta?.let { " ($it)" } ?: ""))
                sb.appendLine(e.content)
                sb.appendLine()
            }
            return sb.toString()
        }
    }
}
