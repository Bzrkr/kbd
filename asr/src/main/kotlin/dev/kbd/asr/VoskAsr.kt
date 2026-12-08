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
/** Ключ в SharedPreferences «kbd»: через сколько минут простоя выгружать модель (1–10, по умолчанию 3). */
const val PREF_UNLOAD_MIN = "model_unload_min"
const val DEFAULT_UNLOAD_MIN = 3

class VoskAsr(private val context: Context, private val assetDir: String = "model-ru", private val version: Int = 1) {
    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var service: SpeechService? = null
    /** Распознаватель текущей сессии: его нужно закрывать вручную, SpeechService.shutdown() закрывает только микрофон. */
    private var recognizer: Recognizer? = null
    private val manager = ModelManager(context)
    private var loadedStamp = 0L

    var onState: (AsrState) -> Unit = {}
    /** Финальный фрагмент речи — вставлять в поле ввода. */
    var onText: (String) -> Unit = {}

    /** Запуск записи. Разрешение RECORD_AUDIO проверяет вызывающий код. */
    fun start() {
        main.removeCallbacks(unloadModel)   // диктовка продолжается — модель из памяти не выгружаем
        if (service != null) return
        // модель могли удалить или заменить в настройках — тогда перечитываем
        if (model != null && manager.stamp() != loadedStamp) { model?.close(); model = null }
        val m = model
        if (m != null) return begin(m)
        onState(AsrState.LoadingModel)
        thread(name = "vosk-load") {
            try {
                val h0 = heapMb()
                val loaded = Model(ensureModel().absolutePath)
                android.util.Log.i("VoskAsr", "Модель загружена: куча $h0 МБ -> ${heapMb()} МБ")
                main.post { model = loaded; loadedStamp = manager.stamp(); begin(loaded) }
            } catch (e: Exception) { main.post { onState(AsrState.Error("Модель не загружена: ${e.message}")) } }
        }
    }

    private fun begin(m: Model) {
        try {
            val h0 = heapMb()
            val rec = Recognizer(m, 16000f)
            android.util.Log.i("VoskAsr", "Распознаватель создан: куча $h0 МБ -> ${heapMb()} МБ")
            recognizer = rec
            service = SpeechService(rec, 16000f).also { it.startListening(listener) }
            onState(AsrState.Listening())
        } catch (e: IOException) { closeSession(); onState(AsrState.Error(e.message ?: "Ошибка микрофона")) }
    }

    /** Остановить запись; остаток речи придёт в onText через onFinalResult. */
    fun stop() {
        val wasRecording = service != null
        closeSession()
        onState(AsrState.Idle)
        // Таймер взводим только после реальной остановки записи. Холостые вызовы (клавиатуру скрыли, а записи не было)
        // не должны его сбрасывать, иначе модель никогда не выгрузится.
        if (!wasRecording) return
        val delay = unloadDelayMs()
        android.util.Log.i("VoskAsr", "Запись остановлена, выгрузка модели через ${delay / 1000} с")
        main.removeCallbacks(unloadModel); main.postDelayed(unloadModel, delay)
    }

    /**
     * Завершить сессию: остановить поток записи, освободить микрофон и закрыть Recognizer.
     * shutdown() у SpeechService закрывает только AudioRecord, а Recognizer держит ссылку на модель:
     * пока он не закрыт, model.close() память не освобождает (в логе было 199 МБ -> 199 МБ).
     */
    private fun closeSession() {
        service?.let { runCatching { it.stop() }; runCatching { it.shutdown() } }
        service = null
        val h0 = heapMb()
        runCatching { recognizer?.close() }
        if (recognizer != null) android.util.Log.i("VoskAsr", "Распознаватель закрыт: куча $h0 МБ -> ${heapMb()} МБ")
        recognizer = null
    }

    /** Занятая нативная куча, МБ: для диагностики расхода памяти в Logcat (тег VoskAsr). */
    private fun heapMb() = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)

    /** Задержка выгрузки из настроек; значение читаем при каждой остановке, поэтому ползунок действует сразу. */
    private fun unloadDelayMs(): Long {
        val min = context.getSharedPreferences("kbd", Context.MODE_PRIVATE).getInt(PREF_UNLOAD_MIN, DEFAULT_UNLOAD_MIN).coerceIn(1, 10)
        return min * 60_000L
    }

    /** Выгрузка модели после простоя: освобождает нативную память. Следующая диктовка загрузит её заново (пара секунд). */
    private val unloadModel = Runnable {
        if (service == null && model != null) {
            val before = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
            model?.close(); model = null
            val after = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
            // для проверки в Logcat (фильтр VoskAsr): занятая нативная куча до и после закрытия модели
            android.util.Log.i("VoskAsr", "Модель выгружена из памяти после простоя. Нативная куча: $before МБ -> $after МБ")
        }
    }

    fun release() { main.removeCallbacks(unloadModel); closeSession(); model?.close(); model = null }

    private val listener = object : RecognitionListener {
        // после stop() service == null: запоздавшие колбэки (они уже стоят в очереди главного потока) не должны вернуть состояние «слушаю»
        override fun onPartialResult(h: String?) { if (service == null) return; h?.let { onState(AsrState.Listening(JSONObject(it).optString("partial"))) } }
        override fun onResult(h: String?) { emit(h) }                     // пауза в речи → фраза готова
        override fun onFinalResult(h: String?) { emit(h) }
        override fun onError(e: Exception?) { if (service == null) return; closeSession(); onState(AsrState.Error(e?.message ?: "Ошибка")) }
        override fun onTimeout() { if (service != null) stop() }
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
