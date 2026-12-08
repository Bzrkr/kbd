package dev.kbd.coreinput

/** Действия верхней панели — строго в порядке слева направо. */
enum class ToolbarAction { HOME, SELECT_ALL, UP, LEFT, CLIPBOARD, RIGHT, DOWN, COPY, PASTE, END }

/**
 * Вся логика навигации/редактирования верхней панели. Не знает про Android:
 * работает через [EditorBridge] и [ClipboardGateway], поэтому покрывается JVM-тестами.
 *
 * @param visualLines true — вверх/вниз отдаются приложению как DPAD_UP/DPAD_DOWN, и курсор идёт по визуальным строкам
 *        (с учётом переносов), как на аппаратной клавиатуре; false — по логическим строкам между '\n'
 * @param onOpenClipboard вызывается для кнопки «Буфер обмена» (UI открывает панель истории)
 */
class KeyboardActionHandler(
    private val editor: EditorBridge,
    private val clipboard: ClipboardGateway,
    private val visualLines: Boolean = false,
    private val onOpenClipboard: () -> Unit = {},
) {
    /** «Липкая» колонка для последовательных нажатий вверх/вниз (как в нормальных редакторах). */
    private var stickyColumn: Int? = null
    private var lastVerticalTarget = -1

    fun handle(action: ToolbarAction) {
        val vertical = action == ToolbarAction.UP || action == ToolbarAction.DOWN
        if (!vertical) stickyColumn = null
        when (action) {
            ToolbarAction.HOME -> home()
            ToolbarAction.SELECT_ALL -> selectAll()
            ToolbarAction.UP -> moveLine(-1)
            ToolbarAction.LEFT -> moveChar(-1)
            ToolbarAction.CLIPBOARD -> onOpenClipboard()
            ToolbarAction.RIGHT -> moveChar(+1)
            ToolbarAction.DOWN -> moveLine(+1)
            ToolbarAction.COPY -> copy()
            ToolbarAction.PASTE -> paste()
            ToolbarAction.END -> end()
        }
    }

    // 1. В начало: сначала в начало текущей строки, если уже там — в начало поля.
    // (Исходное «поле → строка» бессмысленно: начало поля — это и есть начало строки.)
    private fun home() {
        val s = editor.snapshot() ?: return editor.sendKey(Keys.MOVE_HOME).let { }
        val lineStart = lineStart(s.text, s.cursor)
        val target = if (s.cursor != lineStart) lineStart else 0
        if (!editor.setSelection(target, target)) editor.sendKey(Keys.MOVE_HOME)
    }

    // 10. В конец: симметрично — конец строки, затем конец поля.
    private fun end() {
        val s = editor.snapshot() ?: return editor.sendKey(Keys.MOVE_END).let { }
        val lineEnd = lineEnd(s.text, s.cursor)
        val target = if (s.cursor != lineEnd) lineEnd else s.text.length
        if (!editor.setSelection(target, target)) editor.sendKey(Keys.MOVE_END)
    }

    // 2. Выделить всё
    private fun selectAll() {
        val s = editor.snapshot()
        if (s != null && editor.setSelection(0, s.text.length)) return
        editor.performMenu(MenuAction.SELECT_ALL)
    }

    // 4/6. Влево/вправо на 1 символ (с учётом суррогатных пар — эмодзи)
    private fun moveChar(dir: Int) {
        val s = editor.snapshot() ?: return editor.sendKey(if (dir < 0) Keys.DPAD_LEFT else Keys.DPAD_RIGHT)
        val pos = when {
            s.hasSelection -> if (dir < 0) minOf(s.selStart, s.selEnd) else maxOf(s.selStart, s.selEnd) // схлопываем выделение
            else -> stepCodePoint(s.text, s.cursor, dir)
        }
        if (!editor.setSelection(pos, pos)) editor.sendKey(if (dir < 0) Keys.DPAD_LEFT else Keys.DPAD_RIGHT)
    }

    // 3/7. Вверх/вниз на 1 логическую строку (между '\n'), колонка сохраняется
    private fun moveLine(dir: Int) {
        if (visualLines) return editor.sendKey(if (dir < 0) Keys.DPAD_UP else Keys.DPAD_DOWN)
        val s = editor.snapshot() ?: return editor.sendKey(if (dir < 0) Keys.DPAD_UP else Keys.DPAD_DOWN)
        val text = s.text
        val cur = s.cursor
        val curStart = lineStart(text, cur)
        if (cur != lastVerticalTarget) stickyColumn = null // курсор сдвинули извне — забываем колонку
        val col = stickyColumn ?: (cur - curStart).also { stickyColumn = it }
        val target = if (dir < 0) {
            if (curStart == 0) 0 else {
                val prevEnd = curStart - 1
                val prevStart = lineStart(text, prevEnd)
                minOf(prevStart + col, prevEnd)
            }
        } else {
            val curEnd = lineEnd(text, cur)
            if (curEnd >= text.length) text.length else {
                val nextStart = curEnd + 1
                val nextEnd = lineEnd(text, nextStart)
                minOf(nextStart + col, nextEnd)
            }
        }
        // Поле с одной длинной строкой с мягким переносом: логических строк нет — отдаём DPAD приложению,
        // которое знает визуальную разметку.
        val noLogicalLines = !text.contains('\n')
        if (noLogicalLines) return editor.sendKey(if (dir < 0) Keys.DPAD_UP else Keys.DPAD_DOWN)
        if (editor.setSelection(target, target)) lastVerticalTarget = target
        else editor.sendKey(if (dir < 0) Keys.DPAD_UP else Keys.DPAD_DOWN)
    }

    // 8. Копировать выделенное (+ в историю)
    private fun copy() {
        val s = editor.snapshot()
        val selected = when {
            s != null && s.hasSelection -> s.text.substring(minOf(s.selStart, s.selEnd), maxOf(s.selStart, s.selEnd))
            else -> editor.selectedText()?.takeIf { it.isNotEmpty() }
        }
        if (selected != null) clipboard.put(selected) else editor.performMenu(MenuAction.COPY)
    }

    // 9. Вставить: системный буфер → последняя запись истории → контекстное меню
    private fun paste() {
        val text = clipboard.currentText()?.takeIf { it.isNotEmpty() } ?: clipboard.lastHistoryText()
        if (text != null) editor.commitText(text) else editor.performMenu(MenuAction.PASTE)
    }

    companion object {
        /** Индекс начала строки, содержащей позицию [pos]. */
        fun lineStart(t: String, pos: Int): Int = t.lastIndexOf('\n', pos - 1).let { if (pos == 0) 0 else it + 1 }
        /** Индекс конца строки (позиция '\n' или длина текста). */
        fun lineEnd(t: String, pos: Int): Int = t.indexOf('\n', pos).let { if (it < 0) t.length else it }

        fun stepCodePoint(t: String, pos: Int, dir: Int): Int = when {
            dir < 0 && pos > 0 -> t.offsetByCodePoints(pos, -1)
            dir > 0 && pos < t.length -> t.offsetByCodePoints(pos, 1)
            else -> pos
        }
    }
}
