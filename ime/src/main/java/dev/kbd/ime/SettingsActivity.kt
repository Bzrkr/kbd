package dev.kbd.ime

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.kbd.asr.ModelManager
import kotlin.concurrent.thread
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import dev.kbd.ime.ui.kbColors
import androidx.compose.ui.unit.dp

/** Мастер включения: 1) включить в настройках, 2) выбрать как активную, 3) выдать микрофон. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val c = kbColors()   // палитра клавиатуры: настройки выглядят так же, как сама клавиатура
            val dark = isSystemInDarkTheme()
            val scheme = if (dark) darkColorScheme(
                primary = c.accent, onPrimary = Color.White, background = c.bg, onBackground = c.text,
                surface = c.bg, onSurface = c.text, surfaceVariant = c.key, onSurfaceVariant = c.hint,
                secondaryContainer = c.special, onSecondaryContainer = c.text, outline = c.hint, outlineVariant = c.special,
            ) else lightColorScheme(
                primary = c.accent, onPrimary = Color.White, background = c.bg, onBackground = c.text,
                surface = c.bg, onSurface = c.text, surfaceVariant = c.key, onSurfaceVariant = c.hint,
                secondaryContainer = c.special, onSecondaryContainer = c.text, outline = c.hint, outlineVariant = c.special,
            )
            MaterialTheme(colorScheme = scheme) { Surface(color = c.bg) { Wizard() } }
        }
    }

    @Composable private fun Wizard() = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Офлайн-клавиатура", style = MaterialTheme.typography.headlineSmall)
        Text("Шаг 1. Включите клавиатуру в системных настройках.")
        Button(onClick = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }) { Text("Открыть настройки") }
        Text("Шаг 2. Выберите её активной.")
        Button(onClick = { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }) { Text("Выбрать клавиатуру") }
        Text("Шаг 3. Разрешите микрофон для офлайн-диктовки.")
        Button(onClick = { startActivity(Intent(this@SettingsActivity, MicPermissionActivity::class.java)) }) { Text("Разрешить микрофон") }
        HorizontalDivider()
        CursorSpeedSection()
        HorizontalDivider()
        MyWordsSection()
        HorizontalDivider()
        VoiceFixesSection()
        HorizontalDivider()
        VoiceModelSection()
    }

    /** Скорость курсора в панели перемещения: слева медленнее и точнее, справа быстрее. */
    @Composable private fun CursorSpeedSection() {
        val prefs = remember { getSharedPreferences("kbd", MODE_PRIVATE) }
        var v by remember { mutableStateOf(prefs.getFloat("cursor_speed", 1f)) }
        Text("Скорость курсора", style = MaterialTheme.typography.titleMedium)
        Text("Удерживайте значок курсора слева на пробеле и ведите пальцем. Чем меньше значение, тем точнее.", style = MaterialTheme.typography.bodySmall)
        Slider(value = v, onValueChange = { v = it }, onValueChangeFinished = { prefs.edit().putFloat("cursor_speed", v).apply() }, valueRange = 0.4f..2.0f)
        Text("Сейчас: ×" + "%.1f".format(v))
    }

    /** «Мои слова»: добавление и удаление собственных слов словаря (имена, жаргон, термины). Работает офлайн, правки применяются сразу. */
    @Composable private fun MyWordsSection() {
        var lang by remember { mutableStateOf("ru") }
        var text by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var words by remember { mutableStateOf(CustomWords.words(this@SettingsActivity, "ru")) }
        fun refresh() { words = CustomWords.words(this@SettingsActivity, lang) }

        Text("Мои слова", style = MaterialTheme.typography.titleMedium)
        Text("Добавленные слова появляются в подсказках и распознаются свайпом. Данные хранятся только на устройстве.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = lang == "ru", onClick = { lang = "ru"; refresh() }, label = { Text("Русский") })
            FilterChip(selected = lang == "en", onClick = { lang = "en"; refresh() }, label = { Text("English") })
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it; error = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Новое слово") }, isError = error != null, supportingText = { error?.let { Text(it) } },
        )
        Button(enabled = text.isNotBlank(), onClick = {
            error = CustomWords.add(this@SettingsActivity, lang, text)
            if (error == null) { text = ""; refresh() }
        }) { Text("Добавить в словарь") }
        if (words.isEmpty()) Text("Своих слов пока нет.", style = MaterialTheme.typography.bodySmall)
        if (words.size > 5) Text("Всего слов: ${words.size}. Список прокручивается.", style = MaterialTheme.typography.bodySmall)
        ScrollableList {
            words.forEach { w ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(w, Modifier.weight(1f))
                    TextButton(onClick = { CustomWords.remove(this@SettingsActivity, lang, w); refresh() }) { Text("Удалить") }
                }
            }
        }
    }

    /** Исправления голосового ввода: правила «как слышит → как писать» и подстановка своих слов. */
    @Composable private fun VoiceFixesSection() {
        var heard by remember { mutableStateOf("") }
        var write by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var rules by remember { mutableStateOf(VoiceFixes.rules(this@SettingsActivity)) }
        var fuzzy by remember { mutableStateOf(VoiceFixes.fuzzy(this@SettingsActivity)) }

        Text("Исправления голосового ввода", style = MaterialTheme.typography.titleMedium)
        Text("Если модель слышит слово не так, как нужно, добавьте правило. Например: «дед лайн» заменить на «дедлайн». Работает офлайн.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = heard, onValueChange = { heard = it; error = null }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Как слышит") })
        OutlinedTextField(
            value = write, onValueChange = { write = it; error = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Как писать") }, isError = error != null, supportingText = { error?.let { Text(it) } },
        )
        Button(enabled = heard.isNotBlank() && write.isNotBlank(), onClick = {
            error = VoiceFixes.add(this@SettingsActivity, heard, write)
            if (error == null) { heard = ""; write = ""; rules = VoiceFixes.rules(this@SettingsActivity) }
        }) { Text("Добавить правило") }
        if (rules.isEmpty()) Text("Правил пока нет.", style = MaterialTheme.typography.bodySmall)
        if (rules.size > 5) Text("Всего правил: ${rules.size}. Список прокручивается.", style = MaterialTheme.typography.bodySmall)
        ScrollableList {
            rules.forEach { (h, w) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("$h  →  $w", Modifier.weight(1f))
                    TextButton(onClick = { VoiceFixes.remove(this@SettingsActivity, h); rules = VoiceFixes.rules(this@SettingsActivity) }) { Text("Удалить") }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Подставлять мои слова")
                Text("Незнакомое слово, похожее на слово из раздела «Мои слова», заменяется на него. Приблизительно, возможны ошибки.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = fuzzy, onCheckedChange = { fuzzy = it; VoiceFixes.setFuzzy(this@SettingsActivity, it) })
        }
    }

    /**
     * Список с ограниченной высотой (около 5 строк): до этого размера растёт вместе с содержимым,
     * дальше прокручивается внутри себя, поэтому сотня слов не растягивает весь экран.
     */
    @Composable private fun ScrollableList(content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()), content = content)
    }

    /** Открывает страницу в браузере: само приложение выхода в сеть не имеет. */
    private fun openUrl(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    /** Установка и удаление офлайн-модели Vosk: архив выбирается из файлов, сеть не используется. */
    @Composable private fun VoiceModelSection() {
        val mgr = remember { ModelManager(this@SettingsActivity) }
        var installed by remember { mutableStateOf(mgr.isInstalled()) }
        var size by remember { mutableStateOf(mgr.sizeBytes()) }
        var busy by remember { mutableStateOf(false) }
        var mb by remember { mutableStateOf(0L) }
        var confirmDelete by remember { mutableStateOf(false) }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            busy = true; mb = 0
            thread(name = "model-install") {
                val err = runCatching {
                    contentResolver.openInputStream(uri)!!.use { mgr.install(it) { n -> mb = n / (1024 * 1024) } }
                }.exceptionOrNull()
                runOnUiThread {
                    busy = false; installed = mgr.isInstalled(); size = mgr.sizeBytes()
                    Toast.makeText(this@SettingsActivity, err?.message?.let { "Ошибка: $it" } ?: "Модель установлена", Toast.LENGTH_LONG).show()
                }
            }
        }

        Text("Голосовой ввод (офлайн)", style = MaterialTheme.typography.titleMedium)
        Text(if (installed) "Модель установлена, ${size / (1024 * 1024)} МБ." else "Модель не установлена.")
        if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Распаковано: $mb МБ") }
        Text("Скачайте архив vosk-model-small-ru-0.22.zip (около 45 МБ) с alphacephei.com/vosk/models и выберите его здесь. Приложение ничего не загружает из сети само.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { openUrl("https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip") }) { Text("Скачать русскую модель (45 МБ)") }
        OutlinedButton(onClick = { openUrl("https://alphacephei.com/vosk/models") }) { Text("Все модели (другие языки)") }
        Button(enabled = !busy, onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
            Text(if (installed) "Заменить модель (zip)" else "Загрузить модель (zip)")
        }
        OutlinedButton(enabled = installed && !busy, onClick = { confirmDelete = true }) { Text("Удалить модель") }
        val prefs = remember { getSharedPreferences("kbd", MODE_PRIVATE) }
        var unloadMin by remember { mutableStateOf(prefs.getInt(dev.kbd.asr.PREF_UNLOAD_MIN, dev.kbd.asr.DEFAULT_UNLOAD_MIN).toFloat()) }
        Text("Выгружать модель из памяти", style = MaterialTheme.typography.titleSmall)
        Text("Модель занимает около 100–300 МБ памяти. Через указанное время без диктовки она выгружается, следующая диктовка начнётся на пару секунд позже.", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = unloadMin, onValueChange = { unloadMin = it }, valueRange = 1f..10f, steps = 8,
            onValueChangeFinished = { prefs.edit().putInt(dev.kbd.asr.PREF_UNLOAD_MIN, unloadMin.toInt()).apply() },
        )
        Text("Через ${unloadMin.toInt()} мин простоя")
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить модель?") }, text = { Text("Голосовой ввод перестанет работать, пока модель не будет установлена снова.") },
            confirmButton = { TextButton(onClick = { mgr.delete(); installed = false; size = 0; confirmDelete = false }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}
