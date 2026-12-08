package dev.kbd.ime.mvi

import dev.kbd.asr.AsrState
import dev.kbd.asr.VoskAsr
import dev.kbd.clipboard.ClipItem
import dev.kbd.clipboard.ClipboardRepository
import dev.kbd.coreinput.*
import dev.kbd.dictionary.Dictionary
import dev.kbd.dictionary.UserModel
import dev.kbd.ime.layout.*
import dev.kbd.swipeengine.Pt
import dev.kbd.swipeengine.SwipeEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class Shift { OFF, ONCE, CAPS }

/** Единое неизменяемое состояние UI (MVI). */
data class KbState(
    val page: Page = Page.LETTERS, val lang: Lang = Lang.RU, val shift: Shift = Shift.OFF,
    val clipboardOpen: Boolean = false, val emojiOpen: Boolean = false, val suggestions: List<String> = emptyList(),
    val asr: AsrState = AsrState.Idle, val clips: List<ClipItem> = emptyList(),
    /** Открыта панель перемещения курсора (удержание у значка курсора рядом с пробелом). */
    val cursorOpen: Boolean = false,
    /** Открыта панель голосового ввода. */
    val voiceOpen: Boolean = false,
)

/** Намерения пользователя. */
sealed interface Intent {
    data class Type(val text: String) : Intent
    data object Backspace : Intent
    /** Удаление слова целиком (удержание «стереть»). */
    data object BackspaceWord : Intent
    /** Показать/скрыть панель перемещения курсора. */
    data class CursorPanel(val open: Boolean) : Intent
    data object Enter : Intent
    data object ShiftTap : Intent
    data class SetPage(val page: Page) : Intent
    data object ToggleLang : Intent
    data class Toolbar(val action: ToolbarAction) : Intent
    data class Swipe(val path: List<Pt>, val geometry: Map<Char, Pt>) : Intent
    data object Mic : Intent
    /** Показать/скрыть панель голосового ввода (скрытие останавливает запись). */
    data class VoiceOpen(val open: Boolean) : Intent
    /** Пауза / продолжение записи. */
    data object VoiceToggle : Intent
    /** Стереть всё, что надиктовано в этой сессии. */
    data object VoiceClear : Intent
    /** Отправить: Enter или действие поля ввода. */
    data object VoiceSend : Intent
    /** Стереть слово перед курсором (счётчик надиктованного уменьшается). */
    data object VoiceBackspace : Intent
    data class PickSuggestion(val word: String) : Intent
    data class PickClip(val item: ClipItem) : Intent
    data class PinClip(val id: Long) : Intent
    data class DeleteClip(val id: Long) : Intent
    data object ClearClips : Intent
    /** Сохранить текущее содержимое системного буфера (и закрепить). */
    data object AddClip : Intent
    data object CloseClipboard : Intent
    data object ToggleEmoji : Intent
    /** Поле ввода сменилось/курсор сдвинули извне — обновить подсказки. */
    data object InputChanged : Intent
}

/** То, что store просит у сервиса IME (Android-специфика). */
interface ImeHost {
    val editor: EditorBridge
    fun performEnter()
    /** Отправка сообщения голосом: действие поля («Отправить», «Поиск»…) даже там, где обычный Enter делает перенос строки. */
    fun performSend()
    fun hasMicPermission(): Boolean
    fun requestMicPermission()
}

/**
 * Слой «input logic»: принимает [Intent], меняет [state], дёргает [EditorBridge].
 * Никаких View/Compose-зависимостей — UI только подписывается на [state].
 */
