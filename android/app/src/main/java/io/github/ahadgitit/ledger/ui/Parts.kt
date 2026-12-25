package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ahadgitit.ledger.core.*
import kotlin.math.abs

@Composable fun Panel(title: String? = null, sub: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, right: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.panel).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp)) {
        if (title != null) {
            // a taller control on the right does not push the title down
            Row(Modifier.fillMaxWidth().then(if (right != null) Modifier.slim() else Modifier), verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), style = T.head); right?.invoke() }
            if (sub != null) Text(sub, style = T.small, color = C.muted, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(12.dp))
        }
        content()
    }
}
private fun Modifier.slim() = layout { m, c -> val p = m.measure(c); val h = minOf(p.height, 30.dp.roundToPx()); layout(p.width, h) { p.place(0, (h - p.height) / 2) } }
@Composable fun Small(t: String, modifier: Modifier = Modifier, color: Color = C.muted, align: TextAlign? = null, lines: Int = Int.MAX_VALUE) = Text(t, modifier, style = T.small, color = color, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)
@Composable fun Dot(c: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(c))
@Composable fun Gap(h: Dp = 12.dp) = Spacer(Modifier.height(h))
@Composable fun Rule(pad: Dp = 0.dp) = HorizontalDivider(Modifier.padding(vertical = pad), color = C.line)

/** label on the left, figure on the right */
@Composable fun Line(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, dot: Color? = null, strong: Boolean = false, color: Color = C.ink, onClick: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick) else Modifier).padding(vertical = if (onClick != null) 9.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Dot(dot); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = if (strong) T.strong else T.body, color = if (strong) C.ink else C.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrEmpty()) Small(sub)
        }
        Text(value, style = if (strong) T.num.copy(fontSize = T.fig.fontSize, fontWeight = T.fig.fontWeight) else T.num, color = color, maxLines = 1)
    }
}
@Composable fun Kpi(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) = Column(modifier) {
    Small(label, lines = 1); Text(value, style = T.fig, maxLines = 1, overflow = TextOverflow.Ellipsis); if (sub != null) Small(sub)
}

@Composable fun Seg(options: List<String>, sel: Int, modifier: Modifier = Modifier, onSel: (Int) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(C.raise).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (i == sel) C.axis else Color.Transparent).selectableRow(i == sel) { onSel(i) }.heightIn(min = 40.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                Text(o, style = T.small.copy(fontWeight = T.strong.fontWeight), color = if (i == sel) C.ink else C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
private fun Modifier.selectableRow(sel: Boolean, f: () -> Unit) = this.then(Modifier.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = sel }).clickable(role = Role.Tab, onClick = f)

@Composable fun Chip(text: String, on: Boolean = false, dot: Color? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(if (on) C.tint else C.raise).border(1.dp, if (on) C.accent else C.line2, RoundedCornerShape(10.dp)).selectableRow(on, onClick).heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Dot(dot); Spacer(Modifier.width(8.dp)) }
        Text(text, style = T.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = if (on) C.tintInk else C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable fun ChipRow(modifier: Modifier = Modifier, edge: Dp = 0.dp, content: @Composable RowScope.() -> Unit) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Chips(content: @Composable FlowRowScope.() -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable fun Primary(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 50.dp), enabled, RoundedCornerShape(12.dp), ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = Color(0xFF08192E), disabledContainerColor = C.raise, disabledContentColor = C.muted)) { Text(text, style = T.strong, maxLines = 1, overflow = TextOverflow.Ellipsis) }
@Composable fun Ghost(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = C.ink, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = 44.dp), enabled, RoundedCornerShape(12.dp), ButtonDefaults.outlinedButtonColors(contentColor = color, disabledContentColor = C.muted), border = BorderStroke(1.dp, C.line2), contentPadding = PaddingValues(horizontal = 14.dp)) { Text(text, style = T.small.copy(fontWeight = T.strong.fontWeight), maxLines = 1, overflow = TextOverflow.Ellipsis) }
@Composable fun LinkText(text: String, modifier: Modifier = Modifier, color: Color = C.accent, onClick: () -> Unit) = Box(modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) { Text(text, style = T.small.copy(fontWeight = T.strong.fontWeight), color = color, maxLines = 1) }
@Composable fun IconBtn(icon: ImageVector, what: String, modifier: Modifier = Modifier, tint: Color = C.ink2, enabled: Boolean = true, onClick: () -> Unit) = IconButton(onClick, modifier, enabled) { Icon(icon, what, tint = if (enabled) tint else C.axis) }
@Composable fun Toggle(label: String, on: Boolean, sub: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled, role = Role.Switch) { onChange(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(label, style = T.body); if (sub != null) Small(sub) }
        Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = C.accent2, checkedThumbColor = C.ink, uncheckedTrackColor = C.raise, uncheckedBorderColor = C.axis, uncheckedThumbColor = C.muted))
    }
}

