package dev.kbd.ime

import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import dev.kbd.coreinput.*

/**
 * Адаптер InputConnection → [EditorBridge]. InputConnection запрашивается лениво через [ic],
 * так как система пересоздаёт его при смене поля.
 *
 * Стратегия чтения текста:
 *  1. getExtractedText — даёт и текст, и абсолютное смещение окна (startOffset). Работает в EditText и большинстве нативных полей.
 *  2. Если приложение (WebView/Chrome, часть Compose-полей, игры) вернуло null — собираем текст из
 *     getTextBeforeCursor + getSelectedText + getTextAfterCursor. Абсолютная позиция при этом неизвестна,
 *     поэтому setSelection возвращает false, и [KeyboardActionHandler] уходит в DPAD/HOME/END-fallback.
 */
class InputConnectionBridge(private val ic: () -> InputConnection?) : EditorBridge {
    private var base = 0
    private var absolute = false

    override fun snapshot(): TextSnapshot? {
        val c = ic() ?: return null
        val req = ExtractedTextRequest().apply { hintMaxChars = 200_000; hintMaxLines = 20_000 }
        val ex = c.getExtractedText(req, 0)
        if (ex?.text != null) {
            base = ex.startOffset; absolute = true
            val s = minOf(ex.selectionStart, ex.selectionEnd).coerceAtLeast(0)
            val e = maxOf(ex.selectionStart, ex.selectionEnd).coerceAtLeast(0)
            return TextSnapshot(ex.text.toString(), s, e)
        }
        absolute = false
        val before = c.getTextBeforeCursor(10_000, 0)?.toString() ?: return null
        val sel = c.getSelectedText(0)?.toString().orEmpty()
        val after = c.getTextAfterCursor(10_000, 0)?.toString().orEmpty()
        return TextSnapshot(before + sel + after, before.length, before.length + sel.length)
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        val c = ic() ?: return false
        if (!absolute) return false
        return c.setSelection(base + start, base + end)
    }

    override fun commitText(text: String) { ic()?.commitText(text, 1) }
    override fun selectedText(): String? = ic()?.getSelectedText(0)?.toString()
    override fun textBeforeCursor(n: Int): String = ic()?.getTextBeforeCursor(n, 0)?.toString().orEmpty()

    override fun sendKey(keyCode: Int) {
        val c = ic() ?: return
        c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun performMenu(action: MenuAction): Boolean = ic()?.performContextMenuAction(
        when (action) {
            MenuAction.SELECT_ALL -> android.R.id.selectAll
            MenuAction.COPY -> android.R.id.copy
            MenuAction.PASTE -> android.R.id.paste
        }
    ) ?: false
}
