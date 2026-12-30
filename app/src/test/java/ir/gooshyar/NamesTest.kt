package ir.gooshyar

import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test fun spokenNamesMatchSavedNames() {
        for ((said, saved) in listOf("خانمی" to "خانومی", "خانومی" to "خانومی ❤️", "الناز" to "\u200fالناز\u200f",
            "الناز" to "Elnaz", "خانمی" to "خانومیم", "الناز" to "النازجان"))
            assertTrue("$said / $saved", nameScore(said, cleanName(saved)) > 0)
    }
}
