package com.pyusic.app.ui.classic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pyusic.app.ui.tui.Glyphs

/**
 * Vector icons of the "Classic" style, drawn with Canvas paths on a 24 x 24 grid (no icon library, no Material Icons).
 * They are decorative: the accessible name always lives on the button that hosts them.
 */
enum class ClassicIcon {
    Play, Pause, Next, Prev, Shuffle, Repeat, RepeatOne, More, Queue, Search, Add, Close, Back, ChevronDown, ChevronUp, ChevronRight,
    HeartOn, HeartOff, RadioOn, RadioOff, Download, Downloaded, Timer, Check, Home, Library, Settings, Alert,
}

/** The icon that replaces a text glyph in the Classic style, or null when the glyph stays text. */
fun classicIconFor(glyph: String): ClassicIcon? = when (glyph) {
    Glyphs.PLAY -> ClassicIcon.Play
    Glyphs.PAUSE -> ClassicIcon.Pause
    Glyphs.NEXT -> ClassicIcon.Next
    Glyphs.PREV -> ClassicIcon.Prev
    Glyphs.SHUFFLE -> ClassicIcon.Shuffle
    Glyphs.REPEAT -> ClassicIcon.Repeat
    Glyphs.REPEAT_ONE -> ClassicIcon.RepeatOne
    Glyphs.MENU -> ClassicIcon.More
    Glyphs.QUEUE -> ClassicIcon.Queue
    Glyphs.SEARCH -> ClassicIcon.Search
    Glyphs.ADD -> ClassicIcon.Add
    Glyphs.CLEAR -> ClassicIcon.Close
    Glyphs.BACK -> ClassicIcon.Back
    Glyphs.COLLAPSE -> ClassicIcon.ChevronDown
    Glyphs.EXPAND -> ClassicIcon.ChevronUp
    Glyphs.OPEN -> ClassicIcon.ChevronRight
    Glyphs.FAV_ON -> ClassicIcon.HeartOn
    Glyphs.FAV_OFF -> ClassicIcon.HeartOff
    Glyphs.RADIO_ON -> ClassicIcon.RadioOn
    Glyphs.RADIO_OFF -> ClassicIcon.RadioOff
    Glyphs.DOWNLOADING -> ClassicIcon.Download
    Glyphs.DOWNLOADED -> ClassicIcon.Downloaded
    Glyphs.SLEEP -> ClassicIcon.Timer
    Glyphs.CHECK -> ClassicIcon.Check
    Glyphs.ERROR -> ClassicIcon.Alert
    else -> null
}

@Composable
fun ClassicIconView(icon: ClassicIcon, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier.size(size)) { drawClassicIcon(icon, tint) }
}

