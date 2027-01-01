package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeTest {
    private fun d(s: String) = durationSeconds(normalize(s))
    private fun c(s: String) = clockTime(normalize(s))

    @Test fun durations() {
        assertEquals(1800, d("تایمر نیم ساعت"))
        assertEquals(900, d("ربع ساعت دیگه"))
        assertEquals(900, d("یک ربع"))
        assertEquals(5400, d("یک ساعت و نیم"))
        assertEquals(4500, d("یه ساعت و ربع"))
        assertEquals(1500, d("بیست و پنج دقیقه"))
        assertEquals(150, d("دو دقیقه و سی ثانیه"))
        assertEquals(600, d("تایمر ده"))
        assertEquals(600, d("تایمر ۱۰ دقیقه"))
    }

    @Test fun clocks() {
        assertEquals(9 to 0, c("فردا ساعت ۹ تماس بگیر"))
        assertEquals(8 to 15, c("ساعت هشت و ربع بیدارم کن"))
        assertEquals(8 to 45, c("یک ربع به نه"))
        assertEquals(19 to 30, c("ساعت هفت و نیم شب"))
        assertEquals(22 to 10, c("آلارم ساعت ۲۲ و ۱۰ دقیقه بذار"))
        assertEquals(22 to 10, c("برای ساعت 22:10 آلارم تنظیم کن"))
        assertEquals("خرید کنم", taskTitle("فردا بهم یادآوری کن خرید کنم"))
    }
}