class KeyboardStore(
    private val host: ImeHost,
    private val dictionaries: Map<Lang, Dictionary>,
    private val clipboard: ClipboardRepository,
    private val asr: VoskAsr,
    private val user: UserModel = UserModel(),
    private val persistUser: (UserModel) -> Unit = {},
) {
    private val _state = MutableStateFlow(KbState())
    val state: StateFlow<KbState> = _state

    private val gateway = object : ClipboardGateway {
        override fun currentText() = clipboard.readSystemClip()
        override fun lastHistoryText() = clipboard.items.value.firstOrNull()?.text
        override fun put(text: String) = clipboard.put(text)
    }
    private val actions = KeyboardActionHandler(host.editor, gateway, visualLines = true) { _state.update { it.copy(clipboardOpen = !it.clipboardOpen, emojiOpen = false) } }

    init {
        asr.onState = { s ->
            // запись допустима только при открытой панели голосового ввода — иначе гасим микрофон
            if (s is AsrState.Listening && !_state.value.voiceOpen) asr.stop() else _state.update { it.copy(asr = s) }
        }
        asr.onText = { onVoiceText(it) }
    }

    /** Подписка на историю буфера нужна UI-слою; пробрасываем в state. */
    fun bindClips(items: List<ClipItem>) = _state.update { it.copy(clips = items) }

    /** Последнее слово, вставленное свайпом: пока оно стоит прямо перед курсором, подсказки = альтернативы, и выбор заменяет слово. */
    private var lastSwipe: String? = null

    fun dispatch(i: Intent) {
        if (i !is Intent.InputChanged) lastCtx = null   // любое настоящее действие может изменить подсказки
        if (i !is Intent.Swipe && i !is Intent.PickSuggestion && i !is Intent.InputChanged) {
            if (i !is Intent.Backspace) swipedForUndo = null
            lastSwipe = null
        }
        when (i) {
            is Intent.Type -> {
                val s = _state.value
                val out = if (s.shift != Shift.OFF) i.text.uppercase() else i.text
                if (out.isNotEmpty() && !out[0].isLetter()) learnWordBeforeCursor()   // пробел/знак закрывает слово → обучаемся
                host.editor.commitText(out)
                if (s.shift == Shift.ONCE) _state.update { it.copy(shift = Shift.OFF) }
            }
            Intent.Backspace -> {
                // стёрли слово сразу после свайпа — это был промах: ослабляем его в личной модели
                val undo = swipedForUndo
                swipedForUndo = null
                if (undo != null) {
                    user.penalize(undo); persistUser(user)
                    // сразу после свайпа удаляем слово целиком вместе с автопробелом, если оно ещё стоит перед курсором
                    val lead = if (swipeLeadSpace) " " else ""
                    val tail = host.editor.textBeforeCursor(lead.length + undo.length + 1)
                    if (tail.equals("$lead$undo ", ignoreCase = true)) {
                        repeat(tail.codePointCount(0, tail.length)) { host.editor.sendKey(Keys.DEL) }
                        refreshSuggestions(); return
                    }
                }
                val snap = host.editor.snapshot()
                if (snap?.hasSelection == true) host.editor.commitText("") else host.editor.sendKey(Keys.DEL)
            }
            Intent.BackspaceWord -> deleteWordBack()
            Intent.VoiceBackspace -> { val n = deleteWordBack(); voiceCount = maxOf(0, voiceCount - n) }
            is Intent.VoiceOpen -> setVoice(i.open)
            Intent.VoiceToggle -> {
                val a = _state.value.asr
                if (a is AsrState.Listening || a == AsrState.LoadingModel) asr.stop() else if (host.hasMicPermission()) asr.start() else host.requestMicPermission()
            }
            Intent.VoiceClear -> voiceClear()
            Intent.VoiceSend -> { host.performSend(); voiceCount = 0 }
            is Intent.CursorPanel -> _state.update { it.copy(cursorOpen = i.open) }
            Intent.Enter -> host.performEnter()
            Intent.ShiftTap -> _state.update { it.copy(shift = when (it.shift) { Shift.OFF -> Shift.ONCE; Shift.ONCE -> Shift.CAPS; Shift.CAPS -> Shift.OFF }) }
            is Intent.SetPage -> _state.update { it.copy(page = i.page) }
            Intent.ToggleLang -> _state.update { it.copy(lang = if (it.lang == Lang.RU) Lang.EN else Lang.RU, page = Page.LETTERS) }
            is Intent.Toolbar -> actions.handle(i.action)
            is Intent.Swipe -> { swipe(i); return }   // альтернативы слов остаются в строке подсказок
            Intent.Mic -> { if (host.hasMicPermission()) setVoice(true) else host.requestMicPermission() }
            is Intent.PickSuggestion -> {
                val swiped = lastSwipe
                val prefix = if (swiped != null) swiped else currentWord()
                // после свайпа заменяем вставленное слово вместе с пробелом, иначе — набранный префикс
                repeat(prefix.codePointCount(0, prefix.length) + if (swiped != null) 1 else 0) { host.editor.sendKey(Keys.DEL) }
                lastSwipe = null
                swipedForUndo = null
                // выбрали другой вариант вместо свайпа: промах ослабляем, выбранное усиливаем (с контекстом)
                if (swiped != null && !i.word.equals(swiped.trim(), ignoreCase = true)) {
                    user.penalize(swiped.trim()); user.reinforce(i.word, contextWords().second, 2); persistUser(user)
                }
                val word = if (prefix.firstOrNull()?.isUpperCase() == true) i.word.replaceFirstChar { it.uppercase() } else i.word
                host.editor.commitText("$word ")
                learn(word)
            }
            is Intent.PickClip -> { host.editor.commitText(i.item.text); _state.update { it.copy(clipboardOpen = false) } }
            is Intent.PinClip -> clipboard.togglePin(i.id)
            is Intent.DeleteClip -> clipboard.remove(i.id)
            Intent.ClearClips -> { clipboard.clear(); clipboard.clearSystem() }   // история (кроме закреплённых) + системный буфер
            Intent.AddClip -> clipboard.readSystemClip()?.takeIf { it.isNotBlank() }?.let { t ->
                clipboard.put(t)
                clipboard.items.value.firstOrNull { it.text == t && !it.pinned }?.let { clipboard.togglePin(it.id) }
            }
            Intent.ToggleEmoji -> _state.update { it.copy(emojiOpen = !it.emojiOpen, clipboardOpen = false) }
            Intent.CloseClipboard -> _state.update { it.copy(clipboardOpen = false) }
            Intent.InputChanged -> {}
        }
        refreshSuggestions()
    }

    /** Слово последнего свайпа, пока пользователь не начал печатать: если его сразу стёрли — штрафуем. */
    private var swipedForUndo: String? = null
    /** Перед последним свайп-словом был вставлен пробел — при отмене удаляем и его. */
    private var swipeLeadSpace = false

    // Распознавание свайпа — в фоне (один поток, чтобы результаты не обгоняли друг друга); вставка текста — в главном потоке
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    private fun swipe(i: Intent.Swipe) {
        val dict = dictionaries[_state.value.lang] ?: return
        val prev = contextWords().let { (cur, p) -> cur.ifEmpty { p } }   // слово перед жестом (в т.ч. набранное без пробела) — для личных биграмм
        worker.launch {
            val words = SwipeEngine(dict, i.geometry, user = user, prevWord = prev).decode(i.path, 3).map { it.word }
            withContext(Dispatchers.Main) { applySwipe(words) }
        }
    }

    private fun applySwipe(words: List<String>) {
        val s = _state.value
        val best = words.firstOrNull() ?: return
        val out = if (s.shift != Shift.OFF) best.replaceFirstChar { it.uppercase() } else best
        // слово набрано рукой, а дальше свайп — нужен пробел между ними (не после пробела, перевода строки и открывающих скобок/кавычек)
        val last = host.editor.textBeforeCursor(1).lastOrNull()
        val needSpace = last != null && !last.isWhitespace() && last !in "([{«\"'„“-—/@#"
        swipeLeadSpace = needSpace
        host.editor.commitText((if (needSpace) " " else "") + "$out ")
        learn(out)
        if (s.shift == Shift.ONCE) _state.update { it.copy(shift = Shift.OFF) }
        lastSwipe = out
        swipedForUndo = out
        _state.update { it.copy(suggestions = words.map { w -> if (s.shift != Shift.OFF) w.replaceFirstChar { c -> c.uppercase() } else w }) }  // лучший + альтернативы
    }

    private fun currentWord() = host.editor.textBeforeCursor(40).takeLastWhile { it.isLetter() }

    /** Слова из текста слева от курсора: (текущее слово или пусто, предыдущее слово или null). */
    private fun contextWords(): Pair<String, String?> {
        val before = host.editor.textBeforeCursor(80)
        val cur = before.takeLastWhile { it.isLetter() }
        val rest = before.dropLast(cur.length).dropLastWhile { !it.isLetter() && it != '\n' }
        val prev = rest.takeLastWhile { it.isLetter() }.ifEmpty { null }
        // граница предложения (. ! ? \n) между словами — контекст не переносим
        val sep = before.dropLast(cur.length).takeLastWhile { !it.isLetter() }
        return cur to (if (sep.any { it in ".!?\n" }) null else prev)
    }

    private fun learnWordBeforeCursor() {
        val (cur, prev) = contextWords()
        if (cur.length >= 2) { user.learn(prev, cur); persistUser(user) }
    }

    /** Обучение на выбранной подсказке/свайпе: контекст — слово перед ним. */
    private fun learn(word: String) {
        val before = host.editor.textBeforeCursor(80).dropLast(word.length + 1)
        val prev = before.dropLastWhile { !it.isLetter() }.takeLastWhile { it.isLetter() }.ifEmpty { null }
        user.learn(prev, word); persistUser(user)
    }

    /**
     * Автодополнение. Идёт набор слова → дополнения по префиксу (+исправление опечаток, +любимые слова пользователя).
     * Слово не начато → предсказание следующего слова по биграммам, иначе частотные слова.
     */
    /** Контекст, для которого подсказки уже посчитаны: повторный InputChanged (после каждого символа приходит onUpdateSelection) не пересчитываем. */
    private var lastCtx: Triple<String, String?, Lang>? = null

    private fun refreshSuggestions() {
        if (_state.value.page != Page.LETTERS || lastSwipe != null) return   // после свайпа держим альтернативы
        val dict = dictionaries[_state.value.lang] ?: return
        val (cur, prev) = contextWords()
        val ctx = Triple(cur, prev, _state.value.lang)
        if (ctx == lastCtx) return
        lastCtx = ctx
        val sug = if (cur.isEmpty()) dict.nextWords(prev, 3, user) else dict.suggest(cur, 3, user)
        val cased = if (cur.firstOrNull()?.isUpperCase() == true) sug.map { it.replaceFirstChar { c -> c.uppercase() } } else sug
        _state.update { it.copy(suggestions = cased) }
    }


    // ---------- Голосовой ввод ----------
    /** Сколько символов (code points) вставлено голосом в текущей сессии панели. */
    private var voiceCount = 0

    private fun setVoice(open: Boolean) {
        if (open) { voiceCount = 0; _state.update { it.copy(voiceOpen = true, emojiOpen = false, clipboardOpen = false, cursorOpen = false) }; asr.start() }
        else { asr.stop(); _state.update { it.copy(voiceOpen = false) } }
    }

    private fun voiceClear() {
        if (host.editor.snapshot()?.hasSelection == true) return
        repeat(voiceCount) { host.editor.sendKey(Keys.DEL) }
        voiceCount = 0
    }

    /** Фраза от распознавателя: голосовая команда («стоп», «очистить», «отправить») или текст для вставки. */
    private fun onVoiceText(raw: String) {
        if (_state.value.voiceOpen) {
            when (raw.trim().lowercase().trimEnd('.', '!', '?', ',')) {
                "стоп" -> return setVoice(false)
                "очистить" -> return voiceClear()
                "отправить" -> { host.performSend(); voiceCount = 0; return }
            }
        }
        val last = host.editor.textBeforeCursor(1).lastOrNull()
        val lead = if (last != null && !last.isWhitespace() && last !in "([{«\"'„“-—/@#") " " else ""
        val out = lead + dev.kbd.ime.VoiceFixes.corrector.apply(raw)   // правила замены и свои слова из настроек
        host.editor.commitText(out)
        if (_state.value.voiceOpen) voiceCount += out.codePointCount(0, out.length)
        refreshSuggestions()
    }

    /** Удаляет выделение либо слово слева (с пробелами перед курсором). Возвращает число удалённых символов. */
    private fun deleteWordBack(): Int {
        if (host.editor.snapshot()?.hasSelection == true) { host.editor.commitText(""); return 0 }
        val before = host.editor.textBeforeCursor(200)
        val body = before.trimEnd()
        val word = body.takeLastWhile { !it.isWhitespace() }
        val n = (before.length - body.length) + word.length   // хвостовые пробелы + слово
        val cnt = before.takeLast(n).let { it.codePointCount(0, it.length) }
        repeat(maxOf(cnt, 1)) { host.editor.sendKey(Keys.DEL) }
        return cnt
    }

    private fun toggleMic() {
        if (_state.value.asr is AsrState.Listening) return asr.stop()
        if (!host.hasMicPermission()) return host.requestMicPermission()
        asr.start()
    }

    fun onDestroy() { worker.cancel(); asr.release(); clipboard.stop() }
}
