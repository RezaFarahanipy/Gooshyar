package ir.gooshyar

import org.json.JSONArray
import org.json.JSONObject

data class AgentCall(val agent: String, val action: String, val parameters: JSONObject)
data class AgentPlan(val type: String, val response: String, val actions: List<AgentCall>)

object AgentHarness {
    private val allowedAgents = setOf("conversation", "alarm", "reminder", "weather", "price", "search", "music", "device", "contacts", "messaging", "navigation", "notes")

    fun parse(raw: String): AgentPlan? {
        val json = extractJsonObject(raw) ?: return null
        return runCatching {
            val root = JSONObject(json)
            val type = root.optString("type", root.optString("intent", root.optString("agent"))).lowercase().trim()
            val response = root.optString("response",
                root.optString("answer", root.optString("message", root.optString("text"))))
            when (type) {
                "chat", "conversation", "answer" ->
                    AgentPlan("chat", response, emptyList())
                "clarify", "clarification", "ask" ->
                    AgentPlan("clarify", response, emptyList())
                "action", "command", "action_plan", "plan" -> {
                    val source = root.optJSONArray("actions")
                    if (source != null) {
                        require(source.length() in 1..8)
                        val actions = (0 until source.length()).map { index ->
                            val item = source.getJSONObject(index)
                            val agent = item.optString("agent",
                                item.optString("type", item.optString("intent"))).lowercase().trim()
                            val action = item.optString("action", item.optString("operation")).lowercase().trim()
                            require(agent in allowedAgents && action.isNotBlank())
                            val parameters = item.optJSONObject("parameters") ?: JSONObject()
                            if (parameters.length() == 0) copyParameters(item, parameters)
                            AgentCall(agent, action, parameters)
                        }
                        AgentPlan("action_plan", response, actions)
                    } else {
                        val agent = root.optString("agent", root.optString("command_type")).lowercase().trim()
                        val action = root.optString("action", root.optString("operation")).lowercase().trim()
                        require(agent in allowedAgents && action.isNotBlank())
                        val parameters = root.optJSONObject("parameters") ?: JSONObject()
                        if (parameters.length() == 0) copyParameters(root, parameters)
                        AgentPlan("action_plan", response, listOf(AgentCall(agent, action, parameters)))
                    }
                }
                in allowedAgents -> {
                    val action = root.optString("action", root.optString("operation")).lowercase().trim()
                    require(action.isNotBlank())
                    val parameters = root.optJSONObject("parameters") ?: JSONObject()
                    if (parameters.length() == 0) copyParameters(root, parameters)
                    AgentPlan("action_plan", response, listOf(AgentCall(type, action, parameters)))
                }
                else -> null
            }
        }.getOrNull()
    }

    /** Returns a useful natural-language field from JSON when the model uses a chat schema alias. */
    fun extractText(raw: String): String? = runCatching {
        val root = JSONObject(extractJsonObject(raw) ?: return null)
        listOf("response", "answer", "message", "text").firstNotNullOfOrNull { key ->
            root.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
        }
    }.getOrNull()

    private fun extractJsonObject(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var quoted = false
        var escaped = false
        var finish = -1
        for (i in start until cleaned.length) {
            val ch = cleaned[i]
            if (quoted) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') quoted = false
            } else {
                when (ch) {
                    '"' -> quoted = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) { finish = i; break }
                    }
                }
            }
        }
        if (finish < 0) return null
        return cleaned.substring(start, finish + 1)
            .replace(Regex(",\\s*([}\\]])"), "$1")
    }
    private fun copyParameters(source: JSONObject, target: JSONObject) {
        val excluded = setOf("type", "agent", "action", "response", "message", "parameters")
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in excluded) target.put(key, source.get(key))
        }
    }

}
