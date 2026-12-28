package io.github.ahadgitit.ledger

import io.github.ahadgitit.ledger.core.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Compares the port with what the web app itself works out from the same rows. The rows are private, so the files
 *  are named by LEDGER_FIXTURE (the sheet) and LEDGER_GOLDEN (a folder of answers) and the test is skipped without them. */
class GoldenTest {
    private val sheet = System.getenv("LEDGER_FIXTURE")?.let { File(it) }
    private val dir = System.getenv("LEDGER_GOLDEN")?.let { File(it) }
    private fun rows(k: String): Rows = Json.parseToJsonElement(sheet!!.readText()).jsonObject[k]!!.jsonArray.map { r -> r.jsonArray.map { it.jsonPrimitive.content } }
    private var checked = 0

    private fun same(path: String, want: JsonElement, got: Any?) {
        checked++
        when {
            want is JsonNull -> assertTrue("$path: want null, got $got", got == null)
            want is JsonArray -> { val l = got as List<*>; assertEquals("$path size: $want / $l", want.size, l.size); want.forEachIndexed { i, w -> same("$path[$i]", w, l[i]) } }
            want is JsonPrimitive && want.isString -> assertEquals(path, want.content, got)
            else -> { val w = want.jsonPrimitive.double; val g = (got as Number).toDouble(); assertTrue("$path: want $w, got $g", abs(w - g) < 1e-6 * maxOf(1.0, abs(w))) }
        }
    }

