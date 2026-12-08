package dev.kbd.ime

import android.content.Context
import dev.kbd.dictionary.VoiceCorrector
import java.io.File

/**
 * Исправления голосового ввода, заданные в настройках: правила «как слышит → как писать» (файл `voice_fixes.txt`)
 * и переключатель подстановки собственных слов из [CustomWords]. Всё хранится локально.
 */
object VoiceFixes {
    private const val FILE = "voice_fixes.txt"

    /** Текущий корректор; читается из потока распознавания, поэтому @Volatile. */
    @Volatile var corrector = VoiceCorrector(emptyList(), emptyList(), false)
        private set

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("kbd", Context.MODE_PRIVATE)

    @Synchronized fun rules(ctx: Context): List<Pair<String, String>> = runCatching {
        file(ctx).readLines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }?.let { it[0] to it[1] } }
    }.getOrDefault(emptyList())

    fun fuzzy(ctx: Context) = prefs(ctx).getBoolean("voice_fuzzy", false)
    fun setFuzzy(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("voice_fuzzy", on).apply(); reload(ctx) }

    /** Добавить правило. @return null при успехе или текст ошибки. */
    @Synchronized fun add(ctx: Context, heard: String, write: String): String? {
        val h = heard.trim().lowercase().replace(Regex("\\s+"), " "); val w = write.trim()
        if (h.isEmpty() || w.isEmpty()) return "Заполните оба поля"
        if (h == w.lowercase()) return "Правило ничего не меняет"
        val all = rules(ctx).filterNot { it.first == h } + (h to w)   // то же «как слышит» перезаписывает старое правило
        save(ctx, all); return null
    }

    @Synchronized fun remove(ctx: Context, heard: String) = save(ctx, rules(ctx).filterNot { it.first == heard })

    private fun save(ctx: Context, items: List<Pair<String, String>>) {
        file(ctx).writeText(items.joinToString("\n") { "${it.first}\t${it.second}" })
        reload(ctx)
    }

    /** Пересобрать корректор из файлов (вызывается и при правке «Моих слов»). */
    @Synchronized fun reload(ctx: Context) {
        val vocab = if (fuzzy(ctx)) CustomWords.words(ctx, "ru") else emptyList()
        corrector = VoiceCorrector(rules(ctx), vocab, fuzzy(ctx))
    }
}
