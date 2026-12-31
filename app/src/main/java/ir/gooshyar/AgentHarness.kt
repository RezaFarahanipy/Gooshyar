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
            "alarm" -> when (call.action) {
                "create", "set" -> "آلارم ساعت ${value("time")}"
                "timer" -> "تایمر " + value("duration").replace("minutes", "دقیقه").replace("minute", "دقیقه").replace("seconds", "ثانیه").replace("second", "ثانیه")
                else -> null
            }
            "reminder" -> if (call.action in setOf("create", "add")) {
                val date = when (value("date", "today")) { "tomorrow" -> "فردا"; "day_after_tomorrow" -> "پس فردا"; "today" -> "امروز"; else -> value("date") }
                val time = value("time").takeIf { it.isNotBlank() }?.let { "ساعت $it" }.orEmpty()
                "یادم بنداز $date $time ${value("title")}".trim()
            } else null
            "weather" -> "هوای ${value("city")} ${when (value("date", "today")) { "tomorrow" -> "فردا"; "day_after_tomorrow" -> "پس فردا"; "week" -> "تا آخر هفته"; else -> "امروز" }}"
            "price" -> "قیمت " + when (value("asset", "dollar").lowercase()) {
                "gold", "طلا" -> "طلا"
                "coin", "سکه" -> "سکه"
                else -> "دلار"
            }
            "search" -> "جستجو کن ${value("query")}"
            "music" -> when (call.action) {
                "play", "play_local" -> "پخش آهنگ ${value("query", value("title"))}"
                "search_web" -> "جستجو آهنگ ${value("query", value("title"))}"
                else -> null
            }
            "device" -> value("command")
            "contacts" -> if (call.action == "call") "به ${value("name")} زنگ بزن" else null
            "messaging" -> when (call.action) {
                "send_sms" -> "به ${value("name")} پیام بده که ${value("message")}"
                "send_telegram" -> "در تلگرام به ${value("name")} پیام بده که ${value("message")}"
                "send_whatsapp" -> "در واتساپ به ${value("name")} پیام بده که ${value("message")}"
                "send_rubika" -> "در روبیکا به ${value("name")} پیام بده که ${value("message")}"
                "send_bale" -> "در بله به ${value("name")} پیام بده که ${value("message")}"
                "read_sms" -> "پیامک های جدید رو بخون"
                else -> null
            }
            "navigation" -> "مسیر ${value("destination")} با ${value("app", "نشان")}"
            "notes" -> value("command")
            else -> null
        }
    }
}
