package dev.kbd.ime.ui

import androidx.compose.foundation.background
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

private val categories = listOf(
    "😀" to "😀 😃 😄 😁 😆 😅 😂 🤣 🙂 😉 😊 😇 🥰 😍 🤩 😘 😋 😛 😜 🤪 🤔 🤨 😐 😑 😶 🙄 😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤫 🥱 😴 😷 🤒 🤕 🤢 🤮 🥳 😎 🤓 🧐",
    "👍" to "👍 👎 👌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 🤚 🖐 🖖 👋 🤝 🙏 ✍️ 💪 👏 🙌 👐 🤲 🫶 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💕 💞 💓 💗 💖 💘 💝",
    "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🦆 🦉 🐴 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🐬 🐳 🐟 🌵 🌲 🌳 🌴 🌸 🌹 🌻 🍀 🍁",
    "🍔" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥝 🍅 🥑 🥕 🌽 🍞 🧀 🍳 🥞 🥓 🍔 🍟 🍕 🌭 🌮 🍣 🍜 🍩 🍪 🎂 🍰 🍫 🍬 ☕ 🍵 🍺 🍷",
    "⚽" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🎱 🏓 🥊 🎯 🎮 🎲 🎵 🎶 🎤 🎧 🎸 🚗 🚕 🚌 🚲 ✈️ 🚀 🚁 ⛵ 🏠 🏢 ⌚ 📱 💻 ⌨️ 📷 💡 🔑 🎁 🔥 ⭐ ✨ 🎉 ✅ ❌ ⚠️",
)

/**
 * Панель эмодзи: вкладки-категории, сетка, кнопки «ABC» (вернуться) и «⌫».
 * Список статический и офлайновый; для полной коллекции Unicode можно вынести его в assets.
 */
@Composable
fun EmojiPanel(onEmoji: (String) -> Unit, onBackspace: () -> Unit, onClose: () -> Unit) {
    val c = LocalKbColors.current
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ABC", color = c.accent, fontSize = 14.sp, modifier = Modifier.clickable { onClose() }.padding(10.dp))
            categories.forEachIndexed { i, (icon, _) ->
                Box(Modifier.weight(1f).clickable { tab = i }.background(if (i == tab) c.special else c.bg).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(icon, fontSize = 20.sp)
                }
            }
            Text("⌫", color = c.text, fontSize = 20.sp, modifier = Modifier.clickable { onBackspace() }.padding(10.dp))
        }
        val items = remember(tab) { categories[tab].second.split(' ') }
        LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
            items(items) { e ->
                Box(Modifier.height(44.dp).clickable { onEmoji(e) }, contentAlignment = Alignment.Center) { Text(e, fontSize = 24.sp) }
            }
        }
    }
}
