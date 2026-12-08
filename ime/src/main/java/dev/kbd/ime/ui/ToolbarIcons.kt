package dev.kbd.ime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kbd.coreinput.ToolbarAction

/**
 * Контурные иконки верхней панели, нарисованные векторно (сетка 24×24, штрих 2, скруглённые концы) —
 * без внешних иконочных библиотек, масштабируются под любую плотность.
 */
@Composable
fun ToolbarIcon(action: ToolbarAction, color: Color, modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier.size(iconSize * LocalKbScale.current)) {
        val k = size.width / 24f
        val st = Stroke(width = 2f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * k, y * k)
        fun poly(vararg p: Float) = Path().apply {
            moveTo(p[0] * k, p[1] * k); for (i in 2 until p.size step 2) lineTo(p[i] * k, p[i + 1] * k)
        }
        fun DrawScope.rr(x: Float, y: Float, w: Float, h: Float, r: Float, style: Stroke = st) =
            drawRoundRect(color, o(x, y), Size(w * k, h * k), CornerRadius(r * k), style = style)

        when (action) {
            ToolbarAction.HOME -> {                      // |<
                drawLine(color, o(6f, 5f), o(6f, 19f), 2f * k, StrokeCap.Round)
                drawPath(poly(18f, 5f, 10f, 12f, 18f, 19f), color, style = st)
            }
            ToolbarAction.END -> {                       // >|
                drawLine(color, o(18f, 5f), o(18f, 19f), 2f * k, StrokeCap.Round)
                drawPath(poly(6f, 5f, 14f, 12f, 6f, 19f), color, style = st)
            }
            ToolbarAction.SELECT_ALL -> {                // пунктирная рамка + квадрат внутри
                rr(3f, 3f, 18f, 18f, 3f, Stroke(2f * k, cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.2f * k, 2.4f * k))))
                rr(8.5f, 8.5f, 7f, 7f, 1.2f)
            }
            ToolbarAction.UP -> drawPath(poly(5f, 15f, 12f, 8f, 19f, 15f), color, style = st)
            ToolbarAction.DOWN -> drawPath(poly(5f, 9f, 12f, 16f, 19f, 9f), color, style = st)
            ToolbarAction.LEFT -> drawPath(poly(15f, 5f, 8f, 12f, 15f, 19f), color, style = st)
            ToolbarAction.RIGHT -> drawPath(poly(9f, 5f, 16f, 12f, 9f, 19f), color, style = st)
            ToolbarAction.CLIPBOARD -> {                 // планшет со скрепкой и тремя строками
                rr(5f, 5f, 14f, 16f, 3f)
                rr(9f, 3f, 6f, 4f, 1.4f)
                drawLine(color, o(9f, 11f), o(15f, 11f), 2f * k, StrokeCap.Round)
                drawLine(color, o(9f, 14.5f), o(15f, 14.5f), 2f * k, StrokeCap.Round)
                drawLine(color, o(9f, 18f), o(15f, 18f), 2f * k, StrokeCap.Round)
            }
            ToolbarAction.COPY -> {                      // два перекрывающихся квадрата
                val back = Path().apply {
                    moveTo(9f * k, 9f * k); lineTo(9f * k, 6f * k); quadraticBezierTo(9f * k, 3f * k, 12f * k, 3f * k)
                    lineTo(18f * k, 3f * k); quadraticBezierTo(21f * k, 3f * k, 21f * k, 6f * k)
                    lineTo(21f * k, 12f * k); quadraticBezierTo(21f * k, 15f * k, 18f * k, 15f * k); lineTo(15f * k, 15f * k)
                }
                drawPath(back, color, style = st)
                rr(3f, 9f, 12f, 12f, 3f)
            }
            ToolbarAction.PASTE -> {                     // лист с загнутым углом и «+»
                val page = Path().apply {
                    moveTo(13f * k, 3f * k); lineTo(8f * k, 3f * k); quadraticBezierTo(5f * k, 3f * k, 5f * k, 6f * k)
                    lineTo(5f * k, 18f * k); quadraticBezierTo(5f * k, 21f * k, 8f * k, 21f * k); lineTo(11f * k, 21f * k)
                    moveTo(13f * k, 3f * k); lineTo(19f * k, 9f * k); lineTo(19f * k, 11f * k)
                    moveTo(13f * k, 3f * k); lineTo(13f * k, 7f * k); quadraticBezierTo(13f * k, 9f * k, 15f * k, 9f * k); lineTo(19f * k, 9f * k)
                }
                drawPath(page, color, style = st)
                drawCircle(color, 4.5f * k, o(17f, 17f), style = st)
                drawLine(color, o(17f, 15f), o(17f, 19f), 2f * k, StrokeCap.Round)
                drawLine(color, o(15f, 17f), o(19f, 17f), 2f * k, StrokeCap.Round)
            }
        }
    }
}

