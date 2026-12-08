package dev.kbd.ime.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kbd.asr.AsrState

/**
 * Панель голосового ввода (заменяет клавиатуру целиком):
 *  - сверху «Стоп» (закрыть панель), «Очистить» (стереть надиктованное), «Отправить» (Enter / действие поля);
 *  - по центру подсказка или текущая фраза;
 *  - внизу: значок клавиатуры (вернуться к клавишам), круглая кнопка пауза/запуск, стирание по словам.
 * Круглая кнопка: во время записи — анимированные полоски, на паузе — значок микрофона.
 */
@Composable
fun VoicePanel(
    asr: AsrState, modifier: Modifier,
    onStop: () -> Unit, onClear: () -> Unit, onSend: () -> Unit,
    onToggle: () -> Unit, onKeyboard: () -> Unit, onBackspaceWord: () -> Unit,
) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    Column(modifier.background(c.bg).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Стоп", onStop); Pill("Очистить", onClear); Pill("Отправить", onSend)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val msg = when (asr) {
                is AsrState.Listening -> asr.partial.ifBlank { "Диктуйте текст или\nпроизнесите одну из команд выше" }
                AsrState.LoadingModel -> "Загрузка модели…"
                is AsrState.Error -> asr.message
                AsrState.Idle -> ""
            }
            Text(msg, color = if (asr is AsrState.Listening && asr.partial.isNotBlank()) c.text else c.text.copy(alpha = 0.85f),
                fontSize = (19 * sc).sp, textAlign = TextAlign.Center, lineHeight = (26 * sc).sp, modifier = Modifier.padding(horizontal = 12.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(56.dp).clickable(onClick = onKeyboard), contentAlignment = Alignment.CenterStart) {
                KeyGlyphIcon(KeyGlyph.KEYBOARD, c.text, iconSize = 30.dp)
            }
            Box(
                Modifier.size((72 * sc).dp).clip(CircleShape).background(c.text).clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                if (asr is AsrState.Listening || asr == AsrState.LoadingModel) VoiceBars(c.bg, active = asr is AsrState.Listening)
                else KeyGlyphIcon(KeyGlyph.MIC, c.bg, iconSize = 34.dp)
            }
            Box(Modifier.weight(1f).height(56.dp).clickable(onClick = onBackspaceWord), contentAlignment = Alignment.CenterEnd) {
                KeyGlyphIcon(KeyGlyph.BACKSPACE, c.text, iconSize = 30.dp)
            }
        }
    }
}

/** Кнопка-«таблетка» с контуром, как на макете. */
@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    Box(
        Modifier.clip(RoundedCornerShape(50)).border(BorderStroke(1.5.dp, c.text), RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = (18 * sc).dp, vertical = (8 * sc).dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = c.text, fontSize = (19 * sc).sp, maxLines = 1) }
}

/** Пять полосок (две малые точки по краям, три «столбика»): при записи высота колышется — видно, что голос слышен. */
@Composable
private fun VoiceBars(color: Color, active: Boolean) {
    val t = rememberInfiniteTransition(label = "bars")
    val periods = listOf(520, 380, 450, 340, 480)
    val phases = periods.mapIndexed { i, p ->
        t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(p, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(i * 90)), label = "b$i")
    }
    val base = listOf(0.30f, 0.62f, 1f, 0.62f, 0.30f)   // профиль по умолчанию, как на макете
    Canvas(Modifier.size(44.dp)) {
        val bw = size.width / 12f
        val gap = bw * 0.9f
        val total = 5 * bw + 4 * gap
        var x = (size.width - total) / 2f
        for (i in 0 until 5) {
            val k = if (active) base[i] * phases[i].value * 1.25f else base[i]
            val h = (size.height * k).coerceIn(bw, size.height)
            drawRoundRect(color, Offset(x, (size.height - h) / 2f), Size(bw, h), CornerRadius(bw / 2f))
            x += bw + gap
        }
    }
}
