package dev.kbd.swipeengine

import dev.kbd.dictionary.*
import kotlin.test.*

class SwipeEngineTest {
    // Простая QWERTY-сетка: ширина клавиши = 1, высота = 1.2
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val centers = buildMap { rows.forEachIndexed { r, s -> s.forEachIndexed { c, ch -> put(ch, Pt(c + 0.5f + r * 0.25f, r * 1.2f + 0.6f)) } } }
    private val dict = Dictionary(listOf("hello", "help", "hell", "world", "word", "wood").mapIndexed { i, w -> WordEntry(w, 1000 - i) })
    private val engine = SwipeEngine(dict, centers)

    private fun pathFor(word: String): List<Pt> {
        val pts = word.mapNotNull { centers[it] }
        return pts.zipWithNext().flatMap { (a, b) -> (0 until 8).map { Pt(a.x + (b.x - a.x) * it / 8f + 0.1f, a.y + (b.y - a.y) * it / 8f) } } + pts.last()
    }
    @Test fun recognizesHello() = assertEquals("hello", engine.decode(pathFor("hello")).first().word)
    @Test fun recognizesWorld() = assertEquals("world", engine.decode(pathFor("world")).first().word)
    @Test fun shortTapIsNotSwipe() = assertTrue(engine.decode(listOf(Pt(1f, 1f), Pt(1.1f, 1f))).isEmpty())
    @Test fun resampleKeepsCount() = assertEquals(32, SwipeEngine.resample(listOf(Pt(0f, 0f), Pt(5f, 0f)), 32).size)

    /** Реалистичный жест: срезает углы и дрожит. */
    private fun sloppy(word: String): List<Pt> {
        val base = pathFor(word)
        return base.mapIndexed { i, p -> Pt(p.x + if (i % 2 == 0) 0.25f else -0.2f, p.y + if (i % 3 == 0) 0.18f else -0.15f) }
    }
    @Test fun toleratesSloppyPath() = assertEquals("world", engine.decode(sloppy("world")).first().word)
    @Test fun frequencyBreaksTies() {
        val d2 = Dictionary(listOf(WordEntry("wood", 10), WordEntry("word", 100000)))
        assertEquals("word", SwipeEngine(d2, centers).decode(pathFor("wor") + centers['d']!!).first().word)
    }
}
