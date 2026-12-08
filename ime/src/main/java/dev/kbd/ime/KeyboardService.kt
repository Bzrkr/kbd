package dev.kbd.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.kbd.asr.VoskAsr
import dev.kbd.clipboard.ClipboardRepository
import dev.kbd.coreinput.EditorBridge
import dev.kbd.coreinput.Keys
import dev.kbd.dictionary.Dictionary
import dev.kbd.dictionary.UserModel
import java.io.File
import dev.kbd.ime.layout.Lang
import dev.kbd.ime.mvi.Intent as KbIntent
import dev.kbd.ime.mvi.ImeHost
import dev.kbd.ime.mvi.KeyboardStore
import dev.kbd.ime.ui.KeyboardScreen
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/**
 * IME-сервис. Compose внутри InputMethodService требует вручную поднять LifecycleOwner /
 * SavedStateRegistryOwner / ViewModelStoreOwner и повесить их на decorView окна IME — иначе падение
 * «ViewTreeLifecycleOwner not found».
 */
class KeyboardService : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner, ImeHost {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val vmStore = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = vmStore
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: KeyboardStore
    private lateinit var clipboard: ClipboardRepository

    override val editor: EditorBridge = InputConnectionBridge { currentInputConnection }

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach(); savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        // Словари (по 40 тыс. слов) читаем офлайн в фоне: старт клавиатуры не ждёт файлов. Пока грузятся — подсказок нет, ввод работает.
        val dicts = java.util.concurrent.ConcurrentHashMap<Lang, Dictionary>()
        // Повторно читаем словари при каждой правке «Моих слов» в настройках (первое чтение — при старте).
        scope.launch {
            CustomWords.version.collectLatest {
                withContext(Dispatchers.IO) {
                    VoiceFixes.reload(this@KeyboardService)   // свои слова изменились — обновляем и голосовые исправления
                    Lang.values().forEach { l ->
                        val base = assets.open("dict/${l.dict}.txt").use(Dictionary::load)
                        val d = base.withExtra(CustomWords.entries(this@KeyboardService, l.dict))
                        assets.open("dict/phrases_${l.dict}.txt").use { d.loadPhrases(it) }
                        dicts[l] = d
                    }
                }
                store.dispatch(KbIntent.InputChanged)   // подсказки появятся сразу после загрузки
            }
        }
        clipboard = ClipboardRepository(this).also { it.start() }
        // Пользовательская модель автодополнения (слова + биграммы) — локальный файл, наружу не уходит
        val userFile = File(filesDir, "user_model.txt")
        val user = runCatching { UserModel.parse(userFile.readText()) }.getOrDefault(UserModel())
        var saveJob: Job? = null
        val persist: (UserModel) -> Unit = { m ->   // сохраняем не чаще раза в 3 секунды
            saveJob?.cancel()
            saveJob = scope.launch(Dispatchers.IO) { delay(3000); runCatching { userFile.writeText(m.serialize()) } }
        }
        store = KeyboardStore(this, dicts, clipboard, VoskAsr(this, "model-ru"), user, persist)
        scope.launch { clipboard.items.collectLatest { store.bindClips(it) } }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this); it.setViewTreeViewModelStoreOwner(this); it.setViewTreeSavedStateRegistryOwner(this)
        }
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(this@KeyboardService); setViewTreeViewModelStoreOwner(this@KeyboardService)
            setViewTreeSavedStateRegistryOwner(this@KeyboardService)
            setContent { KeyboardScreen(store, onHide = { requestHideSelf(0) }, onSwitchIme = ::switchIme, onSystemBars = ::tintSystemBars) }
        }
    }

    /** Красим системную нижнюю полосу (навигацию) в цвет клавиатуры; значки — светлые на тёмном фоне и наоборот. */
    private fun tintSystemBars(bg: Int, darkTheme: Boolean) {
        val w = window?.window ?: return
        w.navigationBarColor = bg
        if (android.os.Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = !darkTheme
    }

    /** В ландшафте не уходим в полноэкранный режим с extract-панелью — она перекрывает приложение. */
    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        store.dispatch(KbIntent.InputChanged)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        store.dispatch(KbIntent.VoiceOpen(false))   // клавиатуру скрыли — микрофон не оставляем включённым
    }

    override fun onUpdateSelection(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) {
        super.onUpdateSelection(a, b, c, d, e, f)
        store.dispatch(KbIntent.InputChanged)      // курсор сдвинули пальцем — обновить подсказки
    }

    // ---------- ImeHost ----------
    override fun performEnter() {
        val ic: InputConnection = currentInputConnection ?: return
        val opts = currentInputEditorInfo?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        if (opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
            ic.performEditorAction(action)           // «Поиск», «Отправить», «Далее»…
        else editor.sendKey(Keys.ENTER)
    }

    /**
     * «Отправить» голосом. Порядок:
     *  1) если у поля действие SEND/GO/SEARCH, вызываем его (это настоящая отправка или поиск);
     *  2) иначе (DONE, NEXT, нет действия) шлём Ctrl+Enter: Telegram, Slack, веб-мессенджеры и многие чаты
     *     отправляют сообщение по этому сочетанию. Действия DONE/NEXT не вызываем: они только прячут клавиатуру или уводят фокус.
     * Приложения, которые не понимают Ctrl+Enter, вставят перенос строки или проигнорируют его.
     */
    override fun performSend() {
        val ic: InputConnection = currentInputConnection ?: return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_SEARCH) {
            ic.performEditorAction(action); return
        }
        val t = android.os.SystemClock.uptimeMillis()
        val ctrl = android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON
        ic.sendKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER, 0, ctrl))
        ic.sendKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER, 0, ctrl))
    }

    override fun hasMicPermission() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun requestMicPermission() {
        startActivity(Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun switchIme() {
        // API 28+: переключение на следующую IME без диалога; иначе — системный пикер
        if (!switchToNextInputMethod(false)) (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showInputMethodPicker()
    }

    override fun onDestroy() {
        store.onDestroy(); scope.cancel(); lifecycleRegistry.currentState = Lifecycle.State.DESTROYED; vmStore.clear()
        super.onDestroy()
    }
}
