package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ahadgitit.ledger.core.Brain
import io.github.ahadgitit.ledger.core.short
import kotlin.math.*

private fun DrawScope.label(m: TextMeasurer, s: String, x: Float, y: Float, color: Color = C.muted, align: Float = 0.5f, mono: Boolean = false, plate: Boolean = false) {
    val l = m.measure(s, (if (mono) T.numS else T.cap).copy(color = color), maxLines = 1); val w = l.size.width
    val at = Offset((x - w * align).coerceIn(0f, max(0f, size.width - w)), y)
    if (plate) drawRect(C.panel, at - Offset(2.dp.toPx(), 0f), Size(w + 4.dp.toPx(), l.size.height.toFloat()))
    drawText(l, topLeft = at)
}
private fun nice(v: Double): Double { if (v <= 0) return 1.0; val p = 10.0.pow(floor(log10(v))); return listOf(1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 8.0, 10.0).first { it * p >= v - 1e-9 } * p }

/** Upright bars. each writes every figure where there is room, not only the picked or tallest one. usual draws a tick on each one; the picked bar wears its figure. */
@Composable fun Bars(v: List<Double>, labels: List<String>, desc: String, modifier: Modifier = Modifier, h: Dp = 132.dp, sel: Int? = null, each: Boolean = false, usual: List<Double>? = null, line: Double? = null, lineText: String? = null, color: (Int) -> Color = { C.accent }, onSel: ((Int) -> Unit)? = null) {
    val m = rememberTextMeasurer(); val tap by rememberUpdatedState(onSel)
    Canvas(modifier.fillMaxWidth().height(h).semantics { contentDescription = desc }.then(if (onSel != null) Modifier.pointerInput(v.size) { detectTapGestures { tap?.invoke((it.x / size.width * v.size).toInt().coerceIn(0, v.size - 1)) } } else Modifier)) {
        if (v.isEmpty()) return@Canvas
        val top = 20.dp.toPx(); val bottom = size.height - 20.dp.toPx(); val mx = max(max(v.max(), usual?.max() ?: 0.0), line ?: 0.0).let { if (it <= 0) 1.0 else it }
        val slot = size.width / v.size; val bw = min(slot * 0.64f, 28.dp.toPx())
        fun y(x: Double) = (bottom - (bottom - top) * (x / mx)).toFloat()
        val r = min(4.dp.toPx(), bw / 2)
        drawLine(C.axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        v.forEachIndexed { i, x ->
            val cx = slot * (i + 0.5f); val l = cx - bw / 2
            if (x > 0) { val t = min(y(x), bottom - 2.dp.toPx()); drawPath(Path().apply { addRoundRect(RoundRect(Rect(l, t, l + bw, bottom), topLeft = CornerRadius(r), topRight = CornerRadius(r))) }, color(i).copy(alpha = if (sel == null || sel == i) 1f else 0.5f)) }
            usual?.getOrNull(i)?.takeIf { it > 0 }?.let { u -> drawLine(C.panel, Offset(l - 3.dp.toPx(), y(u)), Offset(l + bw + 3.dp.toPx(), y(u)), 5.dp.toPx()); drawLine(C.ink2, Offset(l - 3.dp.toPx(), y(u)), Offset(l + bw + 3.dp.toPx(), y(u)), 2.dp.toPx()) }
            labels.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { label(m, it, cx, bottom + 4.dp.toPx(), if (sel == i) C.ink else C.muted) }
        }
        line?.takeIf { it > 0 }?.let { drawLine(C.ink2, Offset(0f, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))); if (lineText != null) label(m, lineText, 0f, y(it) - 18.dp.toPx(), C.ink2, 0f) }
        val show = if (each && slot >= 32.dp.toPx()) v.indices.toList() else listOf(sel ?: v.indices.maxBy { v[it] })
        for (k in show) if (v[k] > 0) label(m, short(v[k]), slot * (k + 0.5f), min(y(v[k]), usual?.getOrNull(k)?.let { y(it) } ?: Float.MAX_VALUE) - 18.dp.toPx(), C.ink, mono = true, plate = true)
    }
}

