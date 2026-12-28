package io.github.ahadgitit.ledger.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** An entry as typed, before it is saved. move is cash taken out of the account, on top of the fee in amt. */
data class Draft(
    val name: String, val amt: Double, val desc: String, val day: Int, val mode: String, val cat: String?,
    val move: Double = 0.0, val err: String? = null, val line: String = "",
)

/** Looks over all entries: what you repeat, what is normal, who owes you, what to tidy. */
object Brain {
    // ------------------------------------------------------------ quick entries
    private val WDAY = mapOf("sun" to 0, "sunday" to 0, "mon" to 1, "monday" to 1, "tue" to 2, "tues" to 2, "tuesday" to 2, "wed" to 3, "wednesday" to 3, "thu" to 4, "thur" to 4, "thurs" to 4, "thursday" to 4, "fri" to 5, "friday" to 5, "sat" to 6, "saturday" to 6)
    val MODE = mapOf("cash" to "Cash", "sadapay" to "Sadapay", "sada" to "Sadapay", "abl" to "ABL", "bank" to "ABL")
    private val MON_RE = Regex("^(jan|feb|mar|apr|may|june?|july?|aug|sept?|oct|nov|dec|january|february|march|april|august|september|october|november|december)$")
    private fun mon3(s: String): Int = if (MON_RE.matches(s)) MON.indexOfFirst { it.lowercase() == s.take(3) } else -1
    private fun lastDate(d: Int, m: Int, today: Int): Int? {
        val t = ymd(today); val n = dayNum(t.y, m, d)
        if (ymd(n).d != d) return null
        return if (n > today) dayNum(t.y - 1, m, d) else n
    }
    private val D1 = Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{2}|\\d{4}))?$")
    private val D2 = Regex("^(\\d{1,2})([a-z]{3,9})?$")
    private fun dateAt(tok: List<String>, i: Int, today: Int): Pair<Int, Int>? {
        fun w(j: Int) = (tok.getOrNull(j) ?: "").lowercase().replace(Regex("[:.,]$"), "")
        val a = w(i); val b = w(i + 1)
        if (a == "today") return today to 1
        if (a == "yesterday" || a == "yday") return today - 1 to 1
        WDAY[a]?.let { return today - ((ymd(today).w - it + 7) % 7) to 1 }
        D1.find(a)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (mo in 1..12 && d in 1..31) {
                val ys = m.groupValues[3]
                if (ys.isNotEmpty()) { val y = ys.toInt().let { if (it < 100) 2000 + it else it }; val n = dayNum(y, mo - 1, d); return if (ymd(n).d == d && n <= today) n to 1 else null }
                return lastDate(d, mo - 1, today)?.let { it to 1 }
            }
        }
        D2.find(a)?.let { m ->
            val own = m.groupValues[2]; val mo = mon3(own.ifEmpty { b }); val d = m.groupValues[1].toInt()
            if (mo >= 0 && d in 1..31) return lastDate(d, mo, today)?.let { it to (if (own.isEmpty()) 2 else 1) }
        }
        return null
    }
    class Amount(val v: Double, val plus: Boolean, val k: Boolean)
    private val AMT = Regex("^([+-]?)(?:rs\\.?)?(\\d[\\d,]*(?:\\.\\d+)?)(k?)((?:\\+\\d[\\d,]*(?:\\.\\d+)?k?)*)(?:/-|rs)?$", RegexOption.IGNORE_CASE)
    fun amount(s: String?): Amount? {
        val m = AMT.find(s ?: "") ?: return null
        fun v(x: String) = (x.lowercase().removeSuffix("k").replace(",", "").toDoubleOrNull() ?: 0.0) * if (x.endsWith("k", true)) 1000 else 1
        val n = v(m.groupValues[2] + m.groupValues[3]) + m.groupValues[4].split("+").filter { it.isNotEmpty() }.sumOf { v(it) }
        return if (n > 0) Amount(jround(n).toDouble(), m.groupValues[1] == "+", m.groupValues[3].isNotEmpty()) else null
    }
    private val WS = Regex("\\s+")
    fun splitText(text: String): List<String> {
        val out = ArrayList<String>()
        fun hasAmt(s: String) = s.split(WS).any { amount(it) != null }
        text.split(Regex("[\\n;]+")).forEach { line ->
            var cur = ""
            line.split(Regex(",\\s+")).forEachIndexed { i, p ->
                if (i > 0 && p.any { it.isLetter() } && hasAmt(p) && hasAmt(cur)) { out += cur; cur = p } else cur = if (i > 0) "$cur, $p" else p
            }
            out += cur
        }
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    class Known(val cat: String, val mode: String)
    /** What was used last for each name, alone and with its description, and what a cash-out costs. */
    class Look(all: List<Tx>) {
        val by = HashMap<String, Known>(); val exact = HashMap<String, Known>(); var cashout = 0.02
        init {
            all.forEach { t ->
                val k = t.name.trim().lowercase(); if (k.isEmpty()) return@forEach
                val v = Known(t.cat, t.mode); by[k] = v; exact[k + "|" + t.desc.trim().lowercase()] = v
                if (t.cat == "transfer") CASHOUT.find(t.desc)?.let { m -> val of = m.groupValues[1].toDouble() * 1000; if (of > 0 && t.amt > 0) cashout = t.amt / of }
            }
        }
    }
    private val CASHOUT = Regex("([\\d.]+)k cash ?out", RegexOption.IGNORE_CASE)

    private fun parseLine(line: String, day0: Int, today: Int, look: Look): Any? {
        val tok = line.split(WS).filter { it.isNotEmpty() }
        var day = day0; var cat: String? = null; var err: String? = null; var typed = false
        val rest = ArrayList<String>(); var i = 0
        while (i < tok.size) {
            val d = dateAt(tok, i, today)
            // "3 may ..." is a date, but a number that is really the amount never has a month after it
            if (d != null && !typed) { day = d.first; typed = true; i += d.second; continue }
            if (tok[i].startsWith("#") && tok[i].length > 1) {
                val w = tok[i].drop(1).lowercase(); val k = w.filter { it in 'a'..'z' }
                val c = Cats.all.firstOrNull { it.v.lowercase().filter { c -> c in 'a'..'z' }.startsWith(k) || it.label.lowercase().filter { c -> c in 'a'..'z' }.startsWith(k) }
                if (c != null) cat = c.v else err = "No category starts with \"$w\""
                i++; continue
            }
            if (Regex("^(rs\\.?|pkr|/-)$", RegexOption.IGNORE_CASE).matches(tok[i])) { i++; continue }
            rest += tok[i]; i++
        }
        if (rest.isEmpty()) return if (typed && err == null) day else if (err != null) Draft("", 0.0, "", day, "Sadapay", null, err = err, line = line) else null
        // a lone dash ends the amount: "transfer 100 - 5k cashout"
        var dash = rest.indices.firstOrNull { j -> (rest[j] == "-" || rest[j] == "\u2013") && rest.take(j).any { amount(it) != null } } ?: -1
        if (dash >= 0) rest.removeAt(dash) else dash = rest.size
        // the amount: the biggest of the first run of numbers, so "office transport 2 10000" keeps its 2 in the name
        val s = rest.indexOfFirst { amount(it) != null }
        if (s < 0) return Draft(rest.joinToString(" "), 0.0, "", day, "Sadapay", cat, err = "No amount", line = line)
        var f = s; while (f + 1 < dash && amount(rest[f + 1]) != null) f++
        var at = s; for (j in s..f) if (amount(rest[j])!!.v > amount(rest[at])!!.v) at = j
        val a = amount(rest[at])!!
        var name = rest.take(at); val after = rest.drop(at + 1).toMutableList(); var mode: String? = null
        if (name.isEmpty() && after.isNotEmpty()) {
            val n = arrayListOf(after.removeAt(0)); if (Regex("^(from|to|for)$", RegexOption.IGNORE_CASE).matches(n[0]) && after.isNotEmpty()) n += after.removeAt(0); name = n
        }
        val mi = after.indexOfFirst { MODE[it.lowercase()] != null }
        if (mi >= 0) mode = MODE[after.removeAt(mi).lowercase()]
        var nm = name.joinToString(" "); var desc = after.joinToString(" "); var amt = if (a.plus) -a.v else a.v
        if (nm.isEmpty()) return Draft("", amt, desc, day, "Sadapay", cat, err = "No name", line = line)
        val k = nm.lowercase(); val h = look.exact[k + "|" + desc.lowercase()] ?: look.by[k]
        var c = cat ?: if (a.plus) "influx" else if (h != null && h.cat != "influx") h.cat else Cats.guess("$k ${desc.lowercase()}")
        if (c == "influx" && amt > 0) amt = -amt
        if (mode == null) mode = if (h != null && h.mode in Cats.modes) h.mode else "Sadapay"
        // "cashout 5k" is the fee as an entry, and the cash itself moving between the two balances
        var move = 0.0
        if (amt > 0 && Regex("cash ?out", RegexOption.IGNORE_CASE).containsMatchIn("$nm $desc")) {
            val said = CASHOUT.find(desc)
            if (Regex("^cash ?out$", RegexOption.IGNORE_CASE).matches(nm) && amt >= 500 && desc.isEmpty()) {
                move = amt; amt = jround(amt * look.cashout).toDouble(); nm = "transfer"; desc = (move / 1000).let { if (it == floor(it)) it.toLong().toString() else it.toString() } + "k cashout"; c = "transfer"
            } else if (said != null) move = said.groupValues[1].toDouble() * 1000
            if (move > 0 && mode == "Cash") mode = "Sadapay"
        }
        val cv = Cats.value(c) ?: c
        if (cv == null && err == null) err = "Pick a category"
        return Draft(nm, amt, desc, day, mode!!, cv, move, err, line)
    }
    /** Every typed line, in order; a line that is only a date sets the date of the lines after it. */
    fun parseText(text: String, today: Int, look: Look): List<Draft> {
        var day = today; val out = ArrayList<Draft>()
        splitText(text).forEach { l -> when (val e = parseLine(l, day, today, look)) { is Int -> day = e; is Draft -> out += e } }
        return out
    }
    /** "cash 500" says what an account really holds. */
    fun realBalance(text: String): Pair<String, Double>? {
        val m = Regex("^(\\S+)\\s*(?:=|is)?\\s*(\\S+)$").find(text.trim()) ?: return null
        val mode = MODE[m.groupValues[1].lowercase()] ?: return null
        val v = m.groupValues[2]
        if (v == "0") return mode to 0.0
        return amount(v)?.takeIf { !it.plus }?.let { mode to it.v }
    }

    class Freq(val name: String, val desc: String) { var n = 0; var s = 0.0; var last = -1; var amt = 0.0; var mode = ""; var cat = ""; var rank = 0.0 }
    /** Entries you repeat: how often lately, halving every 3 weeks, leaning towards what fits the time of day. */
    fun frequents(all: List<Tx>, today: Int, hour: Int, most: Int): List<Freq> {
        val g = LinkedHashMap<String, Freq>()
        for (t in all) {
            val day = t.day ?: continue
            if (day > today || today - day > 60 || t.amt <= 0 || t.cat == "savings" || t.cat == "influx" || t.cat == "untracked" || Logic.subKey(t) != null) continue
            val e = g.getOrPut(t.name.trim().lowercase() + "|" + t.desc.trim().lowercase()) { Freq(t.name.trim(), t.desc.trim()) }
            e.n++; e.s += 0.5.pow((today - day) / 21.0)
            if (day >= e.last) { e.last = day; e.amt = t.amt; e.mode = t.mode; e.cat = t.cat }
        }
        val morning = Regex("breakfast|home to office"); val evening = Regex("dinner|to home")
        return g.values.filter { it.n >= 2 }.onEach { e ->
            val s = "${e.name} ${e.desc}".lowercase()
            e.rank = e.s * when {
                hour < 12 -> if (morning.containsMatchIn(s)) 3.0 else if (evening.containsMatchIn(s)) 0.4 else 1.0
                hour < 17 -> if ("lunch" in s) 2.5 else if (morning.containsMatchIn(s)) 0.4 else 1.0
                else -> if (evening.containsMatchIn(s)) 2.5 else if (morning.containsMatchIn(s)) 0.3 else 1.0
            }
        }.sortedByDescending { it.rank }.take(most)
    }
    fun asLine(e: Freq): String = e.name + " " + group(e.amt) + (if (e.desc.isNotEmpty()) (if (amount(e.desc.split(WS)[0]) != null) " - " else " ") + e.desc else "") + if (e.mode == "Cash") " cash" else ""

    class DayLog(val day: Int, val n: Int, val v: Double)
    fun lastDays(all: List<Tx>, today: Int, n: Int): List<DayLog> {
        val by = all.filter { it.day != null }.groupBy { it.day!! }
        return (today - n + 1..today).map { d -> val l = by[d].orEmpty(); DayLog(d, l.size, l.filter { it.isSpend && it.amt > 0 }.sumOf { it.amt }) }
    }

    // ------------------------------------------------------------ everyday spending
    private val NOT_EVERYDAY = setOf("loaned", "transport", "renovation", "family/home", "bills & subscriptions")
    fun everyday(t: Tx): Boolean = t.isSpend && t.amt > 0 && t.amt < 10000 && t.day != null && t.cat !in NOT_EVERYDAY && Logic.subKey(t) == null && !t.name.contains("groceries", true)

    // ------------------------------------------------------------ people
    private val STOP = "to for from a an the of my me by in on at with and it i loan loaned loans money lent advance pay paid back payment next last month requested needed need asked quick ask gas top up some given gave returned return treat transport fix his her him please urgent recieved received taken week friendly small halfway test cash sadapay abl misc".split(" ").toSet()
    private fun words(s: String) = s.lowercase().replace(Regex("['\u2019]s\\b"), "").split(Regex("[^a-z]+")).filter { it.length > 2 && it !in STOP }
    class Person(val key: String) { val name = key.replaceFirstChar { it.uppercase() }; var given = 0.0; var back = 0.0; var bal = 0.0; var n = 0; val rows = ArrayList<Tx>(); var last: Int? = null }
    fun people(all: List<Tx>, settled: Map<String, Int>): List<Person> {
        val n = HashMap<String, Int>(); val out = LinkedHashMap<String, Person>()
        all.filter { it.cat == "loaned" && it.amt > 0 }.forEach { t -> words("${t.name} ${t.desc}").forEach { n.merge(it, 1, Int::plus) } }
        fun of(t: Tx) = words("${t.name} ${t.desc}").filter { n[it] != null }.sortedByDescending { n[it] }.firstOrNull()
        for (t in all) {
            val who = when { t.cat == "loaned" && t.amt > 0 -> of(t) ?: "someone"; t.cat == "influx" && t.amt < 0 -> of(t)?.takeIf { out[it] != null } ?: continue; else -> continue }
            val st = settled[who]; if (st != null && (t.day == null || t.day <= st)) continue
            val p = out.getOrPut(who) { Person(who) }
            if (t.amt > 0) { p.given += t.amt; p.bal += t.amt; p.n++ } else { val r = min(p.bal, -t.amt); p.back += r; p.bal -= r; if (r == 0.0) continue }
            p.rows += t; if (t.day != null) p.last = t.day
        }
        return out.values.sortedByDescending { it.n }
    }
    class DriverPeriod(val start: Int, val end: Int) { val label = MON[ymd(start).m]; var fares = 0.0; var loans = 0.0; var back = 0.0; var run = 0.0; val rows = ArrayList<Tx>() }
    class Driver(val per: List<DriverPeriod>, val fee: Double) {
        val fares = per.sumOf { it.fares }; val loans = per.sumOf { it.loans }; val back = per.sumOf { it.back }; val paid = fares + loans - back; val fees = per.size * fee; val over = per.lastOrNull()?.run ?: 0.0
    }
    /** The first 15th from which every day is on record, so a month begun halfway is not charged a full fee. */
    fun firstPeriod(cyc: List<Cycle>, all: List<Tx>, today: Int): Int {
        val y = ymd(all.mapNotNull { it.day }.filter { it >= cyc[0].start }.minOrNull() ?: today); return dayNum(y.y, y.m + if (y.d > 15) 1 else 0, 15)
    }
    fun driver(all: List<Tx>, key: String, fee: Double, from: Int, today: Int): Driver {
        val re = Regex("\\b$key\\b", RegexOption.IGNORE_CASE); val per = ArrayList<DriverPeriod>(); val y = ymd(from); var m = y.m
        while (dayNum(y.y, m, 15) <= today) { per += DriverPeriod(dayNum(y.y, m, 15), dayNum(y.y, m + 1, 15) - 1); m++ }
        for (t in all) {
            if (t.day == null || t.day < from) continue
            val p = per.firstOrNull { t.day in it.start..it.end } ?: continue; val s = "${t.name} ${t.desc}"
            if (t.cat == "transport" && t.amt > 0 && (Regex("\\btransport\\b", RegexOption.IGNORE_CASE).containsMatchIn(t.name) || re.containsMatchIn(s))) p.fares += t.amt
            else if (t.cat == "loaned" && re.containsMatchIn(s)) p.loans += t.amt
            else if ((t.cat == "influx" || t.cat == "transfer") && t.amt < 0 && re.containsMatchIn(s)) p.back -= t.amt
            else continue
            p.rows += t
        }
        var run = 0.0; per.forEach { run += it.fares + it.loans - it.back - fee; it.run = run }
        return Driver(per, fee)
    }

    // ------------------------------------------------------------ month by month, habits, one-offs
    /** Groceries money given to Mama each month in 2026 before the Tracking tab was kept, which has no rows for it. */
    const val GROCERIES_BEFORE = 35000.0
    /** The months with pay on record before the entries begin. */
    fun earlier(cyc: List<Cycle>, income: Map<String, IncomeRow>): List<String> = income.keys.filter { it >= "2026-01" && it < ym(cyc[0].start) }.sorted()
    private val GROCERIES = Regex("\\bgrocer", RegexOption.IGNORE_CASE)
    /** Groceries are the Family/Home entries named so; the rest of that category is the home itself. */
    fun isGroceries(t: Tx) = t.cat == "family/home" && GROCERIES.containsMatchIn(t.name)

    /** One pay cycle: what came in, what was saved and spent, and what was over or came from earlier money.
        How much is known: OPEN and TRACKED have entries, PARTIAL only a Saved figure, NONE neither. */
    enum class Track { OPEN, TRACKED, PARTIAL, NONE }
    class Flow(val ym: String, val known: Track, val received: Double?, val spent: Double?, val saved: Double?, val pm: Double?, val carry: Double?) {
        val name get() = MONTHS[ym.drop(5).toInt() - 1]; val label get() = name.take(3)
        val left: Double? get() = if (received != null && spent != null && saved != null) received - spent - saved else null
    }
    /** Every month from the first pay on record. Saved is how much Pay myself grew; Pay myself itself is a running total. */
    fun flows(cyc: List<Cycle>, income: Map<String, IncomeRow>): List<Flow> {
        val by = cyc.associateBy { ym(it.start) }; val keys = (income.keys + by.keys).filter { it >= "2026-01" }.sorted(); if (keys.isEmpty()) return emptyList()
        val out = ArrayList<Flow>(); var y = keys.first().take(4).toInt(); var m = keys.first().drop(5).toInt(); var prevPm: Double? = null; var run: Double? = null; var prev: Cycle? = null
        while (true) {
            val k = "%04d-%02d".format(y, m); if (k > keys.last()) break
            val c = by[k]; val i = income[k]; val carry = prev?.bal?.remaining; prev = c
            if (c != null) {
                val a = Logic.aggregate(c); val pm = c.tx.filter { it.cat == "savings" }.sumOf { it.amt }.takeIf { it > 0 }
                out += Flow(k, if (c.open) Track.OPEN else Track.TRACKED, i?.received, a.spent, i?.saved ?: pm?.let { it - (prevPm ?: 0.0) } ?: 0.0, pm, carry)
                prevPm = pm ?: prevPm; run = null
            } else {
                val s = i?.saved; val r = i?.received; run = s?.let { (run ?: 0.0) + it }; prevPm = null
                // no entries that month: whatever was not saved is taken as spent
                out += Flow(k, if (s != null && r != null) Track.PARTIAL else Track.NONE, r, if (s != null && r != null) max(0.0, r - s) else null, s, run, carry)
            }
            if (++m > 12) { m = 1; y++ }
        }
        return out
    }
    private val ROMAN = Regex("\\s+(i{1,3}|iv|v|\\d+)$")
    fun itemName(t: Tx): String = t.name.trim().lowercase().replace(ROMAN, "").ifEmpty { "?" }
    class Price(val name: String, val year: Double, val was: Double, val now: Double, val change: Double?)
    fun prices(cyc: List<Cycle>, most: Int): List<Price> {
        class E(val per: List<ArrayList<Double>>) { var n = 0 }
        val by = LinkedHashMap<String, E>()
        cyc.forEachIndexed { i, c -> c.tx.forEach { t ->
            if (!t.isSpend || t.amt <= 0 || t.cat == "loaned" || t.cat == "untracked") return@forEach
            val k = Logic.subKey(t) ?: t.name.trim().lowercase().replace(ROMAN, ""); if (k == "subscription") return@forEach
            val e = by.getOrPut(k) { E(cyc.map { ArrayList() }) }; e.n++; e.per[i] += t.amt
        } }
        val last = cyc.size - 1; val lo = max(0, last - 3); val span = if (last > lo) cyc[last].start - cyc[lo].start else 0
        return by.map { (k, e) ->
            val year = if (span > 0) e.per.subList(lo, last).sumOf { it.sum() } / span * 365 else 0.0
            val early = e.per.take(3).flatten(); val late = e.per.takeLast(3).flatten(); val was = median(early); val now = median(late)
            // buying in many small lots before and one big one now is not a price change
            val ch = if (early.size >= 4 && late.size >= 4 && was > 0 && late.size <= early.size * 2 && early.size <= late.size * 2) now / was - 1 else null
            e.n to Price(k, year, was, now, ch)
        }.filter { it.second.year > 0 && it.first >= 4 }.map { it.second }.sortedByDescending { it.year }.take(most)
    }
    fun oneOffs(cyc: List<Cycle>): List<Pair<Tx, String>> = cyc.flatMap { c -> c.tx.filter { it.isSpend && it.amt >= 10000 && it.cat != "loaned" && it.cat != "transport" && !it.name.contains("groceries", true) }.map { it to c.name } }.sortedByDescending { it.first.amt }
    class Refund(val refund: Boolean, val out: Tx, val back: Tx, val amt: Double)
    private val REPAID = Regex("\\b(return|returned|paid back|pay back|to friend)\\b", RegexOption.IGNORE_CASE)
    fun refunds(all: List<Tx>): List<Refund> {
        val out = ArrayList<Refund>(); val used = HashSet<Int>()
        for (t in all) {
            if (t.cat != "influx" || t.day == null || t.amt > -500) continue
            val a = -t.amt; val m = all.filter { it.isSpend && it.cat != "loaned" && it.row !in used && it.amt == a && it.day != null && abs(it.day - t.day) <= 60 }
            var ref = true
            var hit = m.firstOrNull { it.name.trim().equals(t.name.trim(), true) && it.day!! <= t.day }
            if (hit == null) { hit = m.firstOrNull { it.day!! >= t.day && REPAID.containsMatchIn("${it.name} ${it.desc}") }; ref = false }
            if (hit != null) { used += hit.row; out += Refund(ref, hit, t, a) }
        }
        return out
    }
    class Normal(val name: String, val label: String, val open: Boolean, val days: Int) { var spent = 0.0; var pass = 0.0; var once = 0.0; var untracked = 0.0; var blank = 0; val rest get() = spent - pass - once }
    /** Each cycle's spending split into money that only passed through, single buys of 10,000 or more, and the rest. */
    fun normal(cyc: List<Cycle>, all: List<Tx>): List<Normal> {
        val pass = refunds(all).associate { it.out.row to it.amt }; val ones = oneOffs(cyc).filter { it.first.row !in pass }.associate { it.first.row to it.first.amt }
        return cyc.mapIndexed { i, c ->
            val o = Normal(c.name, c.label, c.open, (if (i < cyc.size - 1) cyc[i + 1].start else c.end + 1) - c.start); val seen = HashSet<Int>()
            c.tx.forEach { t -> t.day?.let { seen += it }; if (t.isSpend) { o.spent += t.amt; o.pass += pass[t.row] ?: 0.0; o.once += ones[t.row] ?: 0.0; if (t.cat == "untracked") o.untracked += t.amt } }
            o.blank = (c.start until c.start + o.days).count { it !in seen }; o
        }
    }

    // ------------------------------------------------------------ weeks
    fun weekStart(day: Int, dow: Int): Int = day - ((ymd(day).w - dow + 7) % 7)
    class Item(val key: String, val cat: String) { var v = 0.0; var n = 0 }
    class Week(val start: Int, val open: Boolean, val part: Boolean) {
        val end = start + 6; val tx = ArrayList<Tx>(); var total = 0.0; val day = DoubleArray(7); val cat = LinkedHashMap<String, Double>(); val item = LinkedHashMap<String, Item>(); val seen = HashSet<Int>()
    }
    class Weeks(val list: List<Week>, val lost: Int)
    /** Spending cut into whole weeks. everydayOnly keeps what you decide week to week. */
    fun weekly(all: List<Tx>, cyc: List<Cycle>, today: Int, dow: Int, everydayOnly: Boolean): Weeks {
        val from = cyc[0].start; val pass = if (everydayOnly) refunds(all).map { it.out.row }.toSet() else emptySet(); val by = LinkedHashMap<Int, Week>(); var lost = 0
        var s = weekStart(from, dow); while (s <= today) { by[s] = Week(s, s + 6 >= today, s < from); s += 7 }
        for (t in all) {
            if (t.day == null || t.day < from || t.day > today) { if (t.isSpend) lost++; continue }
            val w = by[weekStart(t.day, dow)] ?: continue; w.seen += t.day - w.start
            if (!t.isSpend || (everydayOnly && (!everyday(t) || t.row in pass))) continue
            w.tx += t; w.total += t.amt; w.day[t.day - w.start] += t.amt; w.cat.merge(t.cat, t.amt, Double::plus)
            val k = itemName(t); w.item.getOrPut(k) { Item(k, t.cat) }.apply { v += t.amt; n++ }
        }
        return Weeks(by.values.toList(), lost)
    }
    /** The usual week: the middle value over up to n full weeks before week i, cut at the same weekday when days < 7. */
    class Usual(val n: Int, val total: Double, private val cats: List<Map<String, Double>>, private val items: List<Map<String, Double>>, val rest: Double, val day: List<Double>) {
        fun cat(k: String) = median(cats.map { it[k] ?: 0.0 })
        fun item(k: String) = median(items.map { it[k] ?: 0.0 })
    }
    fun usualWeek(w: List<Week>, i: Int, n: Int, days: Int): Usual {
        val p = (i - 1 downTo 0).map { w[it] }.filter { !it.part }.take(n)
        val cut = p.map { x -> x.tx.filter { it.day!! - x.start < days } }
        return Usual(p.size, median(cut.map { l -> l.sumOf { it.amt } }), cut.map { l -> l.groupBy { it.cat }.mapValues { e -> e.value.sumOf { it.amt } } },
            cut.map { l -> l.groupBy { itemName(it) }.mapValues { e -> e.value.sumOf { it.amt } } }, median(p.map { x -> x.day.drop(days).sum() }), (0..6).map { d -> median(p.map { it.day[d] }) })
    }
    class Since(val k: Int, val day: Double, val days: Int)
    fun sincePayday(cyc: List<Cycle>, w: List<Week>): List<Since> {
        val tx = w.flatMap { it.tx }
        return (0..4).map { k ->
            var v = 0.0; var d = 0
            for (i in 0 until cyc.size - 1) {
                val a = cyc[i].start + k * 7; val b = if (k == 4) cyc[i + 1].start else min(a + 7, cyc[i + 1].start)
                if (b <= a) continue
                d += b - a; tx.forEach { if (it.day!! in a until b) v += it.amt }
            }
            Since(k, if (d > 0) v / d else 0.0, d)
        }.filter { it.days >= 7 }
    }

    // ------------------------------------------------------------ rows worth tidying
    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { var pr = d[0]; d[0] = i; for (j in 1..b.length) { val t = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, pr + if (a[i - 1] == b[j - 1]) 0 else 1); pr = t } }
        return d[b.length]
    }
    private val TAIL = Regex("(\\s+(?:i{1,3}|iv|v|vi|\\d+))$", RegexOption.IGNORE_CASE)
    class Fix(val col: Int, val from: String, val to: String)
    class Tidy(val id: String, val row: Int, val title: String, val why: String, val fix: Fix?)
    fun tidy(rows: Rows, all: List<Tx>, cyc: List<Cycle>): List<Tidy> {
        val out = ArrayList<Tidy>(); fun cell(r: Int, c: Int) = Logic.cell(rows.getOrNull(r - 1), c)
        cyc.forEach { c -> c.tx.forEach { t ->
            if (t.day == null || abs(t.day - c.start) < 90) return@forEach
            val d = ymd(t.day); val y = listOf(ymd(c.start).y, ymd(c.end).y).firstOrNull { dayNum(it, d.m, d.d) in c.start - 5..c.end + 5 } ?: return@forEach
            val raw = cell(t.row, 3)
            out += Tidy("y${t.row}$raw", t.row, "${t.name} is dated $raw", "Every row around it is from $y.", Fix(3, raw, raw.replace(Regex("\\d{4}$"), "$y")))
        } }
        class G(val cat: String) { val rows = ArrayList<Tx>() }
        val by = LinkedHashMap<String, G>()
        all.forEach { t -> by.getOrPut(t.name.trim().lowercase().replace(TAIL, "")) { G(t.cat) }.rows += t }
        by.forEach { (a, g) ->
            if (a.length < 6 || g.rows.size > 2) return@forEach
            val best = by.entries.filter { (b, h) -> b != a && h.rows.size >= 5 && h.cat == g.cat && b[0] == a[0] && lev(a, b) <= if (a.length > 8) 2 else 1 }.maxByOrNull { it.value.rows.size } ?: return@forEach
            g.rows.forEach { t ->
                val raw = cell(t.row, 0); val to = best.key + (TAIL.find(raw)?.value ?: "")
                out += Tidy("n${t.row}$raw", t.row, "\"$raw\" looks like \"$to\"", "You wrote ${best.key} ${best.value.rows.size} times. Different spellings split its history.", Fix(0, raw, to))
            }
        }
        all.forEach { t ->
            if (t.amt <= 0 || Logic.subKey(t) == null || t.cat == "bills & subscriptions" || t.cat == "food") return@forEach
            val raw = cell(t.row, 5)
            out += Tidy("c${t.row}$raw", t.row, "${t.name} (${group(t.amt)}) is under $raw", "Your other rows for this bill are under Bills & subscriptions.", Fix(5, raw, "Bills & subscriptions"))
        }
        val seen = HashMap<String, Int>()
        all.forEach { t ->
            if (t.day == null || abs(t.amt) < 200) return@forEach
            val k = listOf(t.name.trim().lowercase(), t.desc.trim().lowercase(), t.amt, t.day, t.mode).joinToString("|")
            val s = seen[k]
            if (s != null) out += Tidy("d${t.row}$k", t.row, "${t.name} ${group(t.amt)} is there twice", "Rows $s and ${t.row} are identical. Delete one if it was a slip.", null) else seen[k] = t.row
        }
        return out.sortedByDescending { it.row }
    }
}
