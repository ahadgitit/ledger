package io.github.ahadgitit.ledger

import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.RoborazziOptions
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import io.github.ahadgitit.ledger.ui.*
import io.github.ahadgitit.ledger.widget.BalanceWidget
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Plain application, so no Google client or background work starts in a test. */
class TestApp : android.app.Application()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-420dpi", application = TestApp::class)
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val shots = System.getenv("LEDGER_SHOTS")
    private val real = System.getenv("LEDGER_FIXTURE")?.takeIf { System.getenv("LEDGER_REAL") != null }?.let { File(it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun end() = scope.cancel()

    private val fake: FakeSheets by lazy {
        val j = real?.let { Json.parseToJsonElement(it.readText()).jsonObject }; fun r(k: String): Rows = j!![k]!!.jsonArray.map { r -> r.jsonArray.map { it.jsonPrimitive.content } }
        if (j != null) FakeSheets(r("Tracking!A1:G2002"), r("Income!A1:E200")) else FakeSheets(Sample.rows(today = todayNum(), firstPay = dayNum(ymd(todayNum()).y, ymd(todayNum()).m - 7, 20), months = (0..7).map { MONTHS[(ymd(todayNum() - 19).m + 6 + it + if (ymd(todayNum()).d >= 20) 0 else 11) % 12] }), Sample.income)
    }
    private fun store(plan: PlanSettings = PlanSettings()): Store {
        val s = Store(Files.createTempDirectory("l").toFile(), fake, scope); s.setPlan { plan }
        runBlocking { assertTrue(s.status.value.error ?: "sync", s.sync()); withTimeout(20_000) { while (s.book.value == null || s.book.value!!.plan != plan) delay(20) } }
        return s
    }
    private fun shot(name: String) { if (shots != null) rule.onRoot().captureRoboImage("$shots/${if (real != null) "real-" else ""}$name.png", RoborazziOptions(recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.75))) }
    private fun show(c: @Composable () -> Unit) { rule.setContent { LedgerTheme(c) }; rule.waitForIdle() }
    private fun app(tab: Int = 0, plan: PlanSettings = PlanSettings(), f: Nav.() -> Unit = {}): Nav { val n = Nav(store(plan)).apply { this.tab = tab; f() }; show { Root(n, null, {}, true, {}) }; return n }
    /** The whole length of a page, not only what fits a phone. */
    private fun long(name: String, tab: Int, plan: PlanSettings = PlanSettings(), f: Nav.() -> Unit = {}) { app(tab, plan, f); shot(name) }

    @Test @Config(qualifiers = "w393dp-h1900dp-420dpi") fun today() { long("today", 0); rule.onNodeWithText("Left to spend today").assertDoesNotExist(); listOf("Remaining", "Savings", "In ABL", "Sadapay", "Cash").forEach { rule.onNodeWithText(it).assertExists() } }
    @Test @Config(qualifiers = "w393dp-h2600dp-420dpi") fun weeks() {
        long("weeks", 1); rule.onNodeWithText("After payday").assertDoesNotExist(); assertTrue(rule.onAllNodesWithText(" pay, ", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onAllNodes(SemanticsMatcher("opens a cell") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label?.contains(", week of ") == true }).onFirst().performScrollTo().performClick(); rule.waitForIdle(); shot("week-cell")
    }
    @Test @Config(qualifiers = "w320dp-h3000dp-320dpi", fontScale = 1.3f) fun smallPhoneBigTextWeeks() = long("small-weeks", 1)
    @Test @Config(qualifiers = "w393dp-h3200dp-420dpi") fun months() { long("months", 1) { spending = 1 }; rule.onNodeWithText("Show all").performClick(); rule.waitForIdle(); rule.onNodeWithText("InDrive in", substring = true).assertExists() }
    @Test @Config(qualifiers = "w393dp-h852dp-420dpi") fun entries() { long("entries", 2); rule.onAllNodesWithText("lunch", substring = true, ignoreCase = true).onFirst().assertExists() }
    @Test @Config(qualifiers = "w393dp-h4300dp-420dpi") fun plan() = long("plan", 3, PlanSettings(shopCap = 4000.0, lab = mapOf("food" to -20), planned = listOf(Planned(ym(todayNum() + 60), "Phone", 25000.0)))).also { rule.onNodeWithText("a day until", substring = true).assertDoesNotExist(); rule.onNodeWithText("a day left", substring = true).assertDoesNotExist() }
    @Test @Config(qualifiers = "w393dp-h5200dp-420dpi") fun insights() {
        long("insights", 4); listOf("Money in, out and saved", "Groceries, renovation and home").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("Right after payday").assertDoesNotExist(); rule.onNodeWithContentDescription("Paid to Touheed each month", substring = true).assertExists(); rule.onAllNodesWithText("Renovation").onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("InDrive each month", substring = true).performScrollTo().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.9f, height / 2f)) }; rule.waitForIdle(); rule.onNodeWithText("InDrive, ", substring = true).assertExists()
    }
    @Test @Config(qualifiers = "w393dp-h1600dp-420dpi") fun cycle() = long("cycle", 0) { full = Full.Cycle }
    @Test @Config(qualifiers = "w393dp-h1400dp-420dpi") fun settings() = long("settings", 0) { full = Full.Settings }
    @Test @Config(qualifiers = "w320dp-h640dp-320dpi", fontScale = 1.3f) fun smallPhoneBigText() = long("small-today", 0)
    @Test @Config(qualifiers = "w320dp-h2400dp-320dpi", fontScale = 1.3f) fun smallPhoneBigTextPlan() { val n = app(3); shot("small-plan"); val m = n.store.book.value!!.model!!; val left = Forecast.compute(m, PlanSettings(), false).left!!
        rule.onNodeWithText("Food per day").assertExists(); rule.onAllNodesWithText(fmt(kotlin.math.floor(maxOf(0.0, left) / m.days))).onFirst().assertExists(); rule.onNodeWithText("Set your shopping cap").assertDoesNotExist() }
    @Test @Config(qualifiers = "w320dp-h5200dp-320dpi", fontScale = 1.3f) fun smallPhoneBigTextInsights() { long("small-insights", 4); rule.onNodeWithText("Show all", substring = true).performClick(); rule.waitForIdle(); rule.onNodeWithText("Show the last 6 months").assertExists() }

    private fun panel(s: Store, sheet: Sheet, n: Nav = Nav(s)) = show { Box(Modifier.fillMaxSize().background(C.bg), Alignment.BottomCenter) { SheetBody(n, s.book.value!!, sheet) } }
    @Test fun addTyped() {
        val s = store(); panel(s, Sheet.Add("lunch 670 chaat\ncashout 5k")); shot("add"); val was = s.book.value!!.balance!!.acc["Sadapay"]!!; val n = s.book.value!!.all.size
        rule.onNodeWithText("Add 2 entries", substring = true).assertIsEnabled().performClick(); rule.waitForIdle()
        runBlocking { withTimeout(20_000) { while (fake.writes == 0 || s.jobs.value.isNotEmpty() || s.book.value!!.all.size != n + 2) delay(20) } }
        assertEquals(was - 670 - 5100, s.book.value!!.balance!!.acc["Sadapay"]!!, 0.01)
    }
    @Test fun addPickCategory() {
        val s = store(); panel(s, Sheet.Add("gizmo 500")); rule.onNodeWithText("Add Rs 500").assertIsNotEnabled(); rule.onNodeWithText("Choose a category").performClick(); shot("add-category")
        rule.onNodeWithText("Shopping").performScrollTo().performClick(); rule.onNodeWithText("Add Rs 500").assertIsEnabled()
    }
    @Test fun addEmpty() { panel(store(), Sheet.Add()); shot("add-empty"); rule.onAllNodesWithText("Add").onLast().assertIsNotEnabled() }
    @Test fun addRealBalance() { panel(store(), Sheet.Add("cash 500")); shot("add-real") }
    @Test fun addForm() { panel(store(), Sheet.Add(form = true)); shot("add-form") }
    @Test fun edit() { val s = store(); val b = s.book.value!!; val t = b.cycles.last().tx.last { it.cat == "food" }; panel(s, Sheet.Edit(t)); shot("edit"); rule.onNodeWithContentDescription("Delete this entry").performClick(); shot("edit-delete"); rule.onNodeWithText("Keep it").assertExists() }
    @Test fun balances() { panel(store(), Sheet.Balances); rule.onNodeWithContentDescription("Cash").performTextReplacement("900"); shot("balances"); rule.onNodeWithText("Log the difference as entries").assertIsEnabled() }
    @Test fun connect() { val s = Store(Files.createTempDirectory("l").toFile(), fake, scope); show { Root(Nav(s), null, {}, true, {}) }; shot("connect"); rule.onNodeWithText("Connect Google Sheets").assertExists() }
    @Test fun over() { val s = store(); show { Over(s, Sheet.Add("lunch 350"), false, {}, {}, {}) }; shot("over") }
    @Test fun offline() { val s = store(); fake.offline = true; s.add(listOf(Item("lunch", 300.0, "", sheetDate(todayNum()), "Cash", "Food"))); runBlocking { withTimeout(20_000) { while (s.status.value.busy || s.status.value.error == null || s.book.value!!.waiting.isEmpty()) delay(20) } }; show { Root(Nav(s), null, {}, true, {}) }; shot("offline"); rule.onNodeWithText("1 entry waiting to be sent").assertExists() }

    @Test fun widget() {
        val b = store().book.value!!; val d = rule.activity.resources.displayMetrics.density
        rule.runOnUiThread {
            val col = android.widget.LinearLayout(rule.activity).apply { orientation = android.widget.LinearLayout.VERTICAL; setBackgroundColor(0xFF405060.toInt()); setPadding(40, 40, 40, 40) }
            listOf(Triple(330, 290, b), Triple(330, 200, b), Triple(330, 130, b), Triple(200, 70, b), Triple(330, 110, null)).forEach { (w, h, bk) ->
                val v = BalanceWidget.views(rule.activity, bk, Prefs(), Status(), h, w).apply(rule.activity, col); col.addView(v, android.widget.LinearLayout.LayoutParams((w * d).toInt(), (h * d).toInt()).apply { bottomMargin = 30 })
            }
            rule.activity.setContentView(col)
        }
        rule.waitForIdle(); if (shots != null) rule.activity.findViewById<View>(android.R.id.content).captureRoboImage("$shots/widget.png")
        val v = BalanceWidget.views(rule.activity, b, Prefs(hideWidget = true), Status(), 290).apply(rule.activity, FrameLayout(rule.activity)); assertEquals("\u2022\u2022\u2022\u2022", v.findViewById<android.widget.TextView>(R.id.v0).text.toString())
    }
}