/** Bars split by part, bottom first, with a surface gap between parts. */
@Composable fun Stacks(v: List<List<Double>>, colors: List<Color>, labels: List<String>, desc: String, modifier: Modifier = Modifier, h: Dp = 140.dp, sel: Int? = null, each: Boolean = false, onSel: ((Int) -> Unit)? = null) {
    val m = rememberTextMeasurer(); val tap by rememberUpdatedState(onSel)
    Canvas(modifier.fillMaxWidth().height(h).semantics { contentDescription = desc }.then(if (onSel != null) Modifier.pointerInput(v.size) { detectTapGestures { tap?.invoke((it.x / size.width * v.size).toInt().coerceIn(0, v.size - 1)) } } else Modifier)) {
        if (v.isEmpty()) return@Canvas
        val top = 20.dp.toPx(); val bottom = size.height - 20.dp.toPx(); val sums = v.map { p -> p.sumOf { max(0.0, it) } }; val mx = sums.max().let { if (it <= 0) 1.0 else it }; val slot = size.width / v.size; val bw = min(slot * 0.64f, 28.dp.toPx()); val g = 2.dp.toPx()
        drawLine(C.axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        v.forEachIndexed { i, p ->
            var y = bottom; val l = slot * (i + 0.5f) - bw / 2; val lastPart = p.indexOfLast { it > 0 }
            p.forEachIndexed { k, x -> if (x > 0) { val ph = ((bottom - top) * (x / mx)).toFloat(); val t = y - ph; val b = if (y < bottom) y - g else y; val r = if (k == lastPart) CornerRadius(min(4.dp.toPx(), bw / 2)) else CornerRadius.Zero
                if (b - t > 0.5f) drawPath(Path().apply { addRoundRect(RoundRect(Rect(l, t, l + bw, b), topLeft = r, topRight = r)) }, colors[k].copy(alpha = if (sel == null || sel == i) 1f else 0.5f)); y = t } }
            labels.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { label(m, it, slot * (i + 0.5f), bottom + 4.dp.toPx(), if (sel == i) C.ink else C.muted) }
        }
        val show = if (each && slot >= 32.dp.toPx()) sums.indices.filter { sums[it] > 0 } else listOf(sel ?: sums.indices.maxBy { sums[it] })
        for (s in show) label(m, short(sums[s]), slot * (s + 0.5f), (bottom - (bottom - top) * (sums[s] / mx)).toFloat() - 18.dp.toPx(), C.ink, mono = true)
    }
}

/** Each month's pay split into saved, spent and left over, with the pay as a white line and Pay myself as a line across. */
@Composable fun FlowBars(f: List<Brain.Flow>, sel: Int, desc: String, saved: Color, spent: Color, modifier: Modifier = Modifier, h: Dp = 220.dp, onSel: (Int) -> Unit) {
    val m = rememberTextMeasurer(); val tap by rememberUpdatedState(onSel)
    Canvas(modifier.fillMaxWidth().height(h).semantics { contentDescription = desc }.pointerInput(f.size) { detectTapGestures { tap((it.x / size.width * f.size).toInt().coerceIn(0, f.size - 1)) } }) {
        val top = 20.dp.toPx(); val bottom = size.height - 20.dp.toPx(); val mx = f.maxOf { maxOf(it.received ?: 0.0, (it.spent ?: 0.0) + max(0.0, it.saved ?: 0.0), it.pm ?: 0.0) }.coerceAtLeast(1.0)
        val slot = size.width / f.size; val bw = min(slot * 0.64f, 28.dp.toPx()); val g = 1.dp.toPx()
        fun y(v: Double) = (bottom - (bottom - top) * (v / mx)).toFloat()
        fun x(i: Int) = slot * (i + 0.5f)
        drawRoundRect(C.raise, Offset(slot * sel, 0f), Size(slot, size.height), CornerRadius(6.dp.toPx()))
        drawLine(C.axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        f.forEachIndexed { i, r ->
            val l = x(i) - bw / 2; var at = 0.0
            fun part(v: Double, c: Color) { if (v <= 0) return; val t = y(at + v); val b = y(at); if (b - t > g) drawRect(c, Offset(l, t), Size(bw, b - t - g)); at += v }
            if (r.known == Brain.Track.NONE) r.received?.let { drawRect(C.axis, Offset(l, y(it)), Size(bw, bottom - y(it)), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))); label(m, "?", x(i), y(it / 2) - 8.dp.toPx()) }
            else { val s = max(0.0, r.saved ?: 0.0); val o = r.spent ?: 0.0; val within = min(o, max(0.0, (r.received ?: (s + o)) - s)); part(s, saved); part(within, if (r.known == Brain.Track.PARTIAL) spent.copy(alpha = 0.55f) else spent); part(o - within, spent.copy(alpha = 0.4f)); r.left?.let { part(it, C.grey) } }
            r.received?.let { drawLine(C.ink, Offset(l - 2.dp.toPx(), y(it)), Offset(l + bw + 2.dp.toPx(), y(it)), 2.dp.toPx()) }
            label(m, r.label.take(if (slot < 26.dp.toPx()) 1 else 3), x(i), bottom + 4.dp.toPx(), if (sel == i) C.ink else C.muted)
        }
        for (i in 1 until f.size) { val a = f[i - 1].pm; val b = f[i].pm; if (a != null && b != null) drawLine(saved, Offset(x(i - 1), y(a)), Offset(x(i), y(b)), 2.dp.toPx()) }
        f.forEachIndexed { i, r -> r.pm?.let { drawCircle(C.panel, 5.dp.toPx(), Offset(x(i), y(it))); drawCircle(saved, 3.5.dp.toPx(), Offset(x(i), y(it))) } }
        val r = f[sel]; val hi = maxOf(r.received ?: 0.0, (r.spent ?: 0.0) + max(0.0, r.saved ?: 0.0), r.pm ?: 0.0); r.received?.let { label(m, short(it), x(sel), y(hi) - 20.dp.toPx(), C.ink, mono = true) }
    }
}

