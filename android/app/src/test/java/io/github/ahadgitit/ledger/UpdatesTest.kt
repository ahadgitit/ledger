package io.github.ahadgitit.ledger

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ahadgitit.ledger.data.*
import io.github.ahadgitit.ledger.ui.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Finding, downloading and starting an update, against a stand-in for the web page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-420dpi", application = FakeApp::class)
class UpdatesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val files = HashMap<String, ByteArray>(); private val asked = ArrayList<String>(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    init { thread { while (true) { val c = try { server.accept() } catch (e: Exception) { break }; c.use { val r = it.getInputStream().bufferedReader(); val p = r.readLine().split(" ")[1].substringBefore("?").removePrefix("/"); while (!r.readLine().isNullOrEmpty()) Unit
        synchronized(asked) { asked += p }; val b = files[p]; it.getOutputStream().run { write("HTTP/1.1 ${if (b == null) 404 else 200} X\r\nContent-Length: ${b?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray()); b?.let { write(it) }; flush() } } } } }
    @After fun end() { server.close(); scope.cancel() }

    private val apk = ByteArray(200_000) { (it * 7).toByte() }; private val dir = Files.createTempDirectory("u").toFile(); private val got = ArrayList<File>(); private var time = 1_000_000_000L
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun put(code: Int, file: String = "Ledger-2.0.apk", sum: String = sha(apk), size: Int = apk.size) { files["latest.json"] = """{"code":$code,"name":"2.0","file":"$file","size":$size,"sha256":"$sum","notes":"Rides by month","later":1}""".toByteArray(); files["Ledger-2.0.apk"] = apk }
    private fun updates(installed: Int = 4) = Updates(dir, installed, scope, "http://127.0.0.1:${server.localPort}/", { time }) { got += it }
    private fun Updates.wait(f: (UpdateState) -> Boolean): UpdateState { val end = System.currentTimeMillis() + 10_000; while (!f(state.value)) { assertTrue("waited, ${state.value}", System.currentTimeMillis() < end); Thread.sleep(5) }; Thread.sleep(20); return state.value }

    @Test fun aNewerVersionIsDownloadedAndHandedOver() {
        put(5); val u = updates(); u.check(); assertEquals("2.0", u.wait { it.at > 0 }.next!!.name)
        u.update(); u.wait { it.step == Step.INSTALLING && got.size == 1 }; assertArrayEquals(apk, got[0].readBytes())
        // said no the first time: the file is already here
        u.failed("The update was not installed."); u.update(); u.wait { got.size == 2 }; assertEquals(1, asked.count { it.endsWith(".apk") })
    }
    @Test fun nothingWhenItIsTheNewest() { put(4); val u = updates(); u.check(true); assertNull(u.wait { it.at > 0 }.next); u.update(); assertTrue(got.isEmpty()) }
    @Test fun aDamagedOrLongerFileIsNeverInstalled() {
        put(5, sum = sha(ByteArray(3))); val u = updates(); u.check(); u.wait { it.at > 0 }; u.update(); assertTrue(u.wait { it.error != null }.error!!.contains("damaged"))
        put(5, size = 100); val v = updates(); v.check(); v.wait { it.at > 0 }; v.update(); v.wait { it.error != null }; assertTrue(got.isEmpty())
    }
    @Test fun aFileOutsideTheFolderIsRefused() { put(5, file = "../../x.apk"); val u = updates(); u.check(true); assertNotNull(u.wait { it.error != null }.error); assertNull(u.state.value.next) }
    @Test fun quietWhenOfflineAndNotAskedTooOften() {
        val u = updates(); u.check(); assertNull(u.wait { it.step == Step.IDLE && asked.size == 1 }.error)
        put(5); u.check(); u.wait { it.next != null }; u.check(); Thread.sleep(50); assertEquals(2, asked.size); time += 7 * 3_600_000L; u.check(); u.wait { it.at == time }; assertEquals(3, asked.size)
    }
    @Test fun androidIsGivenTheFile() {
        val c = ApplicationProvider.getApplicationContext<FakeApp>(); val f = File(dir, "a.apk").apply { writeBytes(apk) }; Installer.install(c, f)
        val pi = c.packageManager.packageInstaller; assertEquals(1, pi.mySessions.size); assertEquals(c.packageName, pi.mySessions[0].appPackageName)
    }
    @Test fun androidsQuestionIsShownAndItsAnswerTold() {
        val c = ApplicationProvider.getApplicationContext<FakeApp>()
        InstallReceiver().onReceive(c, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("ask")))
        assertEquals("ask", shadowOf(c).nextStartedActivity.action)
        InstallReceiver().onReceive(c, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)); assertEquals("The update was not installed.", c.updates.state.value.error)
    }
    @Test fun theButtonAsksForPermissionFirst() {
        put(5); val u = updates(); u.check(); u.wait { it.at > 0 }; val c = ApplicationProvider.getApplicationContext<FakeApp>(); val pm = shadowOf(c.packageManager)
        rule.setContent { LedgerTheme { androidx.compose.foundation.layout.Column { UpdateNotice(u); UpdatePanel(u) } } }; rule.waitForIdle(); System.getenv("LEDGER_SHOTS")?.let { rule.onRoot().captureRoboImage("$it/update.png") }
        rule.onNodeWithText("Ledger 2.0 is ready").assertExists()
        pm.setCanRequestPackageInstalls(false); rule.onAllNodesWithText("Update").onFirst().performClick(); rule.waitForIdle(); assertTrue(got.isEmpty()); assertEquals("android.settings.MANAGE_UNKNOWN_APP_SOURCES", shadowOf(rule.activity).nextStartedActivity.action)
        pm.setCanRequestPackageInstalls(true); rule.onAllNodesWithText("Update").onFirst().performClick(); u.wait { got.size == 1 }
    }
}