@Composable fun Field(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", number: Boolean = false, style: TextStyle = T.body, lines: Int = 1, tag: String? = null, onDone: (() -> Unit)? = null) {
    val focus = LocalFocusManager.current; val src = remember { MutableInteractionSource() }
    Column(modifier) {
        if (label.isNotEmpty()) Small(label, Modifier.padding(bottom = 6.dp), C.ink2)
        // text put in from outside (a repeated entry, a suggestion) leaves the cursor at its end
        var tf by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }; if (tf.text != value) tf = TextFieldValue(value, TextRange(value.length))
        BasicTextField(tf, { tf = it; if (it.text != value) onValue(it.text) }, Modifier.fillMaxWidth().semantics { contentDescription = label.ifEmpty { hint } }.let { if (tag != null) it.then(Modifier.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.TestTag] = tag }) else it },
            textStyle = style.copy(color = C.ink), singleLine = lines == 1, maxLines = if (lines == 1) 1 else 6, minLines = lines, cursorBrush = SolidColor(C.accent), interactionSource = src,
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = if (lines > 1) ImeAction.Default else if (onDone != null) ImeAction.Done else ImeAction.Next, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke(); focus.clearFocus() }),
        ) { inner -> Box(Modifier.clip(RoundedCornerShape(12.dp)).background(C.raise).border(1.dp, C.line2, RoundedCornerShape(12.dp)).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = if (lines > 1) Alignment.TopStart else Alignment.CenterStart) { if (value.isEmpty()) Text(hint, style = style, color = C.muted, maxLines = 2, overflow = TextOverflow.Ellipsis); inner() } }
    }
}
/** A money box that keeps what is typed and reports the number, or null when empty. "1.5k" and "300+50" work too. */
fun money(s: String): Double? = s.trim().let { if (it.isEmpty()) null else Logic.num(it) ?: Brain.amount(it)?.v }
@Composable fun MoneyField(v: Double?, label: String, modifier: Modifier = Modifier, hint: String = "0", onValue: (Double?) -> Unit) {
    var s by remember { mutableStateOf(v?.let { group(it) } ?: "") }
    if ((money(s) ?: 0.0) != (v ?: 0.0)) s = v?.let { group(it) } ?: ""
    Field(s, { s = it; onValue(money(it)) }, label, modifier, hint, number = true, style = T.num.copy(fontSize = T.body.fontSize))
}

/** Difference from what is usual, in words, never as an alarm. */
fun versus(v: Double, usual: Double, word: String = "usual"): String = if (usual <= 0) "" else { val d = v - usual; if (abs(d) < usual * 0.05) "about $word" else "${fmt(d)} ${if (d > 0) "over" else "under"} $word" }

/** Label, a bar on a shared scale with a tick at the usual, and the figure. */
@Composable fun BarLine(label: String, v: Double, max: Double, color: Color, usual: Double? = null, sub: String? = null, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).padding(end = 10.dp), style = T.body, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(group(v), style = T.num)
        }
        Spacer(Modifier.height(5.dp))
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val w = size.width; val h = 6.dp.toPx(); val y = (size.height - h) / 2; val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
            drawRoundRect(C.raise, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(w, h), r)
            if (max > 0 && v > 0) drawRoundRect(color, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size((w * (v / max).coerceIn(0.0, 1.0)).toFloat().coerceAtLeast(h), h), r)
            if (usual != null && usual > 0 && max > 0) { val x = (w * (usual / max).coerceIn(0.0, 1.0)).toFloat().coerceIn(1.dp.toPx(), w - 1.dp.toPx()); drawLine(C.panel, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 5.dp.toPx()); drawLine(C.ink, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 2.dp.toPx()) }
        }
        if (!sub.isNullOrEmpty()) Small(sub, Modifier.padding(top = 3.dp))
    }
}

@Composable fun TxLine(t: Tx, waiting: Boolean = false, showDay: Boolean = true, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(C.cat(t.cat)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(t.name.ifEmpty { "Unnamed" }, style = T.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Small(listOfNotNull(if (showDay) t.day?.let { "${wd(it)} ${dm(it)}" } ?: "No date" else null, t.desc.ifEmpty { null }, t.mode.ifEmpty { null }, if (waiting) "waiting to send" else null).joinToString(" \u00b7 "), lines = 1)
        }
        Text((if (t.amt < 0) "+" else "") + group(t.amt), style = T.num, color = if (t.amt < 0) C.good else C.ink, maxLines = 1)
    }
}
@Composable fun Empty(t: String) = Small(t, Modifier.fillMaxWidth().padding(vertical = 16.dp), align = TextAlign.Center)
@Composable fun <V> kotlinx.coroutines.flow.StateFlow<V>.collectAsStateC(): State<V> = collectAsStateWithLifecycle()
