package org.xinutec.volume

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xinutec.volume.protocol.PairPatch
import org.xinutec.volume.protocol.ThothReach
import org.xinutec.volume.protocol.ThothScreen
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal const val PAIR =
    """{"active":true,"balance":0,"left":"l","right":"r","stereo":true,"volume":0.5}"""

/** The Mac's card against a real server on this machine, with cabinets that take their time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThothControllerTest {
    private val screens = CopyOnWriteArrayList<ThothScreen>()
    private val written = CountDownLatch(1)

    @Volatile private var cabinets = 200

    @Volatile private var speakers = 200
    private val cabinetsAsked = CountDownLatch(1)
    private val letCabinetsAnswer = CountDownLatch(1)
    private lateinit var web: Web
    private lateinit var control: ThothController

    @Before
    fun start() {
        web =
            Web { method, path ->
                when (path) {
                    "/api/pair" -> {
                        if (method == "POST") written.countDown()
                        speakers to
                            PAIR
                    }

                    "/api/picades" -> {
                        cabinetsAsked.countDown()
                        letCabinetsAnswer.await(5, TimeUnit.SECONDS)
                        cabinets to """{"cabinets":[{"host":"picade0","status":"offline"}]}"""
                    }

                    "/api/input" -> {
                        200 to """{"current":null,"devices":[],"pinned":null}"""
                    }

                    else -> {
                        200 to """{"devices":[]}"""
                    }
                }
            }
        web.start()
        control = ThothController(ApplicationProvider.getApplicationContext()) { screens += it }
        control.setHost("127.0.0.1:${web.port}")
    }

    @After
    fun stop() {
        letCabinetsAnswer.countDown()
        control.close()
        web.stop()
    }

    private fun waitFor(what: String, test: (ThothScreen) -> Boolean) {
        val end = System.nanoTime() + 3_000_000_000
        while (screens.none(test)) {
            assertTrue("$what; last ${screens.lastOrNull()}", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun `the speakers show and take a change while the cabinets are still being asked`() {
        assertTrue(cabinetsAsked.await(3, TimeUnit.SECONDS))
        waitFor("the pair is shown") { it.pair != null }
        control.push(PairPatch(volume = 0.4))
        assertTrue("the change went out", written.await(1, TimeUnit.SECONDS))
        assertTrue("the cabinets have not answered", screens.last().cabinets.isEmpty())
    }

    @Test
    fun `cabinets that fail do not take the speakers off the card`() {
        waitFor("the pair is shown") { it.pair != null }
        cabinets = 500
        letCabinetsAnswer.countDown()
        control.refresh()
        Thread.sleep(300)
        assertEquals(ThothReach.LIVE, screens.last().reach)
        assertTrue(screens.last().pair != null)
    }

    @Test
    fun `one missed poll is not a Mac that is gone, and two are`() {
        waitFor("the pair is shown") { it.pair != null }
        speakers = 500
        control.refresh()
        Thread.sleep(300)
        assertTrue("one miss is forgiven", screens.last().pair != null)
        control.refresh()
        waitFor("two are not") {
            it.reach == ThothReach.LIVE && it.pair == null &&
                it.trouble != null
        }
    }
}
