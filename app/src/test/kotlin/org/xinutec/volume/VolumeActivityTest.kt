package org.xinutec.volume

import android.content.Context
import android.view.KeyEvent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The app itself, started, turned and closed, with a Mac that is a small server on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VolumeActivityTest {
    private val asked = CountDownLatch(1)
    private val moved = CountDownLatch(1)
    private val web =
        Web { method, path ->
            when {
                path == "/api/pair" && method == "POST" -> moved.countDown()
                path == "/api/devices" -> asked.countDown()
            }
            when (path) {
                "/api/pair" -> 200 to PAIR
                "/api/input" -> 200 to """{"current":null,"devices":[],"pinned":null}"""
                "/api/picades" -> 200 to """{"cabinets":[]}"""
                else -> 200 to """{"devices":[]}"""
            }
        }

    /** Never the default address: that is a real Mac, with real speakers. */
    @Before
    fun aim() {
        web.start()
        ApplicationProvider
            .getApplicationContext<Context>()
            .getSharedPreferences("thoth", Context.MODE_PRIVATE)
            .edit()
            .putString("host", "127.0.0.1:${web.port}")
            .commit()
    }

    @After
    fun stop() = web.stop()

    @Test
    fun `it starts, survives being turned, and closes`() {
        ActivityScenario.launch(VolumeActivity::class.java).use { app ->
            app.recreate()
            app.moveToState(Lifecycle.State.CREATED)
            app.moveToState(Lifecycle.State.RESUMED)
        }
    }

    @Test
    fun `with no headphones playing the volume keys are the Mac's, once it answers`() {
        ActivityScenario.launch(VolumeActivity::class.java).use { app ->
            assertTrue("the Mac was asked", asked.await(3, TimeUnit.SECONDS))
            var taken = false
            val end = System.nanoTime() + 3_000_000_000
            while (!taken && System.nanoTime() < end) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                app.onActivity { a ->
                    val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)
                    taken = a.onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN, down)
                }
                Thread.sleep(20)
            }
            assertTrue("the key was taken", taken)
            assertTrue("and moved the Mac", moved.await(1, TimeUnit.SECONDS))
            app.onActivity { a ->
                val other = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)
                assertFalse(a.onKeyDown(KeyEvent.KEYCODE_A, other))
            }
        }
    }
}
