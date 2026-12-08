package dev.kbd.coreinput

/**
 * Снимок текста поля ввода. Индексы выделения — относительно [text].
 * @property selStart начало выделения (== selEnd, если выделения нет)
 * @property selEnd конец выделения
 */
data class TextSnapshot(val text: String, val selStart: Int, val selEnd: Int) {
    val hasSelection get() = selStart != selEnd
    val cursor get() = selEnd
}

/** Коды KeyEvent, продублированы, чтобы модуль не зависел от Android. */
object Keys {
    const val DEL = 67
    const val ENTER = 66
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val MOVE_HOME = 122
    const val MOVE_END = 123
}

/** Идентификаторы контекстного меню (совпадают с android.R.id.*). */
enum class MenuAction { SELECT_ALL, COPY, PASTE }

/**
 * Абстракция над InputConnection. В продакшене реализуется адаптером в :ime,
 * в тестах — фейком. Любой метод может вернуть false/null, если приложение
 * не поддерживает операцию — обработчик тогда включает fallback.
 */
interface EditorBridge {
    /** Текст поля (getExtractedText, при неудаче — before/after cursor). null — поле недоступно. */
    fun snapshot(): TextSnapshot?
    /** Установить выделение в координатах [snapshot]. */
    fun setSelection(start: Int, end: Int): Boolean
    fun commitText(text: String)
    /** Выделенный текст через getSelectedText (может быть null). */
    fun selectedText(): String?
    fun sendKey(keyCode: Int)
    /** Дешёвое чтение текста слева от курсора (для подсказок), без выгрузки всего поля. */
    fun textBeforeCursor(n: Int): String = snapshot()?.let { it.text.substring(0, minOf(it.cursor, it.text.length)).takeLast(n) } ?: ""
    fun performMenu(action: MenuAction): Boolean
}

/** Шлюз к системному буферу и истории (реализация — модуль :clipboard). */
interface ClipboardGateway {
    fun currentText(): String?
    fun lastHistoryText(): String?
    /** Положить текст в системный буфер и в историю. */
    fun put(text: String)
}
