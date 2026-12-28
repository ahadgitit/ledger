package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahadgitit.ledger.core.Brain
import io.github.ahadgitit.ledger.core.short
import io.github.ahadgitit.ledger.core.ymd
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

/** Widths for text come from a small size times a factor: Android enlarges big sizes less than small ones.
    Stacks where each column has room for its figure; on a narrow screen the same as rows. */
@Composable fun Months(v: List<List<Double>>, colors: List<Color>, labels: List<String>, desc: String, onSel: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    if (maxWidth / v.size.coerceAtLeast(1) < 40.dp) RowBars(v, colors, labels, desc, Modifier.padding(top = 8.dp), onSel = onSel) else Stacks(v, colors, labels, desc, each = true, onSel = onSel)
}

/** Many bars on a phone: one row each, newest first, with its figure beside it. A bar past cap ends in a point.
    marks puts a named divider under a row, between it and the older ones. */
@Composable fun RowBars(v: List<List<Double>>, colors: List<Color>, labels: List<String>, desc: String, modifier: Modifier = Modifier, line: Double? = null, cap: Double? = null, sel: Int? = null, marks: Map<Int, String> = emptyMap(), onSel: (Int) -> Unit) {
    val sums = v.map { p -> p.sumOf { max(0.0, it) } }; val mx = (cap ?: max(sums.maxOrNull() ?: 0.0, line ?: 0.0)).let { if (it <= 0) 1.0 else it }
    val name = with(LocalDensity.current) { 13.sp.toDp() * ((labels.maxOfOrNull { it.length } ?: 3) * 0.6f + 1f) }; val fig = with(LocalDensity.current) { 12.sp.toDp() * 3.5f }
    Column(modifier.fillMaxWidth().semantics { contentDescription = desc }) {
        for (i in v.indices.reversed()) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (sel == i) C.raise else Color.Transparent).clickable { onSel(i) }.height(34.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(labels[i], Modifier.width(name), style = T.small, color = if (sel == i) C.ink else C.ink2, maxLines = 1)
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val h = 14.dp.toPx(); val top = (size.height - h) / 2; val g = 2.dp.toPx(); val full = (size.width * min(1.0, sums[i] / mx)).toFloat(); val cut = sums[i] > mx * 1.0001; val r = 3.dp.toPx(); var x = 0f
                if (full > 0) clipPath(Path().apply { if (cut) { val n = 7.dp.toPx(); moveTo(0f, top); lineTo(full - n, top); lineTo(full, top + h / 2); lineTo(full - n, top + h); lineTo(0f, top + h); close() } else addRoundRect(RoundRect(Rect(0f, top, max(full, 2.dp.toPx()), top + h), topRight = CornerRadius(r), bottomRight = CornerRadius(r))) }) {
                    v[i].forEachIndexed { k, a -> if (a > 0) { val w = (max(full, 2.dp.toPx()) * (a / sums[i])).toFloat(); val l = if (x > 0) x + g else x; if (x + w > l) drawRect(colors[k], Offset(l, top), Size(x + w - l, h)); x += w } }
                }
                line?.takeIf { it > 0 }?.let { val at = (size.width * min(1.0, it / mx)).toFloat(); drawLine(C.ink2, Offset(at, 0f), Offset(at, size.height), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))) }
            }
            Text(if (sums[i] > 0) short(sums[i]) else "\u2013", Modifier.width(fig), style = T.numS, color = C.ink, textAlign = TextAlign.End, maxLines = 1)
        }
            marks[i]?.let { Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text(it, style = T.cap, color = C.good, maxLines = 1); Spacer(Modifier.width(8.dp)); HorizontalDivider(Modifier.weight(1f), color = C.good.copy(alpha = 0.55f)) } }
        }
    }
}

