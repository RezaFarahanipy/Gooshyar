package ir.gooshyar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTest {
    @Test fun onlyClearYesPasses() {
        for (s in listOf("بله", "آره بگیر", "بله تماس بگیر", "بفرست", "بله پاک کن")) assertTrue(s, yes(normalize(s)))
        for (s in listOf("نه", "صبر کن", "نه نفرست", "بله ولی بعدا", "کن", "نمی دونم", "")) assertFalse(s, yes(normalize(s)))
    }
}
