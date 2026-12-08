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
import androidx.compose.ui.unit.dp

/** Мастер включения: 1) включить в настройках, 2) выбрать как активную, 3) выдать микрофон. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface { Wizard() } } }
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
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить модель?") }, text = { Text("Голосовой ввод перестанет работать, пока модель не будет установлена снова.") },
            confirmButton = { TextButton(onClick = { mgr.delete(); installed = false; size = 0; confirmDelete = false }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}
