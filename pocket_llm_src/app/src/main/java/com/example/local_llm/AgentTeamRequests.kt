package com.example.local_llm

internal data class AgentTeamRequest(
    val agentId: String,
    val agentName: String,
    val request: AgentRemoteRequest
)

internal suspend fun runApprovedAgentTeam(
    members: List<AgentTeamRequest>,
    approve: suspend (String) -> Boolean,
    execute: suspend (AgentRemoteRequest) -> String
): List<Result<String>>? {
    require(members.size in 2..4) { "Choose between two and four agents." }
    require(members.all { it.agentId.isNotBlank() } && members.map { it.agentId }.distinct().size == members.size) {
        "Each agent must be selected only once."
    }
    val approval = members.joinToString("\n\n---\n\n") {
        "${it.agentName}\n${it.request.approvalText()}"
    }
    if (!approve(approval)) return null
    return runAgentRequests(members.map(AgentTeamRequest::request), execute)
}
