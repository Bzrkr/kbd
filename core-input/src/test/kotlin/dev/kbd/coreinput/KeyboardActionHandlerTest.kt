package dev.kbd.coreinput

import kotlin.test.*

private class FakeEditor(var text: String, var s: Int, var e: Int = s, val supportsSelection: Boolean = true) : EditorBridge {
    val keys = mutableListOf<Int>(); val menu = mutableListOf<MenuAction>()
    override fun snapshot() = TextSnapshot(text, s, e)
    override fun setSelection(start: Int, end: Int) = supportsSelection.also { if (it) { s = start; e = end } }
    override fun commitText(text: String) { this.text = this.text.substring(0, minOf(s, e)) + text + this.text.substring(maxOf(s, e)); s = minOf(s, e) + text.length; e = s }
    override fun selectedText() = if (s != e) text.substring(minOf(s, e), maxOf(s, e)) else null
    override fun sendKey(keyCode: Int) { keys += keyCode }
    override fun performMenu(action: MenuAction): Boolean { menu += action; return true }
}
private class FakeClip(var cur: String? = null, var hist: String? = null) : ClipboardGateway {
    override fun currentText() = cur
    override fun lastHistoryText() = hist
    override fun put(text: String) { cur = text; hist = text }
}

class KeyboardActionHandlerTest {
    private fun h(ed: FakeEditor, cl: FakeClip = FakeClip(), open: () -> Unit = {}) = KeyboardActionHandler(ed, cl, open)

    @Test fun homeGoesToLineStartThenFieldStart() {
        val ed = FakeEditor("ab\ncdef", 6); val h = h(ed)
        h.handle(ToolbarAction.HOME); assertEquals(3, ed.s)
        h.handle(ToolbarAction.HOME); assertEquals(0, ed.s)
    }
    @Test fun endGoesToLineEndThenFieldEnd() {
        val ed = FakeEditor("ab\ncdef", 0); val h = h(ed)
        h.handle(ToolbarAction.END); assertEquals(2, ed.s)
        h.handle(ToolbarAction.END); assertEquals(7, ed.s)
    }
    @Test fun selectAll() { val ed = FakeEditor("hello", 2); h(ed).handle(ToolbarAction.SELECT_ALL); assertEquals(0 to 5, ed.s to ed.e) }
    @Test fun selectAllFallbackToMenu() {
        val ed = FakeEditor("hello", 2, supportsSelection = false); h(ed).handle(ToolbarAction.SELECT_ALL)
        assertEquals(listOf(MenuAction.SELECT_ALL), ed.menu)
    }
    @Test fun leftRightMoveByOneAndCollapseSelection() {
        val ed = FakeEditor("abc", 1); val h = h(ed)
        h.handle(ToolbarAction.RIGHT); assertEquals(2, ed.s)
        h.handle(ToolbarAction.LEFT); h.handle(ToolbarAction.LEFT); h.handle(ToolbarAction.LEFT); assertEquals(0, ed.s)
        ed.s = 1; ed.e = 3; h.handle(ToolbarAction.LEFT); assertEquals(1 to 1, ed.s to ed.e)
    }
    @Test fun leftSkipsSurrogatePair() {
        val ed = FakeEditor("a😀b", 3); h(ed).handle(ToolbarAction.LEFT); assertEquals(1, ed.s)
    }
    @Test fun upKeepsColumnAndClampsToShortLine() {
        val ed = FakeEditor("abcdef\nxy\nlmnopq", 13); val h = h(ed) // колонка 3 в третьей строке
        h.handle(ToolbarAction.UP); assertEquals(9, ed.s)   // "xy" короче -> конец строки (7+2)
        h.handle(ToolbarAction.UP); assertEquals(3, ed.s)   // колонка восстановилась
    }
    @Test fun downMovesToNextLine() {
        val ed = FakeEditor("abc\ndefgh", 2); h(ed).handle(ToolbarAction.DOWN); assertEquals(6, ed.s)
    }
    @Test fun upOnFirstLineGoesToStart() { val ed = FakeEditor("abc\nd", 2); h(ed).handle(ToolbarAction.UP); assertEquals(0, ed.s) }
    @Test fun singleLineFieldDelegatesToDpad() {
        val ed = FakeEditor("long wrapped text", 5); h(ed).handle(ToolbarAction.UP); assertEquals(listOf(Keys.DPAD_UP), ed.keys)
    }
    @Test fun copyPutsSelectionToClipboard() {
        val ed = FakeEditor("hello world", 0, 5); val cl = FakeClip(); h(ed, cl).handle(ToolbarAction.COPY); assertEquals("hello", cl.hist)
    }
    @Test fun copyWithoutSelectionFallsBackToMenu() {
        val ed = FakeEditor("hello", 2); h(ed).handle(ToolbarAction.COPY); assertEquals(listOf(MenuAction.COPY), ed.menu)
    }
    @Test fun pasteReplacesSelection() {
        val ed = FakeEditor("hello world", 0, 5); h(ed, FakeClip(cur = "bye")).handle(ToolbarAction.PASTE); assertEquals("bye world", ed.text)
    }
    @Test fun pasteFallsBackToHistoryThenMenu() {
        val ed = FakeEditor("x", 1); h(ed, FakeClip(hist = "H")).handle(ToolbarAction.PASTE); assertEquals("xH", ed.text)
        val ed2 = FakeEditor("x", 1); h(ed2).handle(ToolbarAction.PASTE); assertEquals(listOf(MenuAction.PASTE), ed2.menu)
    }
    @Test fun clipboardButtonOpensPanel() { var opened = false; h(FakeEditor("", 0)) { opened = true }.handle(ToolbarAction.CLIPBOARD); assertTrue(opened) }

    @Test fun visualLinesSendsDpad() {
        val ed = FakeEditor("abc\ndefgh", 2)
        KeyboardActionHandler(ed, object : ClipboardGateway {
            override fun currentText() = null; override fun lastHistoryText() = null; override fun put(text: String) {}
        }, visualLines = true).handle(ToolbarAction.DOWN)
        assertEquals(listOf(Keys.DPAD_DOWN), ed.keys)
    }
}
