package io.github.ahadgitit.ledger

import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.widget.TextView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.ahadgitit.ledger.core.*
import io.github.ahadgitit.ledger.data.*
import io.github.ahadgitit.ledger.widget.BalanceWidget
import io.github.ahadgitit.ledger.widget.Notify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files

class FakeApp : App() {
    val sheet = FakeSheets(Sample.rows(months = MONTHS.take(8).toList(), firstPay = todayNum() - 215, today = todayNum() - 1), Sample.income)
    override fun makeUpdates() = Updates(Files.createTempDirectory("u").toFile(), 1, scope, "http://127.0.0.1:9/") {}
    override fun makeStore() = Store(Files.createTempDirectory("l").toFile(), sheet, scope)
}

/** The real activities, theme, manifest and widget, on a pretend phone with a pretend sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-420dpi", application = FakeApp::class)
class LaunchTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<FakeApp>()
    private fun until(what: String, f: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!f()) { assertTrue("waited for $what", System.currentTimeMillis() < end); shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) } }
    private fun connected() { runBlocking { app.store.sync() }; until("book") { app.store.book.value != null } }

    @Test fun firstOpenThenConnect() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Connect Google Sheets").performClick(); until("book") { app.store.book.value != null }; rule.waitForIdle()
            rule.onNodeWithText("In ABL").assertExists()
            listOf("Spending", "Entries", "Plan", "Insights").forEach { t -> rule.onAllNodesWithText(t).onLast().performClick(); rule.waitForIdle() }
            rule.onNodeWithContentDescription("Settings").performClick(); rule.onNodeWithText("Google Sheet").assertExists(); rule.onNodeWithContentDescription("Back").performClick()
            rule.onNodeWithContentDescription("Add an expense").performClick(); rule.waitForIdle(); rule.onNodeWithTag("line").performTextInput("lunch 350 daal"); rule.waitForIdle()
            val n = app.store.book.value!!.all.size; rule.onNodeWithText("Add Rs 350").performClick(); until("entry") { app.store.jobs.value.isEmpty() && app.store.book.value!!.all.size == n + 1 }
            rule.waitForIdle(); rule.onNodeWithText("Undo").performClick(); until("undo") { app.store.book.value!!.all.size == n }
        }
    }
    @Test fun theFirstOpeningAfterAnUpdateSaysSoOnce() {
        connected(); app.store.setPrefs { it.copy(connected = true, seen = 0) }; val t = "This is Ledger ${BuildConfig.VERSION_NAME}."
        ActivityScenario.launch(MainActivity::class.java).use { rule.waitForIdle(); rule.onNodeWithText(t, substring = true).assertExists() }
        ActivityScenario.launch(MainActivity::class.java).use { rule.waitForIdle(); rule.onNodeWithText(t, substring = true).assertDoesNotExist() }
    }
    @Test fun sharedTextAddsWithoutTheApp() {
        connected(); val n = app.store.book.value!!.all.size
        ActivityScenario.launch<AddActivity>(Intent(app, AddActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "dinner 900 pizza")).use {
            rule.waitForIdle(); rule.onNodeWithText("Add Rs 900").performClick(); until("entry") { app.store.jobs.value.isEmpty() && app.store.book.value!!.all.size == n + 1 }
        }
        assertEquals("pizza", app.store.book.value!!.all.last().desc)
    }
    @Test fun widgetFollowsTheSheet() {
        connected(); val m = shadowOf(AppWidgetManager.getInstance(app)); val id = m.createWidget(BalanceWidget::class.java, R.layout.widget); BalanceWidget.update(app)
        val was = app.store.book.value!!.balance!!.acc["Cash"]!!; fun shown() = m.getViewFor(id).findViewById<TextView>(R.id.v2).text.toString()
        assertEquals(group(was), shown()); app.store.add(listOf(Item("tea", 50.0, "", sheetDate(todayNum()), "Cash", "Food"))); until("widget") { shown() == group(was - 50) }
    }
    @Test fun reminderOnlyWhenNothingIsLogged() {
        connected(); val nm = shadowOf(app.getSystemService(NotificationManager::class.java)); runBlocking { Notify.evening(app, app.store) }; assertEquals(1, nm.size())
        app.getSystemService(NotificationManager::class.java).cancelAll(); app.store.add(listOf(Item("tea", 50.0, "", sheetDate(todayNum()), "Cash", "Food"))); until("entry") { app.store.book.value!!.all.last().name == "tea" }
        runBlocking { Notify.evening(app, app.store) }; assertEquals(0, nm.size())
    }
    @Test fun pickingTheReminderHour() { Work.remind(app, true, 21); Work.remind(app, false, 21); Work.send(app) }
}
