package io.github.ahadgitit.ledger

import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class WriterTest {
    private fun item(n: String, a: Double, mode: String = "Sadapay", cat: String = "Food", desc: String = "", move: Double = 0.0) = Item(n, a, desc, "25/12/2026", mode, cat, move)
    private fun acc(f: FakeSheets) = Grid.blocks(f.rows()).last().let { b -> b.acc.mapValues { it.value.value } + b.g.mapValues { it.value.value } }
    private class Env(val f: FakeSheets, val s: Store, val said: List<Message>, val dir: File)
    private fun env(dir: File = Files.createTempDirectory("ledger").toFile(), f: FakeSheets = FakeSheets(Sample.rows(), Sample.income), body: suspend TestScope.(Env) -> Unit) = runTest {
        val d = UnconfinedTestDispatcher(testScheduler); val sc = CoroutineScope(d + SupervisorJob()); val s = Store(dir, f, sc, d); val said = ArrayList<Message>(); sc.launch { s.messages.collect { said += it } }
        try { s.sync(); body(Env(f, s, said, dir)) } finally { sc.cancel() }
    }
    private fun job(vararg i: Item) = Job("x", i.toList(), 0)

    @Test fun addLowersTheAccountAndStaysReconciled() = env { e ->
        val was = acc(e.f); val n = e.f.rows().size; val p = Grid.place(e.f.rows())
        e.s.add(listOf(item("lunch", 670.0, desc = "chaat"), item("snacks", 100.0, "Cash")))
        val now = acc(e.f)
        assertEquals(was["Sadapay"]!! - 670, now["Sadapay"]!!, 0.0); assertEquals(was["Cash"]!! - 100, now["Cash"]!!, 0.0); assertEquals(0.0, now["offset"]!!, 0.0); assertEquals(was["remaining"]!! - 770, now["remaining"]!!, 0.0)
        assertEquals("lunch", Grid.itemAt(e.f.rows(), p.row)!!.name); assertEquals(1, e.f.writes); assertTrue(e.s.jobs.value.isEmpty()); assertTrue(e.f.rows().size >= n)
        // and undo takes both out again
        e.said.last { it.action == "Undo" }.run!!(); assertEquals(was, acc(e.f)); assertNull(Grid.itemAt(e.f.rows(), p.row))
    }
    @Test fun offlineEntriesCountAtOnceAndGoLater() = env { e ->
        e.f.offline = true; val was = acc(e.f); e.s.add(listOf(item("lunch", 500.0))); e.s.add(listOf(item("cashout fee", 100.0, cat = "transfer", desc = "5k cashout", move = 5000.0)))
        assertEquals(2, e.s.jobs.value.size); assertEquals(0, e.f.writes)
        val b = e.s.book.value!!.balance!!; assertEquals(was["Sadapay"]!! - 5600, b.acc["Sadapay"]!!, 0.0); assertEquals(was["Cash"]!! + 5000, b.acc["Cash"]!!, 0.0); assertEquals(was["remaining"]!! - 600, b.remaining, 0.0); assertEquals(0.0, b.offset!!, 0.0)
        assertEquals(2, e.s.book.value!!.waiting.size)
        // the app is closed and opened again without a connection: they are still there
        val d2 = UnconfinedTestDispatcher(testScheduler); val sc = CoroutineScope(d2 + SupervisorJob()); val s2 = Store(e.dir, e.f, sc, d2); assertEquals(2, s2.jobs.value.size)
        e.f.offline = false; assertTrue(s2.sync()); val now = acc(e.f); val b2 = s2.book.value!!.balance!!
        assertEquals(b.acc, b2.acc); assertEquals(b.remaining, b2.remaining, 0.0); assertEquals(b.acc["Sadapay"]!!, now["Sadapay"]!!, 0.0); assertEquals(2, e.f.writes); sc.cancel()
    }
    @Test fun aLostAnswerNeverWritesTwice() = env { e ->
        val was = acc(e.f); val n = e.s.book.value!!.all.size; e.f.loseAnswer = true
        e.s.add(listOf(item("dinner", 900.0))); assertEquals(1, e.s.jobs.value.size); assertNotNull(e.s.jobs.value[0].row)
        assertEquals(was["Sadapay"]!! - 900, e.s.book.value!!.balance!!.acc["Sadapay"]!!, 0.0)
        assertTrue(e.s.sync()); assertEquals(1, e.f.writes); assertEquals(was["Sadapay"]!! - 900, acc(e.f)["Sadapay"]!!, 0.0); assertEquals(n + 1, e.s.book.value!!.all.size)
    }
    @Test fun aLostAnswerWithDecimalsNeverWritesTwice() = env { e ->
        e.f.loseAnswer = true; e.s.add(listOf(item("fuel", 1234.5))); assertTrue(e.s.sync()); assertEquals(1, e.f.writes)
    }
    @Test fun anEntryAddedElsewhereMeanwhileIsKept() = env { e ->
        e.f.failWrites = true; e.s.add(listOf(item("dinner", 900.0))); val row = e.s.jobs.value[0].row!!
        e.f.failWrites = false; e.f.put(listOf(Cells("Tracking!A$row:F$row", listOf(item("tea", 50.0, "Cash").cells))))
        assertTrue(e.s.sync()); assertEquals("tea", Grid.itemAt(e.f.rows(), row)!!.name); assertEquals("dinner", Grid.itemAt(e.f.rows(), row + 1)!!.name)
    }
    @Test fun formulasInBalancesAreLeftAlone() = env { e ->
        val c = Grid.blocks(e.f.rows()).last().acc["Sadapay"]!!; e.f.t["Tracking"]!![c.row - 1][6] = "=SUM(B1:B2)"
        e.s.add(listOf(item("lunch", 100.0))); assertEquals("=SUM(B1:B2)", e.f.t["Tracking"]!![c.row - 1][6]); assertTrue(e.said.any { "formula" in it.text })
    }
    @Test fun theSheetGrowsWhenFull() = env(f = FakeSheets(Sample.rows(), Sample.income).also { it.size = Grid.place(it.rows()).row - 1 }) { e ->
        e.s.add(listOf(item("lunch", 100.0))); assertTrue(e.f.grown >= 500); assertTrue(e.s.jobs.value.isEmpty())
    }
    @Test fun editDeleteAndUndo() = env { e ->
        val before = e.f.rows(); val t = e.s.book.value!!.cycles.last().tx.last { it.cat == "food" && it.mode == "Sadapay" }; val was = acc(e.f); val it0 = Grid.itemAt(before, t.row)!!
        assertTrue(e.s.edit(t.row, it0, it0.copy(amt = it0.amt + 200, mode = "Cash"), true))
        assertEquals(was["Sadapay"]!! + it0.amt, acc(e.f)["Sadapay"]!!, 0.0); assertEquals(was["Cash"]!! - it0.amt - 200, acc(e.f)["Cash"]!!, 0.0); assertEquals(0.0, acc(e.f)["offset"]!!, 0.0)
        e.said.last().run!!(); assertEquals(before, e.f.rows())
        assertTrue(e.s.delete(t.row, it0, true)); assertEquals(was["Sadapay"]!! + it0.amt, acc(e.f)["Sadapay"]!!, 0.0); assertEquals(0.0, acc(e.f)["offset"]!!, 0.0)
        assertEquals(before.count { Logic.filled(it) } - 1, e.f.rows().count { Logic.filled(it) })
        e.said.last().run!!(); assertEquals(before.map { r -> r.take(6) }, e.f.rows().map { r -> r.take(6) }.take(before.size)); assertEquals(was, acc(e.f))
        // an older month: the row goes, the balances stay
        val old = e.s.book.value!!.cycles[2].tx[5]; val oi = Grid.itemAt(e.f.rows(), old.row)!!; assertTrue(e.s.delete(old.row, oi, true)); assertEquals(was["Sadapay"], acc(e.f)["Sadapay"])
        // someone changed it in the sheet: refuse
        assertFalse(e.s.edit(t.row, it0.copy(amt = 1.0), it0, true))
    }
    @Test fun setBalances() = env { e ->
        val b = Grid.blocks(e.f.rows()).last(); val was = acc(e.f); assertTrue(e.s.balances(b.head, mapOf("Cash" to 300.0, "start" to 90000.0))); assertEquals(300.0, acc(e.f)["Cash"]!!, 0.0); assertEquals(90000.0, acc(e.f)["start"]!!, 0.0)
        e.said.last().run!!(); assertEquals(was, acc(e.f))
        // a correction logged as untracked keeps the sheet in balance
        e.s.add(listOf(item("untracked", was["Cash"]!! - 300, "Cash", "untracked"))); assertEquals(300.0, acc(e.f)["Cash"]!!, 0.0); assertEquals(0.0, acc(e.f)["offset"]!!, 0.0)
    }
    @Test fun newPayCycle() = env { e ->
        val l = e.s.lastMonth(e.s.book.value!!)!!; val c = Writer.NewCycle("January", dayNum(2027, 0, 19), 160000.0, 120000.0, mapOf("ABL" to 250000.0, "Sadapay" to 3000.0, "Cash" to 500.0, "At home" to 0.0), 35000.0, "ABL", true)
        assertTrue(e.said.joinToString { it.text }, e.s.newCycle(c)); val a = acc(e.f); assertEquals(215000.0, a["ABL"]!!, 0.0); assertEquals(253500.0, a["start"]!!, 0.0); assertEquals(155000.0, a["spent"]!!, 0.0); assertEquals(0.0, a["offset"]!!, 0.0)
        assertEquals("=SUM(B${l.head + 2}:B${l.lastEntry})", e.f.t["Tracking"]!![l.head + 2][6]); assertEquals(listOf("2027", "1", "160000"), e.f.t["Income"]!!.last()); assertEquals("January", e.s.book.value!!.month)
        assertFalse(e.s.newCycle(c)); e.s.add(listOf(item("lunch", 200.0))); assertEquals(2800.0, acc(e.f)["Sadapay"]!!, 0.0); assertEquals(0.0, acc(e.f)["offset"]!!, 0.0)
    }
    @Test fun noIncomeTabYet() = env(f = FakeSheets(Sample.rows())) { e -> assertNotNull(e.s.book.value); assertTrue(e.s.income(2026, 12, 150000.0)); assertEquals(150000.0, e.s.book.value!!.income["2026-12"]!!.received!!, 0.0) }
    @Test fun undoBeforeItWasSent() = env { e -> e.f.offline = true; e.s.add(listOf(item("lunch", 1.0))); e.said.last { it.action == "Undo" }.run!!(); assertTrue(e.s.jobs.value.isEmpty()) }
    @Test fun cashout() {
        val look = Brain.Look(Logic.parseTracking(FakeSheets(Sample.rows()).rows()).all); val d = Brain.parseText("cashout 5k", Sample.TODAY, look)[0]
        assertEquals("transfer", d.name); assertEquals(100.0, d.amt, 0.0); assertEquals(5000.0, d.move, 0.0); assertEquals("5k cashout", d.desc); assertEquals("Sadapay" , d.mode)
        assertEquals(350.0, Brain.parseText("lunch 300+50", Sample.TODAY, look)[0].amt, 0.0); assertEquals("Cash" to 500.0, Brain.realBalance("cash 500")); assertNull(Brain.realBalance("lunch 500"))
    }
}
