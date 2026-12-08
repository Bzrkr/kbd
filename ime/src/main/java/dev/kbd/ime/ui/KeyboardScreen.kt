package dev.kbd.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kbd.asr.AsrState
import dev.kbd.coreinput.ToolbarAction
import dev.kbd.ime.layout.*
import dev.kbd.ime.mvi.Intent
import dev.kbd.ime.mvi.KeyboardStore

/** Верхняя панель: порядок СТРОГО как в ТЗ, слева направо. Иконки — в ToolbarIcons.kt. */
private val toolbar = listOf(
    ToolbarAction.HOME, ToolbarAction.SELECT_ALL, ToolbarAction.UP, ToolbarAction.LEFT, ToolbarAction.CLIPBOARD,
    ToolbarAction.RIGHT, ToolbarAction.DOWN, ToolbarAction.COPY, ToolbarAction.PASTE, ToolbarAction.END,
)

/**
 * Корневой экран, адаптивный под устройство (телефоны вроде Honor Magic 8 Pro, складные, планшеты):
 *  - размеры задаются в dp: высота клавишного ряда = 5.8% высоты экрана (46…64dp) в портрете и 11.5% (34…50dp) в ландшафте;
 *  - шрифты и значки масштабируются от ширины экрана (эталон 390dp, диапазон 0.9…1.25);
 *  - на широких экранах (складные/планшеты) клавиатура ограничена 720dp и центрируется;
 *  - отступы под жестовую/кнопочную навигацию и вырез берутся из WindowInsets (edge-to-edge, Android 15/16).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun KeyboardScreen(store: KeyboardStore, onHide: () -> Unit, onSwitchIme: () -> Unit, onSystemBars: (bg: Int, lightIcons: Boolean) -> Unit = { _, _ -> }) {
    val s by store.state.collectAsState()
    val cfg = LocalConfiguration.current
    val portrait = cfg.screenHeightDp > cfg.screenWidthDp
    val h = cfg.screenHeightDp.toFloat()
    val width = minOf(cfg.screenWidthDp, 720).toFloat()
    val sc = (width / 390f).coerceIn(0.9f, 1.25f)
    val rowH = (if (portrait) (h * 0.072f).coerceIn(58f, 80f) else (h * 0.135f).coerceIn(40f, 58f))
    val barH = (if (portrait) 46f else 38f) * sc
    var gridH = rowH * 5
    if (barH * 2 + gridH > h * 0.70f) gridH = h * 0.70f - barH * 2          // страховка для маленьких/необычных экранов
    val c = kbColors()
    val dark = isSystemInDarkTheme()
    SideEffect { onSystemBars(c.bg.toArgb(), dark) }   // нижняя системная полоса красится в цвет клавиатуры

    CompositionLocalProvider(LocalKbColors provides c, LocalKbScale provides sc) {
        Box(Modifier.fillMaxWidth().background(c.bg), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            ) {
                if (s.voiceOpen) VoicePanel(
                    s.asr, Modifier.fillMaxWidth().height((barH * 2 + gridH).dp),
                    onStop = { store.dispatch(Intent.VoiceOpen(false)) }, onClear = { store.dispatch(Intent.VoiceClear) },
                    onSend = { store.dispatch(Intent.VoiceSend) }, onToggle = { store.dispatch(Intent.VoiceToggle) },
                    onKeyboard = { store.dispatch(Intent.VoiceOpen(false)) }, onBackspaceWord = { store.dispatch(Intent.VoiceBackspace) },
                ) else if (s.clipboardOpen) ClipboardPanel(store, s.clips, Modifier.fillMaxWidth().height((barH * 2 + gridH).dp))
                else Column {
                // 1) функциональная панель
                Row(Modifier.fillMaxWidth().height(barH.dp).background(c.bar)) {
                    toolbar.forEach { action ->
                        Box(Modifier.weight(1f).fillMaxHeight().clickable { store.dispatch(Intent.Toolbar(action)) }, contentAlignment = Alignment.Center) {
                            ToolbarIcon(action, c.text)
                        }
                    }
                }
                // 2) эмодзи / подсказки / настройки
                val ctx = LocalContext.current
                SuggestionBar(s.suggestions, s.asr, Modifier.height(barH.dp),
                    onEmoji = { store.dispatch(Intent.ToggleEmoji) },
                    onSettings = { ctx.startActivity(android.content.Intent(ctx, dev.kbd.ime.SettingsActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) },
                    onPick = { store.dispatch(Intent.PickSuggestion(it)) })

                // 3) основная область: буфер / эмодзи / клавиши
                Box(Modifier.height(gridH.dp).fillMaxWidth()) {
                    if (s.emojiOpen) EmojiPanel(onEmoji = { store.dispatch(Intent.Type(it)) }, onBackspace = { store.dispatch(Intent.Backspace) }, onClose = { store.dispatch(Intent.ToggleEmoji) })
                    else KeyGrid(
                        rows = Layouts.of(s.page, s.lang), shift = s.shift, swipeEnabled = s.page == Page.LETTERS,
                        onBackspaceHold = { store.dispatch(Intent.BackspaceWord) },
                        onKey = { k -> store.dispatch(when (k.type) {
                            KeyType.CHAR -> Intent.Type(k.label)
                            KeyType.SPACE -> Intent.Type(" ")
                            KeyType.BACKSPACE -> Intent.Backspace
                            KeyType.ENTER -> Intent.Enter
                            KeyType.SHIFT -> Intent.ShiftTap
                            KeyType.TO_SYMBOLS -> Intent.SetPage(if (s.page == Page.SYMBOLS) Page.LETTERS else Page.SYMBOLS)
                            KeyType.TO_LETTERS -> Intent.SetPage(Page.LETTERS)
                            KeyType.TO_NUMPAD -> Intent.SetPage(Page.NUMPAD)
                            KeyType.LANG -> Intent.ToggleLang
                            KeyType.MIC -> Intent.Mic
                            KeyType.SPACER -> Intent.InputChanged
                        }) },
                        onLong = { k -> k.hint?.let { store.dispatch(Intent.Type(it)) } },
                        onSwipe = { path, geo -> store.dispatch(Intent.Swipe(path, geo)) },
                        onCursorMode = { store.dispatch(Intent.CursorPanel(it)) },
                        onCursorStep = { dx, dy ->
                            repeat(kotlin.math.abs(dx)) { store.dispatch(Intent.Toolbar(if (dx < 0) ToolbarAction.LEFT else ToolbarAction.RIGHT)) }
                            repeat(kotlin.math.abs(dy)) { store.dispatch(Intent.Toolbar(if (dy < 0) ToolbarAction.UP else ToolbarAction.DOWN)) }
                        },
                    )
                    // Панель курсора поверх клавиш: события касания идут в KeyGrid (жест уже начат там), панель их не перехватывает
                    if (s.cursorOpen) Box(Modifier.matchParentSize().background(c.bg), contentAlignment = Alignment.TopCenter) {
                        Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            CursorHintIcon(c.hint, iconSize = (30 * sc).dp)
                            Text("Перемещайте курсор пальцем", color = c.text, fontSize = (19 * sc).sp, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun SuggestionBar(suggestions: List<String>, asr: AsrState, modifier: Modifier, onEmoji: () -> Unit, onSettings: () -> Unit, onPick: (String) -> Unit) {
    val c = LocalKbColors.current
    val sc = LocalKbScale.current
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clickable { onEmoji() }.padding(4.dp)) { SmileyIcon(c.text) }
        // состояние записи показывает только панель голосового ввода; здесь — всегда подсказки
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
            suggestions.forEach { Text(it, color = c.text, fontSize = (17 * sc).sp, modifier = Modifier.clickable { onPick(it) }.padding(8.dp)) }
        }
        Box(Modifier.clickable { onSettings() }.padding(4.dp)) { GearIcon(c.text) }
    }
}

