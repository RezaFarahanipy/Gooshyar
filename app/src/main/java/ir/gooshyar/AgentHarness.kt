package ir.gooshyar

import org.json.JSONArray
import org.json.JSONObject

data class AgentCall(val agent: String, val action: String, val parameters: JSONObject)
data class AgentPlan(val type: String, val response: String, val actions: List<AgentCall>)

object AgentHarness {
    private val allowedAgents = setOf("conversation", "alarm", "reminder", "weather", "price", "search", "music", "device", "contacts", "messaging", "navigation", "notes", "tasks", "memory")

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
                            AgentCall(agent, action, parameters).also { require(isValidCall(it)) }
                        }
                        AgentPlan("action_plan", response, actions)
                    } else {
                        val agent = root.optString("agent", root.optString("command_type")).lowercase().trim()
                        val action = root.optString("action", root.optString("operation")).lowercase().trim()
                        require(agent in allowedAgents && action.isNotBlank())
                        val parameters = root.optJSONObject("parameters") ?: JSONObject()
                        if (parameters.length() == 0) copyParameters(root, parameters)
                        val call = AgentCall(agent, action, parameters)
                        require(isValidCall(call))
                        AgentPlan("action_plan", response, listOf(call))
                    }
                }
                in allowedAgents -> {
                    val action = root.optString("action", root.optString("operation")).lowercase().trim()
                    require(action.isNotBlank())
                    val parameters = root.optJSONObject("parameters") ?: JSONObject()
                    if (parameters.length() == 0) copyParameters(root, parameters)
                    val call = AgentCall(type, action, parameters)
                    require(isValidCall(call))
                    AgentPlan("action_plan", response, listOf(call))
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
        val excluded = setOf("type", "agent", "action", "response", "parameters")
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in excluded) target.put(key, source.get(key))
        }
    }

    private fun isValidCall(call: AgentCall): Boolean {
        val p = call.parameters
        fun has(vararg keys: String) = keys.any { p.has(it) && p.optString(it).isNotBlank() }
        val allowed = when (call.agent) {
            "conversation" -> setOf("say", "speak", "answer")
            "alarm" -> setOf("create", "set", "timer")
            "reminder" -> setOf("create", "add")
            "weather" -> setOf("forecast", "get", "report")
            "price" -> setOf("get_price", "get", "lookup")
            "search" -> setOf("web_summary", "search", "lookup")
            "music" -> setOf("play", "play_local", "search_web")
            "device" -> setOf("execute", "set", "toggle")
            "contacts" -> setOf("call", "call_last", "find", "lookup", "get_number")
            "messaging" -> setOf("send_sms", "send_telegram", "send_whatsapp", "send_rubika", "send_bale", "read_sms")
            "navigation" -> setOf("route", "navigate")
            "notes" -> setOf("create", "add", "save", "list", "read")
            "tasks" -> setOf("create", "add", "list", "complete", "done", "delete", "remove", "reschedule", "move", "report")
            "memory" -> setOf("remember", "save", "recall", "list", "forget", "delete")
            else -> emptySet()
        }
        if (call.action !in allowed) return false
        val required = when (call.agent to call.action) {
            "conversation" to "say", "conversation" to "speak", "conversation" to "answer" -> has("text", "response")
            "alarm" to "create", "alarm" to "set" -> has("time")
            "alarm" to "timer" -> has("duration")
            "reminder" to "create", "reminder" to "add" -> has("title")
            "search" to "web_summary", "search" to "search", "search" to "lookup" -> has("query")
            "music" to "play", "music" to "play_local", "music" to "search_web" -> has("query", "title")
            "device" to "execute", "device" to "set", "device" to "toggle" -> has("target", "command")
            "contacts" to "call", "contacts" to "find", "contacts" to "lookup", "contacts" to "get_number" -> has("name")
            "messaging" to "send_sms", "messaging" to "send_telegram", "messaging" to "send_whatsapp",
            "messaging" to "send_rubika", "messaging" to "send_bale" -> has("name") && has("message")
            "navigation" to "route", "navigation" to "navigate" -> has("destination")
            "notes" to "create", "notes" to "add", "notes" to "save" -> has("text", "content")
            "tasks" to "create", "tasks" to "add" -> has("title")
            "tasks" to "complete", "tasks" to "done", "tasks" to "delete", "tasks" to "remove" -> has("title", "query")
            "tasks" to "reschedule", "tasks" to "move" -> has("title", "query") && has("date") && has("time")
            "memory" to "remember", "memory" to "save" -> has("text", "fact")
            "memory" to "forget", "memory" to "delete" -> has("query", "text")
            else -> true
        }
        if (!required) return false
        if (call.agent == "device") {
            val target = p.optString("target", p.optString("command")).lowercase()
            if (target == "open_app" && !has("app", "name")) return false
            if (target == "world_time" && !has("city")) return false
        }
        if (call.agent == "tasks" && call.action in setOf("reschedule", "move") && !has("time")) return false
        val keys = p.keys()
        while (keys.hasNext()) {
            val value = p.opt(keys.next())
            if (value is String && value.length > 4000) return false
        }
        return true
    }


}
