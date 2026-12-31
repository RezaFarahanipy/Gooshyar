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

    @Test fun adaptsRelativeReminderAndTimer() {
        val reminder = AgentCall("reminder", "create", org.json.JSONObject("""{"date":"tomorrow","time":"08:15","title":"خرید"}"""))
        assertEquals("یادم بنداز فردا ساعت 08:15 خرید", AgentHarness.toLegacyCommand(reminder))
        val timer = AgentCall("alarm", "timer", org.json.JSONObject("""{"duration":"10 minutes"}"""))
        assertEquals("تایمر 10 دقیقه", AgentHarness.toLegacyCommand(timer))
    }
}