private fun DrawScope.drawClassicIcon(icon: ClassicIcon, c: Color) {
    val s = size.minDimension / 24f
    fun o(x: Float, y: Float) = Offset(x * s, y * s)
    val sw = 2f * s
    val line = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun poly(vararg p: Float, close: Boolean = false): Path = Path().apply {
        moveTo(p[0] * s, p[1] * s)
        var i = 2
        while (i < p.size) { lineTo(p[i] * s, p[i + 1] * s); i += 2 }
        if (close) close()
    }
    fun fillPoly(vararg p: Float) = drawPath(poly(*p, close = true), c, style = Fill)
    fun roundBar(x: Float, y: Float, w: Float, h: Float, r: Float) =
        drawRoundRect(c, o(x, y), Size(w * s, h * s), CornerRadius(r * s))
    fun stroke(path: Path) = drawPath(path, c, style = line)
    fun arrowHead(tipX: Float, tipY: Float, dx: Float, dy: Float) {
        // chevron arrow head pointing along (dx, dy); (dx, dy) is axis-aligned
        val p = Path().apply {
            moveTo((tipX - 3 * dx - 3 * dy) * s, (tipY - 3 * dy - 3 * dx) * s)
            lineTo(tipX * s, tipY * s)
            lineTo((tipX - 3 * dx + 3 * dy) * s, (tipY - 3 * dy + 3 * dx) * s)
        }
        stroke(p)
    }
    when (icon) {
        ClassicIcon.Play -> fillPoly(7f, 4f, 20f, 12f, 7f, 20f)
        ClassicIcon.Pause -> { roundBar(6f, 4f, 4.5f, 16f, 1.2f); roundBar(13.5f, 4f, 4.5f, 16f, 1.2f) }
        ClassicIcon.Next -> { fillPoly(5f, 5f, 16f, 12f, 5f, 19f); roundBar(16.5f, 5f, 3f, 14f, 1f) }
        ClassicIcon.Prev -> { fillPoly(19f, 5f, 8f, 12f, 19f, 19f); roundBar(4.5f, 5f, 3f, 14f, 1f) }
        ClassicIcon.Shuffle -> {
            stroke(poly(3f, 7f, 7f, 7f, 15f, 17f, 19f, 17f)); stroke(poly(3f, 17f, 7f, 17f, 10f, 13f))
            stroke(poly(13f, 11f, 15f, 7f, 19f, 7f)); arrowHead(21f, 7f, 1f, 0f); arrowHead(21f, 17f, 1f, 0f)
        }
        ClassicIcon.Repeat, ClassicIcon.RepeatOne -> {
            stroke(poly(4f, 11f, 4f, 8f, 7f, 6f, 19f, 6f)); arrowHead(21f, 6f, 1f, 0f)
            stroke(poly(20f, 13f, 20f, 16f, 17f, 18f, 5f, 18f)); arrowHead(3f, 18f, -1f, 0f)
            if (icon == ClassicIcon.RepeatOne) stroke(poly(11f, 10.5f, 12.5f, 9.5f, 12.5f, 14.5f))
        }
        ClassicIcon.More -> { drawCircle(c, 2f * s, o(12f, 5f)); drawCircle(c, 2f * s, o(12f, 12f)); drawCircle(c, 2f * s, o(12f, 19f)) }
        ClassicIcon.Queue -> {
            roundBar(3f, 5f, 18f, 2f, 1f); roundBar(3f, 11f, 12f, 2f, 1f); roundBar(3f, 17f, 12f, 2f, 1f)
            fillPoly(17f, 11f, 22f, 15f, 17f, 19f)
        }
        ClassicIcon.Search -> { drawCircle(c, 6.5f * s, o(10f, 10f), style = line); stroke(poly(15f, 15f, 20.5f, 20.5f)) }
        ClassicIcon.Add -> { stroke(poly(12f, 5f, 12f, 19f)); stroke(poly(5f, 12f, 19f, 12f)) }
        ClassicIcon.Close -> { stroke(poly(6f, 6f, 18f, 18f)); stroke(poly(18f, 6f, 6f, 18f)) }
        ClassicIcon.Back -> { stroke(poly(20f, 12f, 5f, 12f)); stroke(poly(11f, 6f, 5f, 12f, 11f, 18f)) }
        ClassicIcon.ChevronDown -> stroke(poly(5f, 9f, 12f, 16f, 19f, 9f))
        ClassicIcon.ChevronUp -> stroke(poly(5f, 15f, 12f, 8f, 19f, 15f))
        ClassicIcon.ChevronRight -> stroke(poly(9f, 5f, 16f, 12f, 9f, 19f))
        ClassicIcon.HeartOn, ClassicIcon.HeartOff -> {
            val p = Path().apply {
                moveTo(12f * s, 20.5f * s)
                cubicTo(4f * s, 14.5f * s, 2.5f * s, 11f * s, 2.5f * s, 8.2f * s)
                cubicTo(2.5f * s, 5.4f * s, 4.6f * s, 3.5f * s, 7.2f * s, 3.5f * s)
                cubicTo(9.2f * s, 3.5f * s, 11f * s, 4.6f * s, 12f * s, 6.4f * s)
                cubicTo(13f * s, 4.6f * s, 14.8f * s, 3.5f * s, 16.8f * s, 3.5f * s)
                cubicTo(19.4f * s, 3.5f * s, 21.5f * s, 5.4f * s, 21.5f * s, 8.2f * s)
                cubicTo(21.5f * s, 11f * s, 20f * s, 14.5f * s, 12f * s, 20.5f * s)
                close()
            }
            if (icon == ClassicIcon.HeartOn) drawPath(p, c, style = Fill) else drawPath(p, c, style = line)
        }
        ClassicIcon.RadioOn -> { drawCircle(c, 8.5f * s, o(12f, 12f), style = line); drawCircle(c, 4.5f * s, o(12f, 12f)) }
        ClassicIcon.RadioOff -> drawCircle(c, 8.5f * s, o(12f, 12f), style = line)
        ClassicIcon.Download -> { stroke(poly(12f, 4f, 12f, 15f)); stroke(poly(7f, 10.5f, 12f, 15.5f, 17f, 10.5f)); stroke(poly(5f, 20f, 19f, 20f)) }
        ClassicIcon.Downloaded -> { stroke(poly(6f, 10f, 10.5f, 14.5f, 18f, 5.5f)); stroke(poly(5f, 20f, 19f, 20f)) }
        ClassicIcon.Timer -> { drawCircle(c, 8.5f * s, o(12f, 13f), style = line); stroke(poly(12f, 8.5f, 12f, 13f, 15f, 15f)); stroke(poly(9.5f, 2.8f, 14.5f, 2.8f)) }
        ClassicIcon.Check -> stroke(poly(5f, 12.5f, 10f, 17.5f, 19f, 7f))
        ClassicIcon.Alert -> { stroke(poly(12f, 5f, 12f, 14f)); drawCircle(c, 1.4f * s, o(12f, 18.5f)) }
        ClassicIcon.Home -> {
            val p = Path().apply {
                moveTo(12f * s, 3f * s); lineTo(21.5f * s, 11.5f * s); lineTo(19f * s, 11.5f * s); lineTo(19f * s, 20f * s)
                lineTo(14.5f * s, 20f * s); lineTo(14.5f * s, 14f * s); lineTo(9.5f * s, 14f * s); lineTo(9.5f * s, 20f * s)
                lineTo(5f * s, 20f * s); lineTo(5f * s, 11.5f * s); lineTo(2.5f * s, 11.5f * s); close()
            }
            drawPath(p, c, style = Fill)
        }
        ClassicIcon.Library -> {
            roundBar(3f, 4f, 4.5f, 16f, 1.2f); roundBar(9.5f, 4f, 4.5f, 16f, 1.2f)
            drawPath(poly(16.2f, 5.5f, 20f, 4.6f, 22f, 18.6f, 18.2f, 19.6f, close = true), c, style = Fill)
        }
        ClassicIcon.Settings -> {
            drawCircle(c, 3.2f * s, o(12f, 12f), style = line)
            drawCircle(c, 7f * s, o(12f, 12f), style = line)
            for (k in 0 until 8) {
                val a = Math.toRadians(k * 45.0)
                val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
                stroke(poly(12f + 8f * ca, 12f + 8f * sa, 12f + 10.2f * ca, 12f + 10.2f * sa))
            }
        }
    }
}

/**
 * A text glyph in the TUI styles; in the Classic style the matching drawn icon (same size as the text) when there is one.
 * Decorative: the accessible name belongs to the parent.
 */
@Composable
fun GlyphText(
    glyph: String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    softWrap: Boolean = false,
) {
    val icon = if (com.pyusic.app.ui.theme.isClassicStyle()) classicIconFor(glyph) else null
    if (icon != null) {
        val d = with(androidx.compose.ui.platform.LocalDensity.current) { (style.fontSize.toDp() * 1.25f) }
        ClassicIconView(icon, color, modifier.androidx_clear(), d)
    } else androidx.compose.material3.Text(glyph, style = style, color = color, maxLines = maxLines, softWrap = softWrap, modifier = modifier.androidx_clear())
}

private fun Modifier.androidx_clear(): Modifier = this.then(Modifier.clearAndSetSemantics { })
