package dev.kbd.swipeengine

import dev.kbd.dictionary.Dictionary
import dev.kbd.dictionary.UserModel
import dev.kbd.dictionary.WordEntry
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min

/** Точка в «единицах ширины клавиши» (так пороги не зависят от экрана). */
data class Pt(val x: Float, val y: Float)

data class SwipeCandidate(val word: String, val score: Float)

/**
 * Shape-based распознавание свайпа (в духе SHARK2, три независимых сигнала):
 *
 *  1. **Отсев по концам.** Берём клавиши рядом с началом и концом жеста и из индекса «первая+последняя буква»
 *     достаём только подходящие слова (из 40 000 остаётся несколько сотен).
 *  2. **Letter-cost (устойчив к срезанию углов).** Динамическим программированием ищем, насколько близко
 *     траектория по порядку проходит через КАЖДУЮ букву слова. Палец почти никогда не заходит точно в центр
 *     клавиши и режет углы — поэтому штраф по каждой букве ограничен (CAP).
 *  3. **Shape-cost.** Траектория и идеальный путь слова (ломаная через центры клавиш) приводятся к N точкам
 *     равномерно по длине; средняя дистанция штрафует лишние «петли» и пропущенные участки.
 *  4. **Длина пути** — штраф за сильное несоответствие длин жеста и слова.
 *  5. **Частотность** — нормированный ln(freq) вычитается из цены.
 *
 * Итог: score = 0.55·letter + 0.45·shape + 0.12·|ln(длина жеста / длина слова)| − 0.45·normLogFreq (меньше — лучше).
 */
