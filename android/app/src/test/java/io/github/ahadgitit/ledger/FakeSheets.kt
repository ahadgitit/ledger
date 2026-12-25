package io.github.ahadgitit.ledger

import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlinx.serialization.json.*

/** A sheet in memory: raw cells with the few formulas the real one uses, and switches for things going wrong. */
class FakeSheets(rows: Rows, income: Rows = emptyList(), var size: Int = 2000) : Sheets {
    val t = HashMap<String, MutableList<MutableList<String>>>().apply { put("Tracking", rows.map { it.toMutableList() }.toMutableList()); if (income.isNotEmpty()) put("Income", income.map { it.toMutableList() }.toMutableList()) }
    var offline = false; var loseAnswer = false; var failWrites = false; var writes = 0; var grown = 0; var onRead: (() -> Unit)? = null
    private class R(val tab: String, val c0: Int, val r0: Int, val c1: Int, val r1: Int)
    private fun range(s: String): R { val m = Regex("^(\\w+)!([A-Z])(\\d+)(?::([A-Z])(\\d+))?$").find(s)!!.groupValues; return R(m[1], m[2][0] - 'A', m[3].toInt(), m[4].ifEmpty { m[2] }[0] - 'A', m[5].ifEmpty { m[3] }.toInt()) }
    private fun raw(tab: String, r: Int, c: Int) = t[tab]?.getOrNull(r - 1)?.getOrNull(c) ?: ""
    private fun ref(s: String): Double = value(s[0] - 'A', s.drop(1).toInt())
    private fun value(c: Int, r: Int): Double = raw("Tracking", r, c).let { if (it.startsWith("=")) calc(it) else Logic.num(it) ?: 0.0 }
    fun calc(f0: String): Double {
        val f = f0.drop(1).trim('(', ')').let { if (f0.startsWith("=SUM(")) f0.removePrefix("=SUM(").removeSuffix(")") else it }
        Regex("^B(\\d+):B(\\d+)$").find(f)?.let { m -> return (m.groupValues[1].toInt()..m.groupValues[2].toInt()).sumOf { value(1, it) } }
        if ("," in f) return f.split(",").sumOf { ref(it) }
        val (a, b) = f.split("-"); return ref(a) - ref(b)
    }
    fun shown(tab: String, r: Int, c: Int): String { val v = raw(tab, r, c); return if (v.startsWith("=")) calc(v).let { if (it == 0.0) "-" else if (it < 0) "(${group(it)})" else group(it) } else if (tab == "Tracking" && c == 1) v.toDoubleOrNull()?.let { (if (it < 0) "-" else "") + group(it) } ?: v else v }
    fun rows(): Rows = (1..t["Tracking"]!!.size).map { r -> (0..6).map { shown("Tracking", r, it) } }
    private fun net() { if (offline) throw SheetsError("network", "No connection to Google Sheets.") }
    private fun trim(l: List<List<String>>) = l.map { it.dropLastWhile { x -> x.isEmpty() } }.dropLastWhile { it.isEmpty() }

    override suspend fun get(ranges: List<String>, formulas: Boolean): List<Rows> {
        net(); onRead?.let { onRead = null; it() }
        return ranges.map { s -> val g = range(s); if (g.tab !in t) throw SheetsError("not_found", "Unable to parse range: $s"); trim((g.r0..minOf(g.r1, t[g.tab]!!.size)).map { r -> (g.c0..g.c1).map { if (formulas) raw(g.tab, r, it) else shown(g.tab, r, it) } }) }
    }
    override suspend fun put(data: List<Cells>, asTyped: Boolean): List<Rows> {
        net(); if (failWrites) throw SheetsError("server", "Google Sheets had a problem.")
        writes++
        val out = data.map { d -> val g = range(d.range); if (g.tab == "Tracking" && g.r1 > size) throw SheetsError("bad_request", "Range exceeds grid limits")
            val w = d.rows.map { r -> r.map { GoogleSheets.cell(it).jsonPrimitive.content } }; val tab = t[g.tab]!!
            w.forEachIndexed { i, r -> while (tab.size < g.r0 + i) tab.add(ArrayList()); val row = tab[g.r0 - 1 + i]; r.forEachIndexed { j, v -> while (row.size <= g.c0 + j) row.add(""); row[g.c0 + j] = v } }
            trim(w) }
        if (loseAnswer) { loseAnswer = false; throw SheetsError("network", "No connection to Google Sheets.") }
        return out
    }
    override suspend fun tabs(): List<Tab> { net(); return t.keys.mapIndexed { i, k -> Tab(i, k, if (k == "Tracking") size else 1000) } }
    override suspend fun change(requests: JsonArray) { net(); requests.forEach { r -> r.jsonObject["appendDimension"]?.let { val n = it.jsonObject["length"]!!.jsonPrimitive.int; size += n; grown += n }; r.jsonObject["addSheet"]?.let { t["Income"] = ArrayList() } } }
}

