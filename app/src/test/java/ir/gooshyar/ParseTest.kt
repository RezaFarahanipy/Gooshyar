package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParseTest {
    private val book = listOf("خانومی", "مسعود جزایری تدارکات دالگستر", "علی رضایی")
    private fun p(s: String) = parseCommand(normalize(s))

    @Test fun relativeAlarmIsATimer() {
        for (s in listOf("۵ دقیقه دیگه بهم آلارم بده", "پنج دقیقه دیگه آلارم بذار", "ده دقیقه بعد بیدارم کن", "تایمر نیم ساعت"))
            assertEquals(s, "timer", p(s)?.kind)
        assertEquals(300, durationSeconds(normalize("۵ دقیقه دیگه بهم آلارم بده")))
        assertEquals("alarm", p("ساعت ۵ بیدارم کن")?.kind)
    }

    @Test fun multiCommandSequences() {
        assertEquals(listOf("فردا یادم بنداز خرید کنم", "ساعت 22 و 10 دقیقه آلارم بذار"),
            splitCommandSequence("فردا یادم بنداز خرید کنم و ساعت ۲۲ و ۱۰ دقیقه آلارم بذار"))
        assertEquals(listOf("آب و هوای تهران رو بگو"), splitCommandSequence("آب و هوای تهران رو بگو"))
        assertEquals(listOf("آب و هوای تهران رو بگو", "قیمت دلار رو هم بگو"),
            splitCommandSequence("آب و هوای تهران رو بگو و قیمت دلار رو هم بگو"))
        assertEquals(listOf("هوای تهران رو بگو", "قیمت دلار رو هم بگو"),
            splitCommandSequence("هوای تهران رو بگو و قیمت دلار رو هم بگو"))
        assertEquals(listOf("تایمر بیست و پنج دقیقه", "چراغ قوه رو روشن کن"),
            splitCommandSequence("تایمر بیست و پنج دقیقه بعدش چراغ قوه رو روشن کن"))
    }

    @Test fun numericClockAlarmIsNotA10MinuteTimer() {
        assertEquals("alarm", parseCommand(normalize("آلارم ساعت ۲۲ و ۱۰ دقیقه بذار"))?.kind)
    }

    @Test fun calls() {
        for (s in listOf("با خانومی تماس بگیر", "به خانومی زنگ بزن", "خانومی رو بگیر", "یه زنگ به خانومی بزن", "با خانومی تماس برقرار کن", "میخوام با خانومی صحبت کنم"))
            assertEquals(s, listOf("خانومی"), p(s)?.words)
        assertNull(p("از صفحه عکس بگیر"))
        assertNull(p("فردا ساعت ۱۰ یادم بنداز زنگ بزنم"))
    }

    private fun m(s: String): List<String> {
        val c = p(s)!!
        val (name, body) = splitMessage(c.words) { said -> book.any { nameScore(said, it) > 0 } }
        return listOf(c.app, name, body)
    }

    @Test fun messages() {
        assertEquals(listOf("sms", "خانومی", "سلام"), m("به خانومی پیام بده سلام"))
        assertEquals(listOf("sms", "خانمی", "دیر میام"), m("یه اس ام اس به خانمی بده که دیر میام"))
        assertEquals(listOf("telegram", "مسعود جزایری", "سلام"), m("تو تلگرام به مسعود جزایری پیام بده سلام"))
        assertEquals(listOf("rubika", "علی رضایی", "رسیدم"), m("تو روبیکا به علی رضایی بنویس رسیدم"))
        assertEquals(listOf("bale", "علی", "به انبار بگو بار رسید"), m("تو بله به علی پیام بده که به انبار بگو بار رسید"))
        assertNull(p("پیام هامو بخون"))
    }
}
