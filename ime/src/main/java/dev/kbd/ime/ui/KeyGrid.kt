package dev.kbd.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.abs
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kbd.ime.layout.Key
import dev.kbd.ime.layout.KeyType
import dev.kbd.ime.mvi.Shift
import dev.kbd.swipeengine.Pt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class KeyRect(val key: Key, val rect: Rect, val r: Int, val c: Int)

/**
 * Сетка клавиш с ЕДИНЫМ обработчиком касаний: так можно вести жест через несколько клавиш (свайп-ввод),
 * повторять backspace и обрабатывать долгое нажатие. Клавиши плоские (без рамок), как на макете;
 * нажатая клавиша подсвечивается.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KeyGrid(
    rows: List<List<Key>>, shift: Shift, swipeEnabled: Boolean, modifier: Modifier = Modifier,
    onKey: (Key) -> Unit, onLong: (Key) -> Unit, onSwipe: (path: List<Pt>, geometry: Map<Char, Pt>) -> Unit,
    /** Удержание «стереть»: удаляет по слову за шаг вместо символов. */
    onBackspaceHold: () -> Unit = {},
    /** Удержание у значка курсора слева на пробеле: true — режим начался, false — палец отпущен. */
    onCursorMode: (Boolean) -> Unit = {},
    /** Шаги курсора в режиме перемещения: dx — символы (минус = влево), dy — строки (минус = вверх). */
    onCursorStep: (dx: Int, dy: Int) -> Unit = { _, _ -> },
) {
    val c = LocalKbColors.current
    val prefs = LocalContext.current.getSharedPreferences("kbd", android.content.Context.MODE_PRIVATE)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val rects = remember(rows, size) { computeRects(rows, size) }
    val flat = remember(rects) { rects.flatten() }          // плоский список — hit-test без аллокаций на каждое касание
    val keyW = if (size.width > 0) size.width / 10f else 1f      // «единица» — ширина стандартной клавиши
    val geometry = remember(rects, keyW) {
        flat.filter { it.key.isLetter }.associate { it.key.label[0] to Pt(it.rect.center.x / keyW, it.rect.center.y / keyW) }
    }
    var trail by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var pressed by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val scope = rememberCoroutineScope()
    val onKeyS by rememberUpdatedState(onKey); val onLongS by rememberUpdatedState(onLong); val onSwipeS by rememberUpdatedState(onSwipe); val onHoldS by rememberUpdatedState(onBackspaceHold)
    val onCurModeS by rememberUpdatedState(onCursorMode); val onCurStepS by rememberUpdatedState(onCursorStep)

    Box(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(rects, swipeEnabled, geometry) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun hit(p: Offset) = flat.firstOrNull { it.rect.contains(p) }
                    val startHit = hit(down.position)
                    val startKey = startHit?.key
                    pressed = startHit?.let { it.r to it.c }
                    val path = ArrayList<Offset>().apply { add(down.position) }
                    var swiping = false; var consumedByRepeat = false; var longFired = false
                    var cursorMode = false; var lastPos = down.position; var accX = 0f; var accY = 0f; var lastT = down.uptimeMillis; var spd = 0f
                    val curSpeed = prefs.getFloat("cursor_speed", 1f).coerceIn(0.4f, 2.5f)   // множитель из настроек
                    var job: Job? = null
                    if (startKey?.type == KeyType.BACKSPACE) {
                        onKeyS(startKey)                                   // первое удаление сразу…
                        job = scope.launch { delay(400); consumedByRepeat = true; while (true) { onHoldS(); delay(260) } } // …затем удаление по словам
                    } else if (startKey?.type == KeyType.SPACE && startKey.label != "␣" && startHit!!.rect.let { (down.position.x - it.left) < it.width * 0.25f }) {
                        // удержание в левой четверти пробела (у значка курсора) → панель перемещения курсора
                        job = scope.launch { delay(350); cursorMode = true; pressed = null; onCurModeS(true) }
                    } else if (startKey?.hint != null) {
                        job = scope.launch { delay(380); longFired = true; onLongS(startKey) }
                    }
                    val threshold = keyW * 0.9f
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        // historical — промежуточные точки между кадрами: без них быстрый свайп «рубит» углы
                        ch.historical.forEach { path.add(it.position) }
                        path.add(ch.position)
                        if (ch.changedToUpIgnoreConsumed()) break
                        ch.consume()
                        if (cursorMode) {   // режим курсора: палец двигает курсор, клавиши не нажимаются
                            // скорость пальца (сглаженная, в ширинах клавиши за секунду): медленно — точно по символу, быстро — разгон до 2.5×
                            val now = ch.uptimeMillis; val dt = (now - lastT).coerceAtLeast(1L) / 1000f; lastT = now
                            val mx = ch.position.x - lastPos.x; val my = ch.position.y - lastPos.y; lastPos = ch.position
                            spd = 0.7f * spd + 0.3f * (kotlin.math.hypot(mx, my) / keyW / dt)
                            val accel = 1f + (spd / 4f).coerceIn(0f, 1.5f)
                            val k = curSpeed * accel
                            accX += mx / (keyW * 0.7f) * k; accY += my / (keyW * 1.3f) * k   // единицы: символы / строки
                            val dx = accX.toInt(); val dy = accY.toInt()
                            if (dx != 0 || dy != 0) { accX -= dx; accY -= dy; onCurStepS(dx, dy) }
                            continue
                        }
                        lastPos = ch.position
                        // палец заметно сдвинулся — это не долгое нажатие, отменяем (иначе медленный свайп вставит подсказку-символ)
                        if (job != null && startKey?.type != KeyType.BACKSPACE && !longFired && (ch.position - down.position).getDistance() > keyW * 0.35f) { job?.cancel(); job = null }
                        if (swipeEnabled && !swiping && !longFired && startKey?.isLetter == true &&
                            (ch.position - down.position).getDistance() > threshold && hit(ch.position)?.key != startKey) {
                            swiping = true; job?.cancel(); job = null; pressed = null
                        }
                        if (swiping) trail = path.takeLast(60)
                    }
                    job?.cancel(); trail = emptyList(); pressed = null
                    if (cursorMode) { onCurModeS(false); return@awaitEachGesture }
                    when {
                        swiping -> onSwipeS(path.map { Pt(it.x / keyW, it.y / keyW) }, geometry)
                        startKey == null || startKey.type == KeyType.BACKSPACE || longFired || consumedByRepeat -> {}
                        // свайп по пробелу («Русский/English») влево или вправо — смена языка, как глобус
                        startKey.type == KeyType.SPACE && abs(path.last().x - path.first().x) > keyW * 1.2f ->
                            onKeyS(Key("🌐", KeyType.LANG))
                        else -> onKeyS(startKey)
                    }
                }
            }
            .drawWithContent {
                drawContent()
                if (trail.size > 1) {  // след свайпа
                    val p = Path().apply { moveTo(trail[0].x, trail[0].y); trail.drop(1).forEach { lineTo(it.x, it.y) } }
                    drawPath(p, c.accent, style = Stroke(width = 10f, cap = StrokeCap.Round))
                }
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            rows.forEachIndexed { r, row ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    row.forEachIndexed { i, k -> KeyView(k, shift, pressed == (r to i), Modifier.weight(k.weight)) }
                }
            }
        }
    }
}

