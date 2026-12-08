package dev.kbd.ime.layout

enum class KeyType { CHAR, SHIFT, BACKSPACE, ENTER, SPACE, TO_SYMBOLS, TO_LETTERS, TO_NUMPAD, LANG, MIC, SPACER }
enum class Lang(val title: String, val dict: String) { RU("Русский", "ru"), EN("English", "en") }
enum class Page { LETTERS, SYMBOLS, NUMPAD }

/**
 * Описание клавиши.
 * @param label что нарисовано; для CHAR это и вводимый символ (регистр применяется по Shift)
 * @param hint символ долгого нажатия (маленькая надпись в углу, как на макете)
 * @param weight относительная ширина в ряду
 * @param corner true — подсказка рисуется маленьким индексом в правом верхнем углу (страница символов)
 */
data class Key(val label: String, val type: KeyType = KeyType.CHAR, val hint: String? = null, val weight: Float = 1f, val corner: Boolean = false) {
    val isLetter get() = type == KeyType.CHAR && label.length == 1 && label[0].isLetter()
}
typealias Row = List<Key>

private fun chars(s: String, hints: List<String?> = emptyList()): Row =
    s.mapIndexed { i, c -> Key(c.toString(), hint = hints.getOrNull(i)) }
private fun hints(s: String) = s.split(' ').map { it.takeIf { h -> h != "∅" } }

/** Раскладки повторяют макет: цифровой ряд, три ряда букв с подсказками, нижний ряд. */
object Layouts {
    private val digits = chars("1234567890")

    private fun bottom(lang: Lang) = listOf(
        Key("#1?", KeyType.TO_SYMBOLS, weight = 1.3f), Key("🌐", KeyType.LANG, weight = 1.2f), Key(",", hint = ";"),
        Key("‹ ${lang.title} ›", KeyType.SPACE, weight = 4f), Key("🎤", KeyType.MIC, weight = 1.2f),
        Key(".", hint = "?"), Key("✓", KeyType.ENTER, weight = 1.5f),
    )

    fun letters(lang: Lang): List<Row> = when (lang) {
        Lang.RU -> listOf(
            digits,
            chars("йцукенгшщзх", hints("% ^ ~ | [ ] < > { } №")),
            chars("фывапролджэ", hints("@ # & * - + = ( ) × ÷")),
            listOf(Key("⇧", KeyType.SHIFT, weight = 1.4f)) + chars("ячсмитьбю", hints("_ $ \" ' : ; Ъ $ €")) + Key("⌫", KeyType.BACKSPACE, weight = 1.4f),
            bottom(lang),
        )
        Lang.EN -> listOf(
            digits,
            chars("qwertyuiop", hints("% ^ ~ | [ ] < > { }")),
            chars("asdfghjkl", hints("@ # & * - + = ( )")),
            listOf(Key("⇧", KeyType.SHIFT, weight = 1.4f)) + chars("zxcvbnm", hints("_ $ \" ' : ; !")) + Key("⌫", KeyType.BACKSPACE, weight = 1.4f),
            bottom(lang),
        )
    }

    private fun sym(pairs: String) = pairs.split(' ').map { Key(it.take(1), hint = it.drop(1).ifEmpty { null }, corner = true) }

    fun symbols(lang: Lang): List<Row> = listOf(
        digits,
        chars("\\<>«»{}[]="),
        sym("&§ #№ ₽$ %‰ _- -— +± (< )> /\\"),
        listOf(Key("=\\<", KeyType.TO_NUMPAD, weight = 1.4f)) + sym("@~ *··· \"“ '‘ :{ ;} !¡ ?¿") + Key("⌫", KeyType.BACKSPACE, weight = 1.4f),
        listOf(Key("ABC", KeyType.TO_LETTERS, weight = 1.3f), Key("🌐", KeyType.LANG, weight = 1.2f), Key(","), Key("‹ ${lang.title} ›", KeyType.SPACE, weight = 4f),
            Key("🎤", KeyType.MIC, weight = 1.2f), Key("."), Key("✓", KeyType.ENTER, weight = 1.5f)),
    )

    fun numpad(): List<Row> = listOf(
        listOf("(", ")", "<", ">", "≈", "≠", "%", "‰").map { Key(it) },
        listOf(Key("+"), Key("1", weight = 2f), Key("2", weight = 2f), Key("3", weight = 2f), Key("—")),
        listOf(Key("*"), Key("4", weight = 2f), Key("5", weight = 2f), Key("6", weight = 2f), Key("␣", KeyType.SPACE)),
        listOf(Key("/"), Key("7", weight = 2f), Key("8", weight = 2f), Key("9", weight = 2f), Key("⌫", KeyType.BACKSPACE)),
        listOf(Key("ABC", KeyType.TO_LETTERS), Key("#1?", KeyType.TO_SYMBOLS), Key(","), Key("0", weight = 2f), Key("."), Key("="), Key("✓", KeyType.ENTER)),
    )

    // раскладки неизменяемы — строим один раз: иначе при каждой перекомпоновке Compose получал новые списки,
    // пересчитывал геометрию клавиш и перезапускал обработчик жестов
    private val cache = HashMap<Pair<Page, Lang>, List<Row>>()
    fun of(page: Page, lang: Lang): List<Row> = cache.getOrPut(page to lang) {
        when (page) { Page.LETTERS -> letters(lang); Page.SYMBOLS -> symbols(lang); Page.NUMPAD -> numpad() }
    }
}
