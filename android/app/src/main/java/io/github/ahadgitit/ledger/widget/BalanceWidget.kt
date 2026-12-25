package io.github.ahadgitit.ledger.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import io.github.ahadgitit.ledger.AddActivity
import io.github.ahadgitit.ledger.MainActivity
import io.github.ahadgitit.ledger.R
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlin.math.abs

class BalanceWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { c.app.store.newDay(); update(c) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = update(c)

    companion object {
        private val ACC = listOf(R.id.v0, R.id.v1, R.id.v2); private val CHIP = listOf(R.id.c0, R.id.c1, R.id.c2, R.id.c3, R.id.c4, R.id.c5)
        private val NAME = listOf(R.id.t0, R.id.t1, R.id.t2, R.id.t3, R.id.t4, R.id.t5); private val SUM = listOf(R.id.s0, R.id.s1, R.id.s2, R.id.s3, R.id.s4, R.id.s5)
        fun update(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return; val ids = m.getAppWidgetIds(ComponentName(c, BalanceWidget::class.java)); if (ids.isEmpty()) return
            val s = c.app.store; val b = s.book.value; val p = s.prefs.value
            // the copy is still being read: the next change draws it
            if (b == null && s.status.value.loaded) return
            ids.forEach { id -> val h = m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180).let { if (it <= 0) 180 else it }; m.updateAppWidget(id, views(c, b, p, s.status.value, h, m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 330))) }
        }
        private fun go(c: Context, i: Intent, n: Int) = PendingIntent.getActivity(c, n, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        /** h is the height in dp: rows that do not fit are left out, the balances and Add stay longest. */
        fun views(c: Context, b: Book?, p: Prefs, st: Status, h: Int, w: Int = 330): RemoteViews = RemoteViews(c.packageName, R.layout.widget).apply {
            val home = go(c, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 1)
            setOnClickPendingIntent(android.R.id.background, home); setOnClickPendingIntent(R.id.add, if (b == null) home else go(c, AddActivity.intent(c), 2))
            fun f(v: Double?) = if (v == null) "\u2013" else if (p.hideWidget) "\u2022\u2022\u2022\u2022" else (if (jround(v) < 0) "\u2212" else "") + group(v)
            val bal = b?.balance; val n = b?.now
            setTextViewText(R.id.label, if (b == null) "Ledger" else if (n != null) (if (w < 250) "Left today" else "Left to spend today") else "Remaining"); setTextViewText(R.id.left, if (b == null) "Tap to connect" else f(n?.left ?: bal?.remaining))
            ACC.forEachIndexed { i, v -> setTextViewText(v, f(bal?.acc?.get(Grid.ACCOUNTS[i]))) }
            setOnClickPendingIntent(R.id.accounts, if (b == null) home else go(c, Intent(c, MainActivity::class.java).putExtra("balances", true).setAction("check").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 3))
            val wait = b?.waiting?.size ?: 0; val off = bal?.offset
            val say = when { st.signIn -> "Open Ledger to sign in again"; wait > 0 -> "${plural(wait, "entry")} waiting to reach the sheet"; off != null && abs(off) >= 1 && !p.hideWidget -> "Accounts and entries differ by ${group(off)}"; off != null -> "Accounts match the entries"; else -> "" }
            setTextViewText(R.id.state, say)
            fun show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
            show(R.id.accounts, b != null && h >= 116); show(R.id.state, h >= 142 && say.isNotEmpty())
            val fr = if (b == null) emptyList() else Brain.frequents(b.all, b.today, hourNow(), 6)
            show(R.id.r0, h >= 192 && fr.isNotEmpty()); show(R.id.r1, h >= 244 && fr.size > 3)
            CHIP.forEachIndexed { i, id -> val x = fr.getOrNull(i); setViewVisibility(id, if (x == null) View.INVISIBLE else View.VISIBLE)
                if (x != null) { setTextViewText(NAME[i], x.desc.ifEmpty { x.name }); setTextViewText(SUM[i], (if (x.desc.isEmpty()) "" else x.name + " ") + group(x.amt)); setOnClickPendingIntent(id, go(c, AddActivity.intent(c, Brain.asLine(x)), 10 + i)) } }
        }
    }
}
