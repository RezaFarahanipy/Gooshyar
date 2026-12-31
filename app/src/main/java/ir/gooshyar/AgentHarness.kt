package ir.gooshyar

import org.json.JSONArray
import org.json.JSONObject

data class AgentCall(val agent: String, val action: String, val parameters: JSONObject)
data class AgentPlan(val type: String, val response: String, val actions: List<AgentCall>)

object AgentHarness {
    private val allowedAgents = setOf("conversation", "alarm", "reminder", "weather", "price", "search", "music", "device", "contacts", "messaging", "navigation", "notes")

    fun parse(raw: String): AgentPlan? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val root = JSONObject(raw.substring(start, end + 1))
            val type = root.optString("type")
            val response = root.optString("response", root.optString("message"))
            when (type) {
                "chat", "clarify" -> AgentPlan(type, response, emptyList())
                "action_plan" -> {
                    val source = root.optJSONArray("actions") ?: JSONArray()
                    require(source.length() in 1..8)
                    val actions = (0 until source.length()).map { index ->
                        val item = source.getJSONObject(index)
                        val agent = item.optString("agent").lowercase()
                        val action = item.optString("action").lowercase()
                        require(agent in allowedAgents && action.isNotBlank())
                        AgentCall(agent, action, item.optJSONObject("parameters") ?: JSONObject())
                    }
                    AgentPlan(type, response, actions)
                }
                else -> null
            }
        }.getOrNull()
    }

    fun toLegacyCommand(call: AgentCall): String? {
        val p = call.parameters
        fun value(key: String, fallback: String = "") = p.optString(key, fallback).trim()
        return when (call.agent) {
            "alarm" -> if (call.action in setOf("create", "set")) "do|آلارم ساعت ${value("time")}" else null
            "reminder" -> if (call.action in setOf("create", "add")) "do|یادم بنداز ${value("date")} ${value("time")} ${value("title")}".trim() else null
            "weather" -> "weather|${value("city")}|${when (value("date", "today")) { "tomorrow" -> "1"; "day_after_tomorrow" -> "2"; "week" -> "week"; else -> "0" }}"
            "price" -> "price|${value("asset", "دلار")}"
            "search" -> "search|${value("query")}"
            "music" -> if (call.action in setOf("play", "play_local", "search")) "music|${value("query", value("title"))}" else null
            "device" -> "do|${value("command")}"
            "contacts" -> if (call.action == "call") "call|${value("name")}" else null
            "messaging" -> when (call.action) {
                "send_sms" -> "sms|${value("name")}|${value("message")}"
                "send_telegram" -> "telegram|${value("name")}|${value("message")}"
                "send_whatsapp" -> "whatsapp|${value("name")}|${value("message")}"
                else -> null
            }
            "navigation" -> "navigate|${value("destination")}|${value("app", "نشان")}"
            "notes" -> "do|${value("command")}"
            else -> null
        }
    }
}
