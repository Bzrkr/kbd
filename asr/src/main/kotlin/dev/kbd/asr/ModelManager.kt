package dev.kbd.asr

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Хранилище офлайн-модели Vosk во внутренней памяти приложения: filesDir/models/current.
 * Модель устанавливается из zip-архива (например, vosk-model-small-ru-0.22.zip), который
 * пользователь выбирает сам, — сеть и разрешение INTERNET не нужны.
 */
class ModelManager(private val context: Context) {
    private val root get() = File(context.filesDir, "models")

    /** Папка установленной модели. */
    val dir: File get() = File(root, "current")

    /** Установлена ли пригодная модель (есть am/ и conf/). */
    fun isInstalled(): Boolean = File(dir, "am").isDirectory && File(dir, "conf").isDirectory

    /** Размер установленной модели в байтах. */
    fun sizeBytes(): Long = if (dir.exists()) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    /** Метка версии: меняется при установке/удалении, по ней ASR понимает, что модель надо перечитать. */
    fun stamp(): Long = if (isInstalled()) File(dir, ".installed").lastModified() else 0L

    /** Удалить модель. */
    fun delete() { dir.deleteRecursively() }

    /**
     * Распаковать модель из потока zip. Блокирующий вызов — запускать в фоне.
     * Защищён от zip-slip; лишняя корневая папка архива отбрасывается автоматически.
     * Бросает [IllegalArgumentException], если в архиве нет модели Vosk.
     * @param onProgress число распакованных байт (для индикатора).
     */
    fun install(input: InputStream, onProgress: (Long) -> Unit = {}) {
        val tmp = File(root, "tmp").apply { deleteRecursively(); mkdirs() }
        try {
            var total = 0L
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val out = File(tmp, e.name)
                    require(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "Некорректный архив" }
                    if (e.isDirectory) { out.mkdirs(); continue }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) { val n = zip.read(buf); if (n < 0) break; o.write(buf, 0, n); total += n; onProgress(total) }
                    }
                }
            }
            val modelRoot = tmp.walkTopDown().firstOrNull { it.isDirectory && File(it, "am").isDirectory && File(it, "conf").isDirectory }
                ?: throw IllegalArgumentException("В архиве нет модели Vosk (ожидаются папки am и conf)")
            dir.deleteRecursively()
            if (!modelRoot.renameTo(dir)) { modelRoot.copyRecursively(dir, overwrite = true) }
            File(dir, ".installed").writeText("ok")
        } finally { tmp.deleteRecursively() }
    }
}