private fun computeRects(rows: List<List<Key>>, size: IntSize): List<List<KeyRect>> {
    if (size.width == 0 || rows.isEmpty()) return emptyList()
    val rh = size.height / rows.size.toFloat()
    return rows.mapIndexed { r, row ->
        val total = row.sumOf { it.weight.toDouble() }.toFloat()
        var x = 0f
        row.mapIndexed { i, k -> val w = size.width * k.weight / total; KeyRect(k, Rect(x, r * rh, x + w, (r + 1) * rh), r, i).also { x += w } }
    }
}

/** Плоская клавиша: буква крупно, подсказка — мелко над ней (или индексом в углу на странице символов). */
@Composable
private fun KeyView(k: Key, shift: Shift, pressed: Boolean, modifier: Modifier) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    val tinted = false   // без подложки/обводки у Shift и стирания
    val bg = when { pressed -> c.special; tinted -> c.key; else -> Color.Transparent }
    Box(modifier.fillMaxHeight().padding(horizontal = 1.dp, vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(bg), contentAlignment = Alignment.Center) {
        when (k.type) {
            KeyType.CHAR -> {
                val text = if (shift != Shift.OFF) k.label.uppercase() else k.label
                val big = k.label.length == 1 && k.label[0].isDigit() && k.weight >= 2f
                val digit = k.label.length == 1 && k.label[0].isDigit()
                when {
                    k.hint != null && k.corner -> {
                        Text(k.hint, color = c.hint, fontSize = (10 * sc).sp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 5.dp))
                        Text(text, color = c.text, fontSize = (26 * sc).sp)
                    }
                    k.hint != null -> {
                        Text(k.hint, color = c.hint, fontSize = (10 * sc).sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp))
                        Text(text, color = c.text, fontSize = (25 * sc).sp, modifier = Modifier.padding(top = (14 * sc).dp))
                    }
                    k.isLetter -> Text(text, color = c.text, fontSize = (25 * sc).sp, modifier = Modifier.padding(top = (14 * sc).dp))
                    else -> Text(text, color = c.text, fontSize = if (big) (34 * sc).sp else if (digit) (26 * sc).sp else (22 * sc).sp)
                }
            }
            KeyType.SHIFT -> KeyGlyphIcon(if (shift == Shift.OFF) KeyGlyph.SHIFT else KeyGlyph.SHIFT_FILLED, c.text, iconSize = if (shift == Shift.CAPS) 26.dp else 22.dp)
            KeyType.BACKSPACE -> KeyGlyphIcon(KeyGlyph.BACKSPACE, c.text)
            KeyType.ENTER -> KeyGlyphIcon(KeyGlyph.CHECK, c.text)
            KeyType.LANG -> KeyGlyphIcon(KeyGlyph.GLOBE, c.text)
            KeyType.MIC -> KeyGlyphIcon(KeyGlyph.MIC, c.text)
            KeyType.SPACE ->
                if (k.label == "␣") KeyGlyphIcon(KeyGlyph.SPACE, c.text)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    KeyGlyphIcon(KeyGlyph.CURSOR, c.text, iconSize = 20.dp)
                    Text(k.label, color = c.hint, fontSize = (14 * sc).sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            else -> Text(k.label, color = c.text, fontSize = (16 * sc).sp, maxLines = 1)
        }
    }
}
