package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Test

class SentencesTest {
    @Test fun preservesPersianDiacritics() {
        assertEquals("عَلَم.", sentences("عَلَم").single())
        assertEquals("مُحَمَّد.", sentences("مُحَمَّد").single())
    }

    @Test fun stillNormalizesDigitsAndLatinNames() {
        assertEquals("سلام صد و بیست و سه.", sentences("سلام ۱۲۳").single())
        assertEquals("با گوگل کار کن.", sentences("با Google کار کن").single())
    }
}