/** Смайлик: круг, две точки-глаза, дуга-улыбка (контурный стиль, как на макете). */
@Composable
fun SmileyIcon(color: Color, modifier: Modifier = Modifier, iconSize: Dp = 26.dp) {
    Canvas(modifier.size(iconSize * LocalKbScale.current)) {
        val k = size.width / 24f
        val st = Stroke(width = 1.9f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(color, 10f * k, Offset(12f * k, 12f * k), style = st)
        drawCircle(color, 1.1f * k, Offset(8.6f * k, 9.6f * k))
        drawCircle(color, 1.1f * k, Offset(15.4f * k, 9.6f * k))
        val smile = Path().apply {
            moveTo(7.6f * k, 14f * k); quadraticBezierTo(12f * k, 19f * k, 16.4f * k, 14f * k)
        }
        drawPath(smile, color, style = st)
    }
}

/** Шестерёнка настроек: 8 зубцов и круг в центре. */
@Composable
fun GearIcon(color: Color, modifier: Modifier = Modifier, iconSize: Dp = 26.dp) {
    Canvas(modifier.size(iconSize * LocalKbScale.current)) {
        val k = size.width / 24f
        val st = Stroke(width = 1.9f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = 12f * k; val cy = 12f * k
        fun pt(deg: Float, r: Float): Offset {
            val a = Math.toRadians(deg.toDouble())
            return Offset(cx + (r * k * Math.cos(a)).toFloat(), cy + (r * k * Math.sin(a)).toFloat())
        }
        val path = Path()
        for (i in 0 until 8) {
            val a = i * 45f
            val pts = listOf(pt(a - 17f, 8f), pt(a - 11f, 10.6f), pt(a + 11f, 10.6f), pt(a + 17f, 8f))
            pts.forEachIndexed { j, p -> if (i == 0 && j == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        }
        path.close()
        drawPath(path, color, style = st)
        drawCircle(color, 3.4f * k, Offset(cx, cy), style = st)
    }
}

/** Значки клавиш (контурные, 24×24): globe, mic, cursor, check, backspace, shift, space. */
enum class KeyGlyph { GLOBE, MIC, CURSOR, CHECK, BACKSPACE, SHIFT, SHIFT_FILLED, SPACE, KEYBOARD }

@Composable
fun KeyGlyphIcon(glyph: KeyGlyph, color: Color, modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier.size(iconSize * LocalKbScale.current)) {
        val k = size.width / 24f
        val w = 1.9f * k
        val st = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * k, y * k)
        fun poly(vararg p: Float, close: Boolean = false) = Path().apply {
            moveTo(p[0] * k, p[1] * k); for (i in 2 until p.size step 2) lineTo(p[i] * k, p[i + 1] * k); if (close) close()
        }
        when (glyph) {
            KeyGlyph.GLOBE -> {
                drawCircle(color, 10f * k, o(12f, 12f), style = st)
                drawOval(color, o(8f, 2f), Size(8f * k, 20f * k), style = st)
                drawLine(color, o(2f, 12f), o(22f, 12f), w, StrokeCap.Round)
            }
            KeyGlyph.MIC -> {
                drawRoundRect(color, o(9f, 2.5f), Size(6f * k, 12f * k), CornerRadius(3f * k), style = st)
                val u = Path().apply {
                    moveTo(5.5f * k, 11f * k); lineTo(5.5f * k, 12f * k)
                    cubicTo(5.5f * k, 15.8f * k, 8.4f * k, 18.5f * k, 12f * k, 18.5f * k)
                    cubicTo(15.6f * k, 18.5f * k, 18.5f * k, 15.8f * k, 18.5f * k, 12f * k); lineTo(18.5f * k, 11f * k)
                }
                drawPath(u, color, style = st)
                drawLine(color, o(12f, 18.5f), o(12f, 21.5f), w, StrokeCap.Round)
                drawLine(color, o(8.5f, 21.5f), o(15.5f, 21.5f), w, StrokeCap.Round)
            }
            KeyGlyph.CURSOR -> {                          // I-образный курсор
                drawLine(color, o(12f, 4f), o(12f, 20f), w, StrokeCap.Round)
                drawLine(color, o(9f, 4f), o(15f, 4f), w, StrokeCap.Round)
                drawLine(color, o(9f, 20f), o(15f, 20f), w, StrokeCap.Round)
            }
            KeyGlyph.KEYBOARD -> {                        // контур клавиатуры с точками клавиш
                drawRoundRect(color, o(2f, 5f), Size(20f * k, 14f * k), CornerRadius(2.5f * k), style = st)
                for (r in 0..1) for (cI in 0..3) drawCircle(color, 0.9f * k, o(6f + cI * 4f, 9f + r * 3.2f))
                drawLine(color, o(8f, 16f), o(16f, 16f), w, StrokeCap.Round)
            }
            KeyGlyph.CHECK -> drawPath(poly(3.5f, 12.5f, 9.5f, 18.5f, 20.5f, 6f), color, style = Stroke(2.2f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
            KeyGlyph.BACKSPACE -> {
                val tag = Path().apply {
                    moveTo(9f * k, 5f * k); lineTo(19f * k, 5f * k); quadraticBezierTo(22f * k, 5f * k, 22f * k, 8f * k)
                    lineTo(22f * k, 16f * k); quadraticBezierTo(22f * k, 19f * k, 19f * k, 19f * k); lineTo(9f * k, 19f * k)
                    lineTo(2f * k, 12f * k); close()
                }
                drawPath(tag, color, style = st)
                drawLine(color, o(11.5f, 9.5f), o(16.5f, 14.5f), w, StrokeCap.Round)
                drawLine(color, o(16.5f, 9.5f), o(11.5f, 14.5f), w, StrokeCap.Round)
            }
            KeyGlyph.SHIFT, KeyGlyph.SHIFT_FILLED -> {
                val arrow = poly(12f, 3f, 21f, 13f, 16f, 13f, 16f, 20f, 8f, 20f, 8f, 13f, 3f, 13f, close = true)
                if (glyph == KeyGlyph.SHIFT_FILLED) drawPath(arrow, color) else drawPath(arrow, color, style = st)
            }
            KeyGlyph.SPACE -> drawPath(poly(4f, 11f, 4f, 16f, 20f, 16f, 20f, 11f), color, style = st)
        }
    }
}

/** Значок подсказки панели курсора: рука с указательным пальцем и стрелками влево-вправо над ней. */
@Composable
fun CursorHintIcon(color: Color, modifier: Modifier = Modifier, iconSize: Dp = 28.dp) {
    Canvas(modifier.size(iconSize)) {
        val k = size.width / 24f
        val w = 1.4f * k
        fun o(x: Float, y: Float) = Offset(x * k, y * k)
        // стрелки
        drawLine(color, o(2.5f, 3.5f), o(9f, 3.5f), w, StrokeCap.Round)
        drawLine(color, o(2.5f, 3.5f), o(4.5f, 2f), w, StrokeCap.Round); drawLine(color, o(2.5f, 3.5f), o(4.5f, 5f), w, StrokeCap.Round)
        drawLine(color, o(15f, 3.5f), o(21.5f, 3.5f), w, StrokeCap.Round)
        drawLine(color, o(21.5f, 3.5f), o(19.5f, 2f), w, StrokeCap.Round); drawLine(color, o(21.5f, 3.5f), o(19.5f, 5f), w, StrokeCap.Round)
        // указательный палец и ладонь
        drawRoundRect(color, o(10.2f, 5.5f), Size(3.2f * k, 10f * k), CornerRadius(1.6f * k))
        drawRoundRect(color, o(7f, 12.5f), Size(12f * k, 9.5f * k), CornerRadius(4f * k))
        drawRoundRect(color, o(13.2f, 10.8f), Size(2.8f * k, 6f * k), CornerRadius(1.4f * k))
        drawRoundRect(color, o(15.8f, 11.8f), Size(2.8f * k, 6f * k), CornerRadius(1.4f * k))
    }
}
