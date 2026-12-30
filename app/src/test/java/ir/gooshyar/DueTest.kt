package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DueTest {
    private val now = Calendar.getInstance().apply { clear(); set(2027, 0, 1, 12, 0) }.timeInMillis

    @Test fun dueTimes() {
        assertEquals(now + 600_000, dueTime("ده دقیقه دیگه یادم بنداز چای", now))
        assertEquals(now + 22 * 3_600_000L, dueTime("فردا ساعت 10 یادم بنداز تماس", now))
        assertEquals(0L, dueTime("کار جدید خرید ورق", now))
    }

    @Test fun titles() {
        assertEquals("با پیمانکار تماس بگیر", taskTitle("فردا ساعت 10 به من یادآوری کن که با پیمانکار تماس بگیر"))
        assertEquals("مدارک رو بفرستم", taskTitle("ساعت 12 هم یادم بنداز مدارک رو بفرستم").removePrefix("هم "))
    }
}