    private fun check(file: String, today: Int, set: PlanSettings) {
        assumeTrue(sheet != null && dir != null)
        val rows = rows("Tracking!A1:G2002"); val p = Logic.parseTracking(rows); val all = p.all; val cyc = Logic.cycles(p, today)
        val o = Json.parseToJsonElement(File(dir, file).readText()).jsonObject
        o["cycles"]!!.jsonArray.forEachIndexed { i, e ->
            val w = e.jsonObject; val c = cyc[i]; val a = Logic.aggregate(c); val n = "cycle ${c.name}"
            fun s(k: String, v: Any?) = same("$n.$k", w[k]!!, v)
            s("name", c.name); s("start", c.start); s("end", c.end); s("n", c.tx.size); s("spent", a.spent); s("saved", a.saved); s("back", a.back); s("outside", a.outside)
            s("rem", c.bal?.remaining); s("off", c.bal?.offset); val r = Logic.rides(c.tx); s("rides", r.sumOf { it.amt }); s("office", r.count { it.office })
            w["acc"]!!.jsonObject.forEach { (k, v) -> same("$n.$k", v, c.bal!!.acc[k]) }
        }
        fun s(k: String, v: Any?) = same(k, o[k]!!, v)
        s("bills", cyc.indices.map { i -> Logic.bills(cyc, i).map { listOf(it.key, it.status, it.amount, it.day) } })
        s("skips", Logic.skips(all, today).map { listOf(it.start, it.count) })
        s("freq", listOf(8, 14, 20).map { h -> Brain.frequents(all, today, h, 8).map { Brain.asLine(it).removeSuffix(" cash") } })
        s("people", Brain.people(all, emptyMap()).map { listOf(it.key, it.given, it.back, it.bal, it.last) })
        s("driver1", Brain.firstPeriod(cyc, all, today).let { from -> Brain.driver(all, "touheed", 27000.0, from, today).let { d -> listOf(from) + d.per.map { listOf(it.fares, it.loans, it.back, it.run) } } }); s("earlier", Brain.earlier(cyc, Logic.parseIncome(rows("Income!A1:E200"))))
        s("driver", Brain.driver(all, "touheed", 27000.0, cyc[1].start, today).let { listOf(it.paid, it.fees, it.over, it.per.size) })
        s("home", cyc.map { c -> listOf(c.tx.filter { Brain.isGroceries(it) }, c.tx.filter { it.cat == "renovation" }, c.tx.filter { it.cat == "family/home" && !Brain.isGroceries(it) }, c.tx.filter { it.cat == "food" }, c.tx.filter { Logic.rideOf(it) != null }).map { l -> l.sumOf { it.amt } } })
        s("flow", Brain.flows(cyc, Logic.parseIncome(rows("Income!A1:E200"))).map { listOf(it.ym, when (it.known) { Brain.Track.OPEN -> "open"; Brain.Track.TRACKED -> "tracked"; Brain.Track.PARTIAL -> "partial"; Brain.Track.NONE -> "untracked" }, it.received, it.spent, it.saved, it.pm, it.carry, it.left) })
        s("prices", Brain.prices(cyc, 12).map { listOf(it.name, it.year, it.was, it.now, it.change) })
        s("normal", Brain.normal(cyc, all).map { listOf(it.spent, it.pass, it.once, it.untracked, it.blank, it.days) })
        s("refunds", Brain.refunds(all).map { listOf(if (it.refund) "refund" else "repaid", it.out.row, it.back.row) })
        listOf(false to 1, true to 6).forEachIndexed { n, (day, dow) ->
            val g = o["weeks"]!!.jsonArray[n].jsonObject; val k = Brain.weekly(all, cyc, today, dow, day); val l = k.list
            same("weeks$n.lost", g["lost"]!!, k.lost)
            same("weeks$n", JsonArray(g["w"]!!.jsonArray.map { JsonArray(it.jsonArray.dropLast(1)) }), l.mapIndexed { i, x -> val u = Brain.usualWeek(l, i, 8, if (x.open) minOf(7, today - x.start + 1) else 7); listOf(x.start, x.total, x.tx.size, u.n, u.total, u.rest, u.cat("food"), u.item("lunch")) })
            same("since$n", g["since"]!!, Brain.sincePayday(cyc, l).map { listOf(it.k, it.day, it.days) })
        }
        s("tidy", Brain.tidy(rows, all, cyc).map { listOf(it.row, it.title, it.fix?.to) })
        val fc = o["fc"]!!.jsonObject; val m = Forecast.model(all, cyc, today, set)
        if ("msg" in fc) { assertTrue(m is Forecast.NoModel); return }
        m as Forecast.Model; val c = Forecast.compute(m, set, false); val only = Forecast.compute(m, set, true)
        fun f(k: String, v: Any?) = same("fc.$k", fc[k]!!, v)
        f("days", m.days); f("pay", m.pay); f("remaining", m.remaining); f("saved", m.saved); f("food", m.usualFood); f("shop", m.usualShop); f("ride", m.ride.amt); f("rate", m.ride.rate); f("perDay", m.ride.perDay); f("month", m.rideMonth)
        f("ess", m.ess.map { listOf(it.key, it.amt, it.spent, it.months) }); f("base", c.base); f("left", c.left); f("rec", c.rec); f("short", c.short); f("only", only.base)
        val sim = o["sim"]!!.jsonObject; val u = Forecast.outlook(m, set); val lab = Forecast.lab(u, set)
        same("start", sim["start"]!!, u.start); same("shopLimit", sim["limit"]!!, u.shopLimit); same("exp", sim["exp"]!!, u.expSurprise)
        same("rows", sim["rows"]!!, u.rows.map { listOf(it.m.ym, it.salary, it.spend, it.shop, it.surprise, it.likely, it.p10, it.bal, it.p90) }); same("tweaked", sim["tp"]!!, lab.path)
        sim["labm"]!!.jsonObject.forEach { (k, v) -> same("lab.$k", v, lab.month[k]) }
        println("$file: $checked values agree")
    }
    @Test fun dayBefore() = check("g-20811.json", 20811, PlanSettings())
    @Test fun today() = check("g-20812.json", 20812, PlanSettings())
    @Test fun earlier() = check("g-20805.json", 20805, PlanSettings())
    @Test fun nextMonth() = check("g-20830.json", 20830, PlanSettings())
    @Test fun withSettings() = check("g-set.json", 20812, PlanSettings(shopCap = 4000.0, planned = listOf(Planned("2027-02", "x", 25000.0)), inflows = listOf(Planned("2027-03", "", 10000.0)), hz = 12, level = 1, lab = mapOf("food" to -20, "shop" to 10, "sal" to 5), salFrom = 2))

    @Test fun typedLines() {
        assumeTrue(sheet != null && dir != null)
        val look = Brain.Look(Logic.parseTracking(rows("Tracking!A1:G2002")).all); val o = Json.parseToJsonElement(File(dir, "g-20812.json").readText()).jsonObject["parse"]!!.jsonArray
        val lines = Json.parseToJsonElement(File(dir, "lines.json").readText()).jsonArray.map { it.jsonPrimitive.content }
        lines.forEachIndexed { i, t ->
            val got = Brain.parseText(t, 20812, look); val want = o[i].jsonArray
            println("$t  ->  " + got.joinToString { "${it.name}|${it.amt}|${it.desc}|${dm(it.day)}|${it.mode}|${it.cat}|${it.move}|${it.err}" })
            assertEquals(t, want.size, got.size)
            want.forEachIndexed { j, w -> val x = w.jsonArray; val g = got[j]
                same("$t.name", x[0], g.name); same("$t.amt", x[1], g.amt); same("$t.desc", x[2], g.desc); same("$t.day", x[3], g.day)
                if (x[5] !is JsonNull) { same("$t.cat", x[5], g.cat?.lowercase()); same("$t.err", x[6], g.err) } }
        }
    }
}
