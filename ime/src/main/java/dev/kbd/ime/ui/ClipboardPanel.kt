package dev.kbd.ime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kbd.clipboard.ClipItem
import dev.kbd.ime.mvi.Intent
import dev.kbd.ime.mvi.KeyboardStore

/**
 * Буфер обмена: сверху стрелка «назад», вкладки «недавние» / «сохранённые» и корзина (очистить историю);
 * ниже двухколоночная сетка карточек с меню «⋮» (закрепить/удалить); внизу справа круглая «+» —
 * добавить текущее содержимое системного буфера в «сохранённые».
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipboardPanel(store: KeyboardStore, clips: List<ClipItem>, modifier: Modifier) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    var tab by remember { mutableIntStateOf(0) }                 // 0 — недавние, 1 — сохранённые
    val shown = if (tab == 0) clips else clips.filter { it.pinned }
    var confirmClear by remember { mutableStateOf(false) }       // подтверждение очистки
    var menuFor by remember { mutableStateOf<Long?>(null) }      // карточка с раскрытым меню

    Box(modifier.background(c.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable { store.dispatch(Intent.CloseClipboard) }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(22.dp)) {
                        val w = 2.2.dp.toPx(); val st = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        drawLine(c.text, Offset(size.width, size.height / 2), Offset(1f, size.height / 2), w, StrokeCap.Round)
                        val p = androidx.compose.ui.graphics.Path().apply { moveTo(size.width * 0.45f, size.height * 0.1f); lineTo(1f, size.height / 2); lineTo(size.width * 0.45f, size.height * 0.9f) }
                        drawPath(p, c.text, style = st)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Tab("недавние", tab == 0, clock = true) { tab = 0 }
                Tab("сохранённые", tab == 1, clock = false) { tab = 1 }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(44.dp).clip(CircleShape).clickable { confirmClear = true }, contentAlignment = Alignment.Center) { TrashIcon(c.text) }
            }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (tab == 0) "История пуста. Скопируйте текст, и он появится здесь." else "Закрепите запись через меню или нажмите «+».",
                        color = c.hint, fontSize = (15 * sc).sp, modifier = Modifier.padding(24.dp))
                }
            } else LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2), modifier = Modifier.fillMaxSize(),
                verticalItemSpacing = 8.dp, horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 72.dp),
            ) {
                items(shown, key = { it.id }) { item ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.key)
                            .clickable { store.dispatch(Intent.PickClip(item)) }.padding(start = 12.dp, top = 8.dp, bottom = 10.dp, end = 4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(item.text, color = c.text, fontSize = (17 * sc).sp, lineHeight = (21 * sc).sp, maxLines = 5,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(top = 6.dp))
                            Box(Modifier.size(36.dp).clip(CircleShape).clickable { menuFor = if (menuFor == item.id) null else item.id }, contentAlignment = Alignment.Center) {
                                Text("\u22EE", color = c.text, fontSize = 20.sp)
                            }
                        }
                        if (menuFor == item.id) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(if (item.pinned) "Открепить" else "Закрепить", color = c.accent, fontSize = (14 * sc).sp,
                                modifier = Modifier.clickable { store.dispatch(Intent.PinClip(item.id)); menuFor = null }.padding(vertical = 4.dp))
                            Text("Удалить", color = c.accent, fontSize = (14 * sc).sp,
                                modifier = Modifier.clickable { store.dispatch(Intent.DeleteClip(item.id)); menuFor = null }.padding(vertical = 4.dp))
                        }
                    }
                }
            }
        }
        // Подтверждение поверх панели (обычный диалог в IME нестабилен, поэтому рисуем свой)
        if (confirmClear) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable { confirmClear = false }, contentAlignment = Alignment.Center) {
            Column(
                Modifier.padding(horizontal = 28.dp).clip(RoundedCornerShape(16.dp)).background(c.key).clickable(enabled = false) {}.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Очистить буфер обмена?", color = c.text, fontSize = (19 * sc).sp)
                Spacer(Modifier.height(6.dp))
                Text("Будут удалены недавние записи и текущая копия в буфере телефона. Закреплённые останутся.", color = c.hint, fontSize = (14 * sc).sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Отмена", color = c.text, fontSize = (17 * sc).sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { confirmClear = false }.padding(horizontal = 20.dp, vertical = 10.dp))
                    Text("Очистить", color = c.bg, fontSize = (17 * sc).sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.text)
                            .clickable { store.dispatch(Intent.ClearClips); confirmClear = false }.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
        // «+» — сохранить текущее содержимое буфера
        if (!confirmClear) Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 12.dp).size(56.dp).clip(CircleShape).background(c.text)
                .clickable { store.dispatch(Intent.AddClip); tab = 1 },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(22.dp)) {
                val w = 2.4.dp.toPx()
                drawLine(c.bg, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), w, StrokeCap.Round)
                drawLine(c.bg, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), w, StrokeCap.Round)
            }
        }
    }
}

/** Вкладка-«таблетка»: выбранная залита цветом клавиш. */
@Composable
private fun Tab(text: String, selected: Boolean, clock: Boolean, onClick: () -> Unit) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) c.key else Color.Transparent).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (clock) {
            Canvas(Modifier.size(16.dp)) {
                val w = 1.6.dp.toPx()
                drawCircle(c.text, size.minDimension / 2 - w, style = Stroke(w))
                drawLine(c.text, center, Offset(center.x, center.y - size.height * 0.28f), w, StrokeCap.Round)
                drawLine(c.text, center, Offset(center.x + size.width * 0.22f, center.y), w, StrokeCap.Round)
            }
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (selected) c.text else c.text.copy(alpha = 0.85f), fontSize = (17 * sc).sp, maxLines = 1)
    }
}

@Composable
private fun TrashIcon(color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val k = size.width / 24f; val w = 1.9f * k
        val st = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(3f * k, 6f * k), Offset(21f * k, 6f * k), w, StrokeCap.Round)
        drawLine(color, Offset(9f * k, 3f * k), Offset(15f * k, 3f * k), w, StrokeCap.Round)
        drawRoundRect(color, Offset(5f * k, 6f * k), Size(14f * k, 15f * k), androidx.compose.ui.geometry.CornerRadius(3f * k), style = st)
        drawLine(color, Offset(10f * k, 10f * k), Offset(10f * k, 17f * k), w, StrokeCap.Round)
        drawLine(color, Offset(14f * k, 10f * k), Offset(14f * k, 17f * k), w, StrokeCap.Round)
    }
}
