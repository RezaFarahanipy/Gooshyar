package ir.gooshyar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentencesTest {
    private val wordCount: (String) -> Int = { it.split(Regex("\\s+")).filter(String::isNotEmpty).size }

    @Test fun normalizesDiacriticsAndArabicLettersLikeReference() {
        assertEquals("علم.", splitSentences("عَلَم", wordCount).single())
        assertEquals("محمد.", splitSentences("مُحَمَّد", wordCount).single())
        assertEquals("کیف.", withEnd(normalizeFa("كَيْف")))
    }
    @Test fun spellsNumbersAndDecimals() {
        assertEquals("سلام صد و بیست و سه.", splitSentences("سلام ۱۲۳", wordCount).single())
        assertEquals("قیمت سه ممیز چهارده صدم.", splitSentences("قیمت ۳٫۱۴", wordCount).single())
        assertEquals("عدد یک میلیون و دویست و سی و چهار هزار و پانصد و شصت و هفت.", splitSentences("عدد 1,234,567", wordCount).single())
    }
    @Test fun expandsKnownNamesButDoesNotGuessUnknownLatin() {
        assertEquals("با گوگل کار کن.", splitSentences("با Google کار کن", wordCount).single())
        assertEquals("سلام.", splitSentences("سلام Foo", wordCount).single())
    }
    @Test fun preservesHalfSpaceAndCombinesShortSentences() {
        assertEquals("می‌روم.", splitSentences("می‌روم", wordCount).single())
        assertEquals(listOf("سلام. خوبی؟"), splitSentences("سلام. خوبی؟", wordCount))
    }
    @Test fun longTextSplitsAtWordBoundaries() {
        val s = "این یک جمله طولانی است که باید فقط بین واژه‌ها و نشانه‌های جمله تقسیم شود و هیچ واژه‌ای نصفه نماند."
        val chunks = splitText(s, { it.split(Regex("\\s+")).size }, 5, 2)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.split(Regex("\\s+")).size <= 5 })
    }
}