/** A made-up year of entries laid out like the real sheet. Nothing in it is anyone's. */
object Sample {
    const val TODAY = 20812 // 25 December 2026
    fun rows(months: List<String> = MONTHS.drop(4), firstPay: Int = dayNum(2026, 4, 20), today: Int = TODAY): Rows {
        val out = ArrayList<MutableList<String>>(); var seed = 7
        fun rnd(n: Int): Int { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return (seed shr 8) % n }
        fun row(vararg c: Any) = c.map { it.toString() }.toMutableList()
        months.forEachIndexed { k, name ->
            val p = ymd(firstPay); val start = dayNum(p.y, p.m + k, 20 - k % 3); val end = if (k == months.size - 1) today else dayNum(p.y, p.m + k + 1, 20 - (k + 1) % 3) - 1; val h = out.size + 1
            out += row(name); out += row("Expense", "Amount", "Description", "Date", "Payment mode", "Category", "TOTAL")
            val e = ArrayList<MutableList<String>>(); e += row("Pay myself", 40000 + k * 9000, "savings", sheetDate(start), "ABL", "savings")
            e += row("groceries", 30000, "to mama", sheetDate(start), "ABL", "Family/Home"); e += row("transport", 25000, "monthly fee", sheetDate(start + 1), "ABL", "Transport")
            for (d in start..end) {
                val w = ymd(d).w; if (rnd(12) == 0) continue
                if (w in 1..5) e += row("lunch", 250 + rnd(12) * 30, listOf("biryani", "roll paratha", "daal chawal", "salad bowl")[rnd(4)], sheetDate(d), "Sadapay", "Food")
                if (rnd(3) == 0) e += row("dinner", 500 + rnd(20) * 60, listOf("pizza", "karahi", "burger")[rnd(3)], sheetDate(d), "Sadapay", "Food")
                if (rnd(4) == 0) e += row("snacks", 80 + rnd(10) * 20, "", sheetDate(d), "Cash", "Food")
                if (w in 1..5 && rnd(4) == 0) e += row("indrive", 380 + rnd(8) * 20, "home to office", sheetDate(d), "Cash", "InDrive")
                if (rnd(14) == 0) e += row("shirt", 1800 + rnd(20) * 100, "", sheetDate(d), "Sadapay", "Shopping")
                if (d == start + 4) e += row("internet bill", 2500, "", sheetDate(d), "Sadapay", "Bills & subscriptions")
                if (d == start + 9) e += row("claude", 5600, "monthly", sheetDate(d), "Sadapay", "Bills & subscriptions")
                if (d == start + 12) e += row("laundry", 600, "", sheetDate(d), "Cash", "Laundry")
                if (d == start + 7 && k % 2 == 0) e += row("shampoo", 900, "", sheetDate(d), "Sadapay", "Toiletries")
                if (d == start + 15 && k == 3) e += row("headphones", 18500, "", sheetDate(d), "ABL", "Shopping")
                if (d == start + 6 && k == 4) e += row("loan", 3000, "to Bilal", sheetDate(d), "Cash", "loaned")
                if (d == start + 10 && k == 5) e += row("from Bilal", -1000, "", sheetDate(d), "Cash", "influx")
            }
            out += e
            fun g(r: Int, v: Any) { while (out.size < r) out.add(ArrayList()); val x = out[r - 1]; while (x.size < 7) x.add(""); x[6] = v.toString() }
            val sum = e.sumOf { it[1].toDouble() }; val saved = 40000 + k * 9000; val begin = jround(sum / 100) * 100 + 22000
            val left = begin - sum.toLong(); val cash = 1200; val sada = 6400; val abl = saved + left - cash - sada
            listOf("Spent", "=SUM(B${h + 2}:B${if (k == months.size - 1) h + 402 else h + 1 + e.size})", "month start:", begin, "Remaining", "=G${h + 5}-G${h + 3}", "", "ABL", abl, "Sadapay", sada, "Cash", cash, "at Home", 0, "Total", "=SUM(G${h + 10},G${h + 12},G${h + 14},G${h + 16})", "Total - savings", "=(G${h + 18}-B${h + 2})", "offset", "=G${h + 20}-G${h + 7}")
                .forEachIndexed { i, v -> g(h + 2 + i, v) }
            if (k < months.size - 1) out += ArrayList<String>()
        }
        return out
    }
    val income: Rows = listOf(listOf("Year", "Month", "Received", "Saved", "Note")) + (5..12).map { listOf("2026", "$it", "150000") }
}
