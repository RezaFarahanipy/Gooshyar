package ir.gooshyar

import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test fun abbreviatedContactNameMatchesExpandedSpokenName() {
        val saved = expandContactAbbreviations("خ احمدی فنی دالگستر")
        assertTrue(nameScore("خانم احمدی", saved) == 2)
        assertTrue(nameScore("احمدی فنی دالگستر", saved) == 2)
    }

    @Test fun organizationalWordsDoNotBlockContactMatching() {
        val said = normalizeContactQuery("خانم احمدی واحد فنی شرکت دالگستر")
        val saved = expandContactAbbreviations("خ احمدی فنی دالگستر")
        assertTrue(nameScore(said, saved) == 2)
    }

    @Test fun abbreviatedNameIsSpokenAsHonorific() {
        assertTrue(spokenContactName("خ احمدی فنی دالگستر") == "خانم احمدی فنی دالگستر")
    }

    @Test fun spokenNamesMatchSavedNames() {
        for ((said, saved) in listOf("خانمی" to "خانومی", "خانومی" to "خانومی ❤️", "الناز" to "\u200fالناز\u200f",
            "الناز" to "Elnaz", "خانمی" to "خانومیم", "الناز" to "النازجان"))
            assertTrue("$said / $saved", nameScore(said, cleanName(saved)) > 0)
    }
}
