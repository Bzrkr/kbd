package dev.kbd.dictionary

import java.io.InputStream

/** Запись словаря: слово в нижнем регистре и его частота (чем больше — тем популярнее). */
data class WordEntry(val word: String, val freq: Int)

/**
 * Компактный офлайн-словарь. Формат файла: «слово<TAB>частота» в UTF-8, по одному слову в строке.
 * Для продакшена замените файл списком на 50–100 тыс. слов (см. README, раздел «Словари»).
 */
class Dictionary(entries: List<WordEntry>) {
    private val sorted = entries.sortedByDescending { it.freq }
    private val byFirst: Map<Char, List<WordEntry>> = sorted.groupBy { it.word.first() }
    val size get() = sorted.size
    /** Максимальная частота — для нормализации ln(freq) в диапазон 0..1. */
    val maxFreq: Int = sorted.firstOrNull()?.freq ?: 1

    // Индекс «первая+последняя буква» → слова: основной отсев кандидатов для свайпа (40k слов → сотни)
    private val byEnds: Map<Int, List<WordEntry>> by lazy {
        sorted.filter { it.word.length >= 2 }.groupBy { (it.word.first().code shl 16) or it.word.last().code }
    }

    /** Кандидаты свайпа: слова, начинающиеся на одну из [first] и заканчивающиеся на одну из [last]. */
    fun candidates(first: Collection<Char>, last: Collection<Char>): List<WordEntry> {
        val out = ArrayList<WordEntry>()
        for (f in first) for (l in last) byEnds[(f.code shl 16) or l.code]?.let { out.addAll(it) }
        return out
    }

    // Фразовые биграммы (из phrases_*.txt): «после слова X чаще идёт Y» + слова-начала фраз
    private val phraseBi = HashMap<String, HashMap<String, Int>>()
    private val starters = HashMap<String, Int>()

    /** Загрузить готовые фразы (по одной в строке) — основа предсказания следующего слова до обучения на пользователе. */
    fun loadPhrases(input: InputStream): Dictionary {
        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val w = line.lowercase().split(' ').map { t -> t.filter { it.isLetter() } }.filter { it.isNotEmpty() }
                if (w.isEmpty()) continue
                starters.merge(w[0], 1, Int::plus)
                for (i in 0 until w.size - 1) phraseBi.getOrPut(w[i]) { HashMap() }.merge(w[i + 1], 1, Int::plus)
            }
        }
        return this
    }

    /** Копия словаря с дополнительными словами (например, добавленными пользователем). Фразы нужно загрузить заново. */
    fun withExtra(extra: List<WordEntry>): Dictionary =
        if (extra.isEmpty()) Dictionary(sorted) else Dictionary(sorted.filter { e -> extra.none { it.word == e.word } } + extra)

    /** Кандидаты для свайпа: слова, начинающиеся на [first] (уже отсортированы по частоте). */
    fun withFirstLetter(first: Char): List<WordEntry> = byFirst[first.lowercaseChar()].orEmpty()

    /**
     * Автодополнение: слова с префиксом [prefix], ранжированные по частоте + «выученным» пользовательским словам
     * ([user]). Если дополнений мало, а префикс длиннее 2 букв — добавляются исправления опечаток (расстояние Левенштейна ≤ 1).
     */
    fun suggest(prefix: String, limit: Int = 3, user: UserModel? = null): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val p = prefix.lowercase()
        val score = HashMap<String, Long>()
        var found = 0
        // список отсортирован по частоте: хватает первых ~40 совпадений, остальной хвост просматривать незачем
        for (e in byFirst[p.first()].orEmpty()) {
            if (e.word.startsWith(p) && e.word != p) { score[e.word] = e.freq + (user?.count(e.word) ?: 0) * USER_BOOST; if (++found >= 40) break }
        }
        user?.wordsWithPrefix(p)?.forEach { w -> if (w != p) score[w] = (score[w] ?: 0L) + user.count(w) * USER_BOOST + 1000 }
        val out = score.entries.sortedByDescending { it.value }.map { it.key }.take(limit).toMutableList()
        if (out.size < limit && p.length >= 3) {
            for (e in byFirst[p.first()].orEmpty()) {
                if (out.size >= limit) break
                if (e.word != p && e.word !in out && kotlin.math.abs(e.word.length - p.length) <= 1 && editDistance(p, e.word) <= 1) out += e.word
            }
        }
        return out
    }

    /** Предсказание следующего слова: биграммы пользователя, затем самые частотные слова словаря. */
    fun nextWords(prev: String?, limit: Int = 3, user: UserModel? = null): List<String> {
        val own = if (prev != null) user?.next(prev, limit).orEmpty() else emptyList()
        val phrase = (if (prev != null) phraseBi[prev.lowercase()] else starters)
            ?.entries?.sortedByDescending { it.value }?.map { it.key }.orEmpty()
        val defaults = sorted.asSequence().map { it.word }.filter { it.length >= 3 }.take(limit * 2)
        return (own + phrase + defaults).distinct().take(limit).toList()
    }

    fun contains(word: String) = byFirst[word.lowercase().firstOrNull() ?: ' '].orEmpty().any { it.word == word.lowercase() }

    companion object {
        private const val USER_BOOST = 20_000L

        fun editDistance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1); cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }

        fun load(input: InputStream): Dictionary = input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            Dictionary(lines.mapNotNull { l ->
                val parts = l.split('\t')
                if (parts.size < 2 || parts[0].isBlank()) null else parts[1].trim().toIntOrNull()?.let { WordEntry(parts[0].trim(), it) }
            }.toList())
        }
    }
}

