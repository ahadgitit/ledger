package io.github.ahadgitit.ledger

import io.github.ahadgitit.ledger.core.*
import org.junit.Assert.*
import org.junit.Test

class RidesTest {
    private fun rides(vararg r: List<String>) = Logic.rides(Logic.parseTracking(listOf(listOf("May"), listOf("Expense", "Amount", "Description", "Date", "Payment mode", "Category")) + r).all)
    @Test fun onlyTheCategoryDecides() {
        val l = rides(listOf("indirve", "400", "office to home", "20/05/2026", "Cash", "InDrive"), listOf("Taxi", "300", "", "21/05/2026", "Cash", " indrive "),
            listOf("sam", "500", "indrive", "22/05/2026", "Cash", "Transport"), listOf("indrive", "200", "", "23/05/2026", "Cash", "loaned"), listOf("indrive", "-100", "refund", "24/05/2026", "Cash", "InDrive"))
        assertEquals(listOf(400.0, 300.0), l.map { it.amt }); assertEquals("Office \u2192 Home", l[0].route); assertEquals("Taxi", l[1].route)
    }
}