class SwipeEngine(
    private val dictionary: Dictionary,
    private val keyCenters: Map<Char, Pt>,
    private val samples: Int = 32,
    private val endRadius: Float = 1.5f,
    private val freqWeight: Float = 0.45f,
    /** Личная модель: часто вводимые слова получают бонус, чужие — нет. null — без адаптации. */
    private val user: UserModel? = null,
    /** Слово перед жестом: пары «предыдущее → слово» из истории усиливают кандидата. */
    private val prevWord: String? = null,
) {
    /** Минимальная длина пути (в ширинах клавиши), чтобы жест считался свайпом, а не тапом. */
    val minSwipeLength = 1.5f
    private val track = 48
    private val cap = 2.5f
    private val maxLog = ln(dictionary.maxFreq.toFloat() + 1f)

    private fun key(ch: Char): Pt? = keyCenters[ch] ?: when (ch) { 'ъ' -> keyCenters['ь']; 'ё' -> keyCenters['е']; else -> null }

    fun decode(raw: List<Pt>, limit: Int = 3): List<SwipeCandidate> {
        val clean = dedupe(raw)
        if (clean.isEmpty() || pathLength(clean) < minSwipeLength) return emptyList()
        val path = smooth(clean)
        val userLen = pathLength(path)
        val starts = keysNear(path.first()); val ends = keysNear(path.last())
        val userPts = resample(path, samples)
        val tr = resample(path, track)

        val out = ArrayList<SwipeCandidate>()
        for (e in allCandidates(starts, ends)) {
            val w = e.word
            // ломаная идеального пути: подряд идущие одинаковые буквы («hello» → l,l) схлопываются
            val letters = ArrayList<Pt>(w.length)
            var bad = false
            for (ch in w) { val c = key(ch); if (c == null) { bad = true; break }; if (letters.isEmpty() || letters.last() != c) letters += c }
            if (bad) continue
            if (letters.size < 2) letters += letters[0].copy(x = letters[0].x + 0.01f)
            val idealLen = pathLength(letters)
            val ratio = if (idealLen > 0.01f) userLen / idealLen else 1f
            if (ratio > 2.6f || ratio < 0.4f) continue

            val letterCost = letterCost(tr, letters)
            val ideal = resample(letters, samples)
            var sum = 0f; for (i in 0 until samples) sum += dist(userPts[i], ideal[i])
            val shapeCost = sum / samples

            val geo = 0.55f * letterCost + 0.45f * shapeCost + 0.12f * abs(ln(ratio))
            val freq = if (maxLog > 0f) ln(e.freq.toFloat() + 1f) / maxLog else 0f
            // адаптация: чем чаще пользователь вводит слово (и именно после этого предыдущего), тем меньше цена
            val own = user?.count(w) ?: 0
            val pair = user?.pairCount(prevWord, w) ?: 0
            val personal = 0.30f * (ln(1f + own) / ln(1f + 30f)).coerceAtMost(1f) + 0.20f * (ln(1f + pair) / ln(1f + 10f)).coerceAtMost(1f)
            out += SwipeCandidate(w, geo - freqWeight * freq - personal)
        }
        return out.sortedBy { it.score }.take(limit)
    }

    /** Кандидаты словаря плюс собственные слова пользователя (их нет в словаре: имена, сленг), у которых подходят концы. */
    private fun allCandidates(starts: List<Char>, ends: List<Char>): List<WordEntry> {
        val base = dictionary.candidates(starts, ends)
        val u = user ?: return base
        val known = base.mapTo(HashSet()) { it.word }
        val extra = u.frequentWords(2).filter { w -> w.length >= 2 && w !in known && w.first() in starts && w.last() in ends }
        return if (extra.isEmpty()) base else base + extra.map { WordEntry(it, 1) }
    }

    /** Клавиши в радиусе [endRadius] от точки (минимум одна — ближайшая), не больше 5 ближайших. */
    private fun keysNear(p: Pt): List<Char> {
        val sorted = keyCenters.entries.sortedBy { dist(it.value, p) }
        val near = sorted.filter { dist(it.value, p) <= endRadius }.take(5).map { it.key }
        return near.ifEmpty { listOfNotNull(sorted.firstOrNull()?.key) }
    }

    /** Средняя по буквам ограниченная дистанция при монотонном (по порядку букв) проходе траектории. */
    private fun letterCost(tr: List<Pt>, letters: List<Pt>): Float {
        val m = tr.size
        var prev = FloatArray(m) { min(dist(tr[it], letters[0]), cap) }
        for (i in 1 until letters.size) {
            val cur = FloatArray(m); var best = Float.MAX_VALUE
            for (j in 0 until m) { best = min(best, prev[j]); cur[j] = best + min(dist(tr[j], letters[i]), cap) }
            prev = cur
        }
        return (prev.minOrNull() ?: 0f) / letters.size
    }

    companion object {
        fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

        fun dedupe(p: List<Pt>, eps: Float = 0.05f): List<Pt> {
            val out = ArrayList<Pt>(p.size)
            for (pt in p) if (out.isEmpty() || dist(out.last(), pt) > eps) out += pt
            return if (out.isEmpty() && p.isNotEmpty()) listOf(p.first()) else out
        }

        /** Скользящее среднее по 3 точкам (концы сохраняются) — гасит дрожание пальца. */
        fun smooth(p: List<Pt>): List<Pt> = if (p.size < 3) p else List(p.size) { i ->
            if (i == 0 || i == p.size - 1) p[i] else Pt((p[i - 1].x + p[i].x + p[i + 1].x) / 3f, (p[i - 1].y + p[i].y + p[i + 1].y) / 3f)
        }

        fun pathLength(p: List<Pt>): Float { var l = 0f; for (i in 1 until p.size) l += dist(p[i - 1], p[i]); return l }

        /** Равномерная по длине передискретизация в [n] точек. */
        fun resample(p: List<Pt>, n: Int): List<Pt> {
            if (p.size < 2) return List(n) { p.first() }
            val total = pathLength(p); if (total == 0f) return List(n) { p.first() }
            val step = total / (n - 1)
            val out = ArrayList<Pt>(n); out += p.first()
            var acc = 0f; var i = 1; var prev = p.first()
            while (i < p.size && out.size < n) {
                val d = dist(prev, p[i])
                if (acc + d >= step && d > 0) {
                    val t = (step - acc) / d
                    val np = Pt(prev.x + t * (p[i].x - prev.x), prev.y + t * (p[i].y - prev.y))
                    out += np; prev = np; acc = 0f
                } else { acc += d; prev = p[i]; i++ }
            }
            while (out.size < n) out += p.last()
            return out
        }
    }
}
