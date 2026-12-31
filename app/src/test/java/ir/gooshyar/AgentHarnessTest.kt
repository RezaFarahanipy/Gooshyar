package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AgentHarnessTest {
    @Test fun parsesOrderedMultiAgentPlan() {
        val plan = AgentHarness.parse("""{"type":"action_plan","actions":[
            {"agent":"alarm","action":"create","parameters":{"time":"07:30"}},
            {"agent":"price","action":"get_price","parameters":{"asset":"gold"}}
        ]}""")
        assertNotNull(plan)
        assertEquals(listOf("alarm", "price"), plan!!.actions.map { it.agent })
        assertEquals("آلارم ساعت 07:30", AgentHarness.toLegacyCommand(plan.actions[0]))
        assertEquals("قیمت طلا", AgentHarness.toLegacyCommand(plan.actions[1]))
    }

    @Test fun rejectsUnknownAgents() {
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"shell","action":"run","parameters":{}}]}"""))
    }

    @Test fun distinguishesChatAndClarification() {
        assertEquals("chat", AgentHarness.parse("""{"type":"chat","response":"سلام"}""")?.type)
        assertEquals("clarify", AgentHarness.parse("""{"type":"clarify","response":"چه ساعتی؟"}""")?.type)
    }


    @Test fun parsesLegacyFlatContactCommand() {
        val plan = AgentHarness.parse("""{"type":"contacts","action":"call","name":"مامان"}""")
        assertNotNull(plan)
        assertEquals("action_plan", plan!!.type)
        assertEquals("به مامان زنگ بزن", AgentHarness.toLegacyCommand(plan.actions.single()))
    }

    @Test fun parsesLegacyFlatSearchCommand() {
        val plan = AgentHarness.parse("""{"type":"search","action":"web_summary","query":"علت سردرد چیست"}""")
        assertNotNull(plan)
        assertEquals("جستجو کن علت سردرد چیست", AgentHarness.toLegacyCommand(plan!!.actions.single()))
    }


    @Test fun parsesMarkdownAndTrailingCommaJson() {
        val plan = AgentHarness.parse("""```json
            {"type":"contacts","action":"call","name":"مامان",}
            ```""")
        assertNotNull(plan)
        assertEquals("به مامان زنگ بزن", AgentHarness.toLegacyCommand(plan!!.actions.single()))
    }

    @Test fun acceptsAlternateChatSchemaAndExtractsAnswer() {
        val raw = """{"type":"conversation","answer":"کمبود آهن می‌تواند باعث کم‌خونی شود."}"""
        assertEquals("chat", AgentHarness.parse(raw)?.type)
        assertEquals("کمبود آهن می‌تواند باعث کم‌خونی شود.", AgentHarness.extractText(raw))
    }

    @Test fun acceptsActionPlanItemsWithTypeAndOperationAliases() {
        val plan = AgentHarness.parse("""{"type":"plan","actions":[{"type":"contacts","operation":"call","name":"مامان"}]}""")
        assertNotNull(plan)
        assertEquals("به مامان زنگ بزن", AgentHarness.toLegacyCommand(plan!!.actions.single()))
    }

    @Test fun adaptsRelativeReminderAndTimer() {
        val reminder = AgentCall("reminder", "create", org.json.JSONObject("""{"date":"tomorrow","time":"08:15","title":"خرید"}"""))
        assertEquals("یادم بنداز فردا ساعت 08:15 خرید", AgentHarness.toLegacyCommand(reminder))
        val timer = AgentCall("alarm", "timer", org.json.JSONObject("""{"duration":"10 minutes"}"""))
        assertEquals("تایمر 10 دقیقه", AgentHarness.toLegacyCommand(timer))
    }
}
