package dev.kbd.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Запись истории буфера. */
data class ClipItem(val id: Long, val text: String, val pinned: Boolean = false)

/**
 * История буфера обмена с шифрованием на диске (AES-256-GCM, ключ в AndroidKeyStore — не покидает устройство).
 *
 * Android 10+: читать буфер может только приложение в фокусе или текущая IME. Мы — IME, поэтому
 * [ClipboardManager.OnPrimaryClipChangedListener] работает, пока клавиатура выбрана активной.
 * Копирования, сделанные, когда нас не выбрали, в историю не попадут — это ограничение платформы.
 */
class ClipboardRepository(private val context: Context, private val maxItems: Int = 50) {
    private val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val file = File(context.filesDir, "clip_history.enc")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<ClipItem>> = _items

    private val listener = ClipboardManager.OnPrimaryClipChangedListener { readSystemClip()?.let { add(it) } }

    fun start() { cm.addPrimaryClipChangedListener(listener) }
    fun stop() { cm.removePrimaryClipChangedListener(listener) }

    /** Текущее содержимое системного буфера как текст (null — пусто/не текст/нет доступа). */
    fun readSystemClip(): String? {
        val clip = cm.primaryClip ?: return null
        // Пароли и прочее, помеченное приложениями как чувствительное, в историю не пишем (API 33+)
        if (Build.VERSION.SDK_INT >= 33 && clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }

    /** Положить в системный буфер и в историю. */
    fun put(text: String) { cm.setPrimaryClip(ClipData.newPlainText("kbd", text)); add(text) }

    fun add(text: String) {
        val cur = _items.value.filterNot { it.text == text && !it.pinned }
        val pinnedOld = _items.value.firstOrNull { it.text == text && it.pinned }
        val list = if (pinnedOld != null) _items.value else listOf(ClipItem(System.nanoTime(), text)) + cur
        // закреплённые не вытесняем
        _items.value = (list.filter { it.pinned } + list.filterNot { it.pinned }.take(maxItems)).distinctBy { it.id }
            .sortedWith(compareByDescending<ClipItem> { it.pinned }.thenByDescending { it.id }); save()
    }
    fun togglePin(id: Long) { _items.value = _items.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }; save() }
    fun remove(id: Long) { _items.value = _items.value.filterNot { it.id == id }; save() }
    fun clear() { _items.value = _items.value.filter { it.pinned }; save() }

    /** Очистить системный буфер обмена телефона (текущую копию). */
    fun clearSystem() {
        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }

    // ---------- шифрованное хранилище ----------
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    // шифрование и запись — в фоновом потоке, чтобы не тормозить ввод (снимок JSON берём сразу)
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun save() {
        val json = runCatching {
            val arr = JSONArray(); _items.value.forEach { arr.put(JSONObject().put("i", it.id).put("t", it.text).put("p", it.pinned)) }
            arr.toString()
        }.getOrNull() ?: return
        io.execute {
            runCatching {
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
                file.writeBytes(Base64.encode(c.iv + c.doFinal(json.toByteArray()), Base64.NO_WRAP))
            }
        }
    }

    private fun load(): List<ClipItem> = runCatching {
        if (!file.exists()) return emptyList()
        val raw = Base64.decode(file.readBytes(), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        val arr = JSONArray(String(c.doFinal(raw, 12, raw.size - 12)))
        List(arr.length()) { arr.getJSONObject(it).let { o -> ClipItem(o.getLong("i"), o.getString("t"), o.optBoolean("p")) } }
    }.getOrDefault(emptyList())

    private companion object { const val ALIAS = "kbd_clip_key" }
}
