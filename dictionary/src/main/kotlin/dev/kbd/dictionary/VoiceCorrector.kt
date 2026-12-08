package dev.kbd.dictionary

/**
 * Постобработка результата офлайн-распознавания (Vosk): исправляет слова, которые модель не знает.
 *  1. Правила замены «как слышит → как писать»: фразы из одного и нескольких слов, длинные совпадения важнее коротких.
 *  2. Необязательная подстановка собственных слов ([vocab]): незнакомое слово заменяется на похожее своё
 *     (расстояние Левенштейна не больше 1, для длинных слов не больше 2, первая буква совпадает).
 * Не обращается к сети и к Android, поэтому покрыт модульными тестами.
 */
class VoiceCorrector(rules: List<Pair<String, String>>, vocab: Collection<String>, private val fuzzy: Boolean) {
    /** Правила: слова «как слышит» (в нижнем регистре) и замена; сначала самые длинные. */
    private val rules = rules
        .map { (from, to) -> from.lowercase().split(' ').filter { it.isNotEmpty() } to to.trim() }
        .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
        .sortedByDescending { it.first.size }
    private val vocab = vocab.map { it.lowercase() }.distinct()
    private val vocabSet = this.vocab.toSet()

    /** Применить исправления. Пробел в конце фразы (его добавляет распознаватель) сохраняется. */
    fun apply(text: String): String {
        if (rules.isEmpty() && !(fuzzy && vocab.isNotEmpty())) return text
        val tokens = text.trim().split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>(tokens.size)
        var i = 0
        while (i < tokens.size) {
            val r = rules.firstOrNull { (from, _) -> i + from.size <= tokens.size && from.indices.all { k -> tokens[i + k].lowercase() == from[k] } }
            if (r != null) { out += matchCase(tokens[i], r.second); i += r.first.size; continue }
            out += if (fuzzy) fuzzyFix(tokens[i]) else tokens[i]
            i++
        }
        return out.joinToString(" ") + if (out.isNotEmpty() && text.endsWith(' ')) " " else ""
    }

    private fun fuzzyFix(token: String): String {
        val low = token.lowercase()
        if (low.length < 4 || low in vocabSet) return token
        val maxD = if (low.length >= 7) 2 else 1
        var best: String? = null
        var bestD = maxD + 1
        for (w in vocab) {
            if (w[0] != low[0] || kotlin.math.abs(w.length - low.length) > maxD) continue
            val d = Dictionary.editDistance(low, w)
            if (d < bestD) { bestD = d; best = w }
        }
        return best?.let { matchCase(token, it) } ?: token
    }

    /** Если слово было с заглавной буквы, а замена нет, то поднять первую букву. */
    private fun matchCase(orig: String, rep: String) =
        if (orig.first().isUpperCase() && rep.first().isLowerCase()) rep.replaceFirstChar { it.uppercase() } else rep
}