/**
 * Пользовательская модель: частоты слов и биграммы («после X пишу Y»). Обучается локально при вводе,
 * хранится в текстовом файле на устройстве, наружу не уходит.
 */
class UserModel {
    private val uni = HashMap<String, Int>()
    private val bi = HashMap<String, HashMap<String, Int>>()

    @Synchronized fun count(w: String) = uni[w.lowercase()] ?: 0

    /** Сколько раз [w] шло сразу после [prev]. */
    @Synchronized fun pairCount(prev: String?, w: String): Int = if (prev == null) 0 else bi[prev.lowercase()]?.get(w.lowercase()) ?: 0

    /** Собственные слова пользователя (имена, жаргон), введённые не менее [min] раз. */
    @Synchronized fun frequentWords(min: Int = 2): List<String> = uni.entries.filter { it.value >= min }.map { it.key }

    /** Усилить слово (пользователь выбрал его вручную вместо варианта свайпа). */
    @Synchronized fun reinforce(word: String, prev: String?, weight: Int = 2) {
        val w = word.lowercase(); if (w.length < 2) return
        uni[w] = count(w) + weight
        if (prev != null && prev.length >= 2) bi.getOrPut(prev.lowercase()) { HashMap() }.merge(w, weight, Int::plus)
    }

    /** Ослабить слово (его сразу стёрли или заменили другим вариантом). Счётчик не уходит ниже нуля. */
    @Synchronized fun penalize(word: String, weight: Int = 1) {
        val w = word.lowercase(); val c = count(w) - weight
        if (c <= 0) uni.remove(w) else uni[w] = c
    }

    /** Ограничить размер: при переполнении выкидываются редкие слова и пары, остальное «стареет» вдвое. */
    private fun prune() {
        if (uni.size <= MAX_WORDS) return
        val it = uni.entries.iterator()
        while (it.hasNext()) { val e = it.next(); if (e.value <= 1) it.remove() else e.setValue(e.value / 2 + 1) }
        bi.values.forEach { m -> m.entries.removeAll { x -> x.value <= 1 } }
        bi.entries.removeAll { it.value.isEmpty() }
    }
    @Synchronized fun wordsWithPrefix(p: String): List<String> = uni.keys.filter { it.startsWith(p) }

    /** Запомнить слово [word], введённое после [prev] (может быть null). */
    @Synchronized fun learn(prev: String?, word: String) {
        val w = word.lowercase(); if (w.length < 2) return
        uni[w] = count(w) + 1; prune()
        if (prev != null && prev.length >= 2) bi.getOrPut(prev.lowercase()) { HashMap() }.merge(w, 1, Int::plus)
    }

    @Synchronized fun next(prev: String, n: Int): List<String> =
        bi[prev.lowercase()]?.entries?.sortedByDescending { it.value }?.take(n)?.map { it.key }.orEmpty()

    @Synchronized fun clear() { uni.clear(); bi.clear() }

    @Synchronized fun serialize(): String = buildString {
        uni.forEach { (w, c) -> append("U\t").append(w).append('\t').append(c).append('\n') }
        bi.forEach { (p, m) -> m.forEach { (w, c) -> append("B\t").append(p).append('\t').append(w).append('\t').append(c).append('\n') } }
    }

    companion object {
        private const val MAX_WORDS = 20_000
        fun parse(text: String) = UserModel().also { m ->
            text.lineSequence().forEach { l ->
                val t = l.split('\t')
                when {
                    t.size == 3 && t[0] == "U" -> t[2].toIntOrNull()?.let { m.uni[t[1]] = it }
                    t.size == 4 && t[0] == "B" -> t[3].toIntOrNull()?.let { m.bi.getOrPut(t[1]) { HashMap() }[t[2]] = it }
                }
            }
        }
    }
}