/** Each month on a line, newest first: what came in, went out and was saved, over one bar that splits it. */
@Composable fun FlowRows(f: List<Brain.Flow>, sel: Int, desc: String, saved: Color, spent: Color, most: Int, onSel: (Int) -> Unit) {
    val mx = f.maxOf { max(it.received ?: 0.0, (it.spent ?: 0.0) + max(0.0, it.saved ?: 0.0)) }.coerceAtLeast(1.0); val col = with(LocalDensity.current) { 14.sp.toDp() * 3.2f }
    @Composable fun Num(s: String, c: Color = C.ink, st: TextStyle = T.num) = Text(s, Modifier.width(col), style = st, color = c, textAlign = TextAlign.End, maxLines = 1)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics { contentDescription = desc }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) { Spacer(Modifier.weight(1f)); listOf("In", "Out", "Saved").forEach { Num(it, C.muted, T.cap) } }
        for (i in f.indices.reversed().take(most)) { val r = f[i]
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (i == sel) C.raise else Color.Transparent).clickable { onSel(i) }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.label, Modifier.weight(1f), style = T.body, color = C.ink, maxLines = 1, softWrap = false); Num(r.received?.let { short(it) } ?: "\u2013")
                    if (r.known == Brain.Track.NONE) Text("not tracked", Modifier.width(col * 2), style = T.cap, color = C.muted, textAlign = TextAlign.End, maxLines = 1)
                    else { Num((if (r.known == Brain.Track.PARTIAL) "~" else "") + short(r.spent ?: 0.0)); Num(short(r.saved ?: 0.0)) }
                }
                Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(12.dp)) {
                    var x = 0f; val g = 1.5.dp.toPx()
                    fun part(v: Double, c: Color) { if (v <= 0) return; val w = (size.width * (v / mx)).toFloat(); if (w > g) drawRect(c, Offset(x, 0f), Size(w - g, size.height)); x += w }
                    if (r.known == Brain.Track.NONE) r.received?.let { drawRect(C.axis, Offset(0.5f, 0.5f), Size((size.width * (it / mx)).toFloat() - 1f, size.height - 1f), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))) }
                    else { val s = max(0.0, r.saved ?: 0.0); val o = r.spent ?: 0.0; val within = min(o, max(0.0, (r.received ?: (s + o)) - s)); part(s, saved); part(within, if (r.known == Brain.Track.PARTIAL) spent.copy(alpha = 0.55f) else spent); part(o - within, spent.copy(alpha = 0.4f)); r.left?.let { part(it, C.grey) } }
                }
            }
        }
    }
}

/** A run of days as a small calendar, Monday first: the day, what it cost, and a stronger colour where that was more. */
@Composable fun DayGrid(days: List<Int>, v: List<Double>, today: Int, color: Color, desc: String) {
    if (days.isEmpty()) return
    val lead = (ymd(days[0]).w + 6) % 7; val mx = v.max().coerceAtLeast(1.0); val cells = List<Int?>(lead) { null } + days.indices
    val high = with(LocalDensity.current) { 12.sp.toDp() * 3.7f }
    Column(Modifier.fillMaxWidth().semantics { contentDescription = desc }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { BasicText(it, Modifier.weight(1f), T.cap.copy(color = C.muted, textAlign = TextAlign.Center), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp)) } }
        cells.chunked(7).forEach { week -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (k in 0..6) { val i = week.getOrNull(k)
                if (i == null) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f).height(high).clip(RoundedCornerShape(6.dp)).background(C.raise).background(if (v[i] > 0) color.copy(alpha = (0.16 + 0.6 * v[i] / mx).toFloat()) else Color.Transparent)
                    .then(if (days[i] == today) Modifier.border(1.5.dp, C.ink, RoundedCornerShape(6.dp)) else Modifier).padding(horizontal = 4.dp, vertical = 3.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text("${ymd(days[i]).d}", style = T.cap, color = C.ink2, maxLines = 1); BasicText(if (v[i] > 0) short(v[i]) else "", Modifier.fillMaxWidth(), T.numS.copy(color = C.ink, textAlign = TextAlign.End, lineHeight = TextUnit.Unspecified), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(7.sp, 12.sp, 0.5.sp))
                }
            }
        } }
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
