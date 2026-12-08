package dev.kbd.asr

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Состояние ASR для UI. */
sealed interface AsrState {
    data object Idle : AsrState
    data object LoadingModel : AsrState
    data class Listening(val partial: String = "") : AsrState
    data class Error(val message: String) : AsrState
}

/**
 * Офлайн-распознавание речи на Vosk. Модель лежит в assets/[assetDir] (распакованная папка модели,
 * напр. vosk-model-small-ru-0.22) и при первом запуске копируется в filesDir/models/ (Vosk читает её
 * как обычные файлы). Версия модели хранится в маркере — при обновлении APK копирование повторится.
 *
 * Все колбэки вызываются в главном потоке.
 */
class VoskAsr(private val context: Context, private val assetDir: String = "model-ru", private val version: Int = 1) {
    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var service: SpeechService? = null
    private val manager = ModelManager(context)
    private var loadedStamp = 0L

    var onState: (AsrState) -> Unit = {}
    /** Финальный фрагмент речи — вставлять в поле ввода. */
    var onText: (String) -> Unit = {}

    /** Запуск записи. Разрешение RECORD_AUDIO проверяет вызывающий код. */
    fun start() {
        if (service != null) return
        // модель могли удалить или заменить в настройках — тогда перечитываем
        if (model != null && manager.stamp() != loadedStamp) { model?.close(); model = null }
        val m = model
        if (m != null) return begin(m)
        onState(AsrState.LoadingModel)
        thread(name = "vosk-load") {
            try {
                val loaded = Model(ensureModel().absolutePath)
                main.post { model = loaded; loadedStamp = manager.stamp(); begin(loaded) }
            } catch (e: Exception) { main.post { onState(AsrState.Error("Модель не загружена: ${e.message}")) } }
        }
    }

    private fun begin(m: Model) {
        try {
            val rec = Recognizer(m, 16000f)
            service = SpeechService(rec, 16000f).also { it.startListening(listener) }
            onState(AsrState.Listening())
        } catch (e: IOException) { onState(AsrState.Error(e.message ?: "Ошибка микрофона")) }
    }

    /** Остановить запись; остаток речи придёт в onText через onFinalResult. */
    fun stop() { service?.stop(); service = null; onState(AsrState.Idle) }

    fun release() { service?.shutdown(); service = null; model?.close(); model = null }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(h: String?) { h?.let { onState(AsrState.Listening(JSONObject(it).optString("partial"))) } }
        override fun onResult(h: String?) { emit(h) }                     // пауза в речи → фраза готова
        override fun onFinalResult(h: String?) { emit(h) }
        override fun onError(e: Exception?) { service = null; onState(AsrState.Error(e?.message ?: "Ошибка")) }
        override fun onTimeout() { stop() }
        private fun emit(h: String?) { h?.let { JSONObject(it).optString("text") }?.takeIf { it.isNotBlank() }?.let { onText("$it ") } }
    }

    /**
     * Модель берётся из filesDir/models/current (её ставит пользователь в настройках).
     * Запасной вариант — модель, вшитая в assets (копируется однократно в ту же папку).
     */
    private fun ensureModel(): File {
        if (manager.isInstalled()) return manager.dir
        val bundled = runCatching { context.assets.list(assetDir).orEmpty().any { it == "am" } }.getOrDefault(false)
        if (!bundled) throw IOException("модель не установлена - загрузите её в настройках клавиатуры")
        val dst = manager.dir
        dst.deleteRecursively(); dst.mkdirs()
        copyAssets(assetDir, dst); File(dst, ".installed").writeText("ok")
        return dst
    }

    private fun copyAssets(path: String, out: File) {
        val list = context.assets.list(path).orEmpty()
        if (list.isEmpty()) {
            out.parentFile?.mkdirs()
            context.assets.open(path).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        } else { out.mkdirs(); list.forEach { copyAssets("$path/$it", File(out, it)) } }
    }
}
