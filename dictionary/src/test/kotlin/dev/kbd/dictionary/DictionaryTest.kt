package dev.kbd.dictionary
import kotlin.test.*
class DictionaryTest {
    @Test fun loadsAndSuggests() {
        val d = Dictionary.load("привет\t100\nпривычка\t50\nпока\t80\n".byteInputStream())
        assertEquals(listOf("привет", "привычка"), d.suggest("при", 5))
        assertEquals(2, d.withFirstLetter('п').size - 1)
    }

    private val d = Dictionary.load("привет\t100\nпривычка\t50\nпрограмма\t90\nпока\t80\nпогода\t70\n".byteInputStream())

    @Test fun userWordsBoostRanking() {
        val u = UserModel(); repeat(5) { u.learn(null, "привычка") }
        assertEquals("привычка", d.suggest("при", 3, u).first())
    }
    @Test fun fixesTypo() = assertTrue("привет" in d.suggest("првет", 3))
    @Test fun nextWordUsesBigrams() {
        val u = UserModel(); u.learn("добрый", "день"); u.learn("добрый", "день")
        assertEquals("день", d.nextWords("добрый", 3, u).first())
    }
    @Test fun userModelRoundTrip() {
        val u = UserModel(); u.learn("мама", "мыла"); val r = UserModel.parse(u.serialize())
        assertEquals(listOf("мыла"), r.next("мама", 3)); assertEquals(1, r.count("мыла"))
    }

    @Test fun userModelReinforceAndPenalize() {
        val m = UserModel()
        m.learn("привет", "мир"); m.reinforce("мир", "привет", 2)
        assertEquals(3, m.count("мир")); assertEquals(3, m.pairCount("привет", "мир"))
        m.penalize("мир", 5); assertEquals(0, m.count("мир"))
    }
}
