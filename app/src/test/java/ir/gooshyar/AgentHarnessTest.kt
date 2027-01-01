package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AgentHarnessTest {
    @Test fun parsesOrderedTypedMultiAgentPlanWithoutTextConversion() {
        val plan = AgentHarness.parse("""{"type":"action_plan","actions":[
            {"agent":"alarm","action":"create","parameters":{"time":"07:30","date":"tomorrow"}},
            {"agent":"price","action":"get_price","parameters":{"asset":"gold"}}
        ]}""")
        assertNotNull(plan)
        assertEquals(listOf("alarm", "price"), plan!!.actions.map { it.agent })
        assertEquals("07:30", plan.actions[0].parameters.getString("time"))
        assertEquals("tomorrow", plan.actions[0].parameters.getString("date"))
        assertEquals("gold", plan.actions[1].parameters.getString("asset"))
    }

    @Test fun rejectsUnknownAgents() {
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"shell","action":"run","parameters":{}}]}"""))
    }

    @Test fun distinguishesChatAndClarification() {
        assertEquals("chat", AgentHarness.parse("""{"type":"chat","response":"سلام"}""")?.type)
        assertEquals("clarify", AgentHarness.parse("""{"type":"clarify","response":"چه ساعتی؟"}""")?.type)
    }

    @Test fun parsesContactLookupAsTypedAction() {
        val plan = AgentHarness.parse("""{"type":"contacts","action":"find","name":"حمید"}""")
        assertNotNull(plan)
        assertEquals("contacts", plan!!.actions.single().agent)
        assertEquals("find", plan.actions.single().action)
        assertEquals("حمید", plan.actions.single().parameters.getString("name"))
    }

    @Test fun parsesCallLastWithoutInventingContactName() {
        val plan = AgentHarness.parse("""{"type":"contacts","action":"call_last","parameters":{}}""")
        assertNotNull(plan)
        assertEquals("call_last", plan!!.actions.single().action)
        assertEquals(0, plan.actions.single().parameters.length())
    }

    @Test fun parsesMarkdownAndTrailingCommaJson() {
        val plan = AgentHarness.parse("""```json
            {"type":"contacts","action":"call","name":"مامان",}
            ```""")
        assertNotNull(plan)
        assertEquals("مامان", plan!!.actions.single().parameters.getString("name"))
    }

    @Test fun acceptsAlternateChatSchemaAndExtractsAnswer() {
        val raw = """{"type":"conversation","answer":"کمبود آهن می‌تواند باعث کم‌خونی شود."}"""
        assertEquals("chat", AgentHarness.parse(raw)?.type)
        assertEquals("کمبود آهن می‌تواند باعث کم‌خونی شود.", AgentHarness.extractText(raw))
    }

    @Test fun preservesDeviceTargetAndStateAsStructuredParameters() {
        val plan = AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"device","action":"execute","parameters":{"target":"wifi","state":"on"}}]}""")
        assertNotNull(plan)
        val p = plan!!.actions.single().parameters
        assertEquals("wifi", p.getString("target"))
        assertEquals("on", p.getString("state"))
    }

    @Test fun parsesCombinedSpeechAndActionInOrder() {
        val plan = AgentHarness.parse("""{"type":"action_plan","actions":[
          {"agent":"conversation","action":"say","parameters":{"text":"امیدوارم روز خوبی داشته باشی"}},
          {"agent":"music","action":"play_local","parameters":{"query":"آهنگ آرام"}}
        ]}""")
        assertNotNull(plan)
        assertEquals(listOf("conversation", "music"), plan!!.actions.map { it.agent })
    }

    @Test fun rejectsUnsupportedActionAndMissingRequiredFields() {
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"alarm","action":"create","parameters":{}}]}"""))
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"contacts","action":"teleport","parameters":{}}]}"""))
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"messaging","action":"send_sms","parameters":{"name":"حمید"}}]}"""))
    }

    @Test fun acceptsDeviceCommandAndRejectsEmptyDeviceTarget() {
        val valid = AgentHarness.parse("""{"type":"device","action":"execute","target":"wifi","state":"on"}""")
        assertNotNull(valid)
        assertNull(AgentHarness.parse("""{"type":"device","action":"execute","parameters":{"state":"on"}}"""))
    }

    @Test fun validatesRequiredReminderAndSearchParameters() {
        assertNull(AgentHarness.parse("""{"type":"reminder","action":"create","parameters":{"date":"tomorrow","time":"09:00"}}"""))
        assertNotNull(AgentHarness.parse("""{"type":"search","action":"web_summary","parameters":{"query":"تفاوت هوش مصنوعی و یادگیری ماشین"}}"""))
    }


    @Test fun parsesTaskAndMemoryAgentsAsTypedOperations() {
        val task = AgentHarness.parse("""{"type":"tasks","action":"create","parameters":{"title":"پیگیری سفارش","date":"tomorrow","time":"09:00"}}""")
        assertNotNull(task)
        assertEquals("tasks", task!!.actions.single().agent)
        assertEquals("پیگیری سفارش", task.actions.single().parameters.getString("title"))

        val memory = AgentHarness.parse("""{"type":"memory","action":"remember","parameters":{"text":"نام پروژه آلفا است"}}""")
        assertNotNull(memory)
        assertEquals("memory", memory!!.actions.single().agent)
        assertEquals("remember", memory.actions.single().action)
    }

    @Test fun rejectsEmptyTaskAndMemoryPayloads() {
        assertNull(AgentHarness.parse("""{"type":"tasks","action":"create","parameters":{}}"""))
        assertNull(AgentHarness.parse("""{"type":"memory","action":"remember","parameters":{}}"""))
    }


    @Test fun parsesTaskAndPersonalMemoryAgents() {
        val plan = AgentHarness.parse("""{"type":"action_plan","actions":[
            {"agent":"tasks","action":"create","parameters":{"title":"پیگیری سفارش","date":"tomorrow","time":"09:00"}},
            {"agent":"memory","action":"remember","parameters":{"text":"نام همکار حمید است"}}
        ]}""")
        assertNotNull(plan)
        assertEquals(listOf("tasks", "memory"), plan!!.actions.map { it.agent })
        assertEquals("پیگیری سفارش", plan.actions[0].parameters.getString("title"))
        assertEquals("نام همکار حمید است", plan.actions[1].parameters.getString("text"))
    }

    @Test fun rejectsUnsupportedActionForKnownAgent() {
        assertNull(AgentHarness.parse("""{"type":"action_plan","actions":[{"agent":"device","action":"format_phone","parameters":{}}]}"""))
    }

    @Test fun requiresParametersForSpecificDeviceAndTaskActions() {
        assertNull(AgentHarness.parse("""{"type":"device","action":"execute","target":"open_app","state":"on"}"""))
        assertNull(AgentHarness.parse("""{"type":"device","action":"execute","parameters":{"target":"world_time"}}"""))
        assertNull(AgentHarness.parse("""{"type":"tasks","action":"reschedule","parameters":{"title":"پیگیری سفارش"}}"""))
    }

}
