package dev.kbd.ime.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Панель эмодзи: вкладки-категории, сетка, кнопки «ABC» (вернуться) и «⌫».
 * Список статический и офлайновый; для полной коллекции Unicode можно вынести его в assets.
 */
@Composable
fun EmojiPanel(onEmoji: (String) -> Unit, onBackspace: () -> Unit, onClose: () -> Unit) {
    val c = LocalKbColors.current
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("kbd", Context.MODE_PRIVATE) }
    // «Недавние»: до 40 последних выбранных эмодзи, новые первыми; хранятся только на устройстве
    var recent by remember { mutableStateOf(prefs.getString("emoji_recent", "").orEmpty().split(' ').filter { it.isNotEmpty() }) }
    // вкладка 0 — недавние, дальше основные разделы; если недавних нет, открываем «Смайлы»
    var tab by remember { mutableIntStateOf(if (recent.isEmpty()) 1 else 0) }
    val tabs = remember { listOf(EmojiCategory("🕘", "Недавние", emptyList())) + EmojiCategories }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ABC", color = c.accent, fontSize = 14.sp, modifier = Modifier.clickable { onClose() }.padding(10.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {   // вкладок много — полоса прокручивается
                tabs.forEachIndexed { i, cat ->
                    Box(Modifier.width(44.dp).clickable { tab = i }.background(if (i == tab) c.special else c.bg).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Text(cat.icon, fontSize = 20.sp)
                    }
                }
            }
            Text("⌫", color = c.text, fontSize = 20.sp, modifier = Modifier.clickable { onBackspace() }.padding(10.dp))
        }
        Text(tabs[tab].title, color = c.hint, fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp, top = 2.dp))
        val items = if (tab == 0) recent else tabs[tab].emojis
        if (tab == 0 && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Здесь появятся эмодзи, которые вы используете", color = c.hint, fontSize = 14.sp) }
        } else LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
            items(items, key = { it }) { e ->
                Box(Modifier.height(44.dp).clickable {
                    onEmoji(e)
                    recent = (listOf(e) + recent.filter { it != e }).take(40)
                    prefs.edit().putString("emoji_recent", recent.joinToString(" ")).apply()
                }, contentAlignment = Alignment.Center) { Text(e, fontSize = 24.sp) }
            }
        }
    }
}
