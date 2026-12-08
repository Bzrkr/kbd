package dev.kbd.ime

import android.content.Context
import dev.kbd.dictionary.WordEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Собственные слова пользователя, добавленные в настройках. Хранятся в локальном файле
 * `custom_words.txt` (строка: «язык<TAB>слово»), наружу не уходят.
 * Настройки и клавиатура работают в одном процессе, поэтому [version] сообщает сервису о правках без перезапуска.
 */
object CustomWords {
    private const val FILE = "custom_words.txt"
    /** Частота добавленного слова: выше редких слов словаря, чтобы оно появлялось в подсказках и свайпе. */
    const val FREQ = 200_000

    private val _version = MutableStateFlow(0)
    /** Счётчик изменений: сервис перечитывает словари, когда он растёт. */
    val version: StateFlow<Int> = _version

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    /** Все слова языка [lang] ("ru"/"en") в алфавитном порядке. */
    @Synchronized fun words(ctx: Context, lang: String): List<String> = read(ctx).filter { it.first == lang }.map { it.second }.sorted()

    /** Записи для подмешивания в словарь языка [lang]. */
    @Synchronized fun entries(ctx: Context, lang: String): List<WordEntry> = words(ctx, lang).map { WordEntry(it, FREQ) }

    /**
     * Добавить слово. Принимаются только буквы (допустим дефис внутри), длина 2–40.
     * @return null при успехе или текст ошибки для показа пользователю.
     */
    @Synchronized fun add(ctx: Context, lang: String, raw: String): String? {
        val w = raw.trim().lowercase()
        if (w.length !in 2..40) return "Слово должно быть от 2 до 40 символов"
        if (!w.all { it.isLetter() }) return "Только буквы, без пробелов и цифр"
        val all = read(ctx).toMutableList()
        if (all.any { it.first == lang && it.second == w }) return "Такое слово уже добавлено"
        all += lang to w
        write(ctx, all)
        return null
    }

    @Synchronized fun remove(ctx: Context, lang: String, word: String) {
        write(ctx, read(ctx).filterNot { it.first == lang && it.second == word })
    }

    private fun read(ctx: Context): List<Pair<String, String>> =
        runCatching {
            file(ctx).readLines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 && it[1].isNotBlank() }?.let { it[0] to it[1] } }
        }.getOrDefault(emptyList())

    private fun write(ctx: Context, items: List<Pair<String, String>>) {
        file(ctx).writeText(items.joinToString("\n") { "${it.first}\t${it.second}" })
        _version.value = _version.value + 1
    }
}