class Curve(val v: List<Double>, val color: Color, val dash: Boolean = false, val width: Float = 2f, val name: String? = null)
/** Lines on one scale, with an optional band behind them. Names stand at the line ends, apart from each other. */
@Composable fun Lines(curves: List<Curve>, n: Int, labels: List<Pair<Int, String>>, desc: String, modifier: Modifier = Modifier, h: Dp = 180.dp, band: Pair<List<Double>, List<Double>>? = null, zero: Boolean = true, mark: Int? = null, onSel: ((Int) -> Unit)? = null) {
    val m = rememberTextMeasurer(); val tap by rememberUpdatedState(onSel)
    Canvas(modifier.fillMaxWidth().height(h).semantics { contentDescription = desc }.then(if (onSel != null) Modifier.pointerInput(n) { detectTapGestures { tap?.invoke(((it.x - 40.dp.toPx()) / (size.width - 48.dp.toPx()) * (n - 1)).roundToInt().coerceIn(0, n - 1)) } } else Modifier)) {
        val all = curves.flatMap { it.v } + (band?.first ?: emptyList()) + (band?.second ?: emptyList()); if (all.isEmpty() || n < 2) return@Canvas
        var lo = min(if (zero) 0.0 else all.min(), all.min()); val step0 = nice((all.max() - lo) / 4).let { if (it <= 0) 1.0 else it }; lo = floor(lo / step0) * step0; val hi = max(ceil(all.max() / step0) * step0, lo + step0)
        val left = 40.dp.toPx(); val right = size.width - 8.dp.toPx(); val top = 8.dp.toPx(); val bottom = size.height - 20.dp.toPx()
        fun x(i: Int) = left + (right - left) * i / (n - 1)
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()
        var g = lo; while (g <= hi + 1e-6) { drawLine(if (abs(g) < 1e-6) C.axis else C.grid, Offset(left, y(g)), Offset(right, y(g)), 1.dp.toPx()); label(m, short(g), left - 6.dp.toPx(), y(g) - 8.dp.toPx(), C.muted, 1f); g += step0 }
        labels.forEach { (i, s) -> label(m, s, x(i), bottom + 4.dp.toPx()) }
        if (band != null) drawPath(Path().apply { band.first.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }; for (i in band.second.indices.reversed()) lineTo(x(i), y(band.second[i])); close() }, C.accent.copy(alpha = 0.16f))
        if (mark != null) drawLine(C.axis, Offset(x(mark), top), Offset(x(mark), bottom), 1.dp.toPx())
        curves.forEach { c ->
            if (c.v.isEmpty()) return@forEach
            val p = Path().apply { c.v.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
            drawPath(p, c.color, style = Stroke(c.width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (c.dash) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null))
            val e = min(mark ?: (c.v.size - 1), c.v.size - 1); drawCircle(C.panel, 6.dp.toPx(), Offset(x(e), y(c.v[e]))); drawCircle(c.color, 4.dp.toPx(), Offset(x(e), y(c.v[e])))
        }
    }
}
