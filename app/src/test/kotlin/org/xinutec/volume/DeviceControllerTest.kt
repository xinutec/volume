package org.xinutec.volume

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.ParcelUuid
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.xinutec.volume.protocol.AncDriver
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.Channels
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Headphones
import org.xinutec.volume.protocol.OutFrame
import org.xinutec.volume.protocol.Route
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.Transport
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private const val WAS_REFUSED = "Asked for ANC, but it reports Off"

/** The controller on its real thread, with one connected pair whose driver is a stand-in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceControllerTest {
    private val address = "80:99:E7:F9:D0:61"
    private val screens = CopyOnWriteArrayList<Screen>()

    /** Holds a mode like a device does, takes its time, and can refuse. */
    private class Pair : AncDriver {
        @Volatile var mode = AncMode.OFF

        @Volatile var refuses = false

        @Volatile var gone = false
        override val modes = setOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT)

        @Volatile var reads = 0

        override fun read(t: Transport): AncMode {
            reads++
            if (gone) throw java.io.IOException("the link died")
            return mode
        }

        override fun write(t: Transport, mode: AncMode) {
            Thread.sleep(30)
            if (gone) throw java.io.IOException("the link died")
            if (!refuses) this.mode = mode
        }
    }

    private object Silence : Link {
        override fun exchange(
            packet: OutFrame,
            acksFor: (ByteArray) -> List<OutFrame>,
            done: (ByteArray) -> Boolean,
        ) = ByteArray(0)

        override fun send(packet: OutFrame) = Unit

        override fun receive() = ByteArray(0)

        override fun close() = Unit
    }

    private val pair = Pair()
    private lateinit var control: DeviceController

    /** Has the radio report the pair. The stand-in adapter forgets once it has been asked. */
    private lateinit var onAir: () -> Unit

    @Before
    fun connect() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // The app asks the BluetoothManager; the stand-in has only this one.
        @Suppress("DEPRECATION")
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val device = adapter.getRemoteDevice(address)
        shadowOf(device).setName("WH-1000XM4")
        shadowOf(device).setUuids(arrayOf(ParcelUuid(UUID.fromString(Channels.SONY))))
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(setOf(device))
        onAir = {
            val a2dp = Shadow.newInstanceOf(BluetoothA2dp::class.java)
            shadowOf(a2dp).addDevice(device, BluetoothProfile.STATE_CONNECTED)
            shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, a2dp)
        }
        onAir()
        shadowOf(
            context as android.app.Application,
        ).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT)
        connected()
        control = DeviceController(context, adapter) { screens += it }
        control.refresh()
        // Listing queues what it asks of each device behind itself.
        settle()
        settle()
        screens.clear()
    }

    /** A link to the pair, as a connect would leave it. */
    private fun connected() {
        Sessions.remember(
            address,
            Session(
                Headphones(Channels.Vendor.SONY, "XM4", Route.Rfcomm(Channels.SONY), pair),
                Silence,
            ),
        )
    }

    @After
    fun disconnect() {
        Sessions.drop(address)
        control.closeAll()
    }

    /** Waits for everything queued so far. */
    private fun settle() = Sessions.work.submit {}.get(5, TimeUnit.SECONDS)

    private val cards: List<DeviceCard> get() = screens.map { it.cards.single() }

    @Test
    fun `from the first of two quick taps to the last answer, the card stays busy`() {
        control.setMode(address, AncMode.ANC)
        control.setMode(address, AncMode.AMBIENT)
        settle()
        val busy = cards.map { it.busy != null }.dropWhile { !it }
        assertEquals("busy, then idle once: $busy", busy.sortedDescending(), busy)
        assertEquals(AncMode.AMBIENT, (cards.last().state as DeviceState.Ready).mode)
        assertEquals(null, cards.last().busy)
    }

    @Test
    fun `the same refusal twice is said twice`() {
        pair.refuses = true
        repeat(2) {
            control.setMode(address, AncMode.ANC)
            settle()
        }
        val said = mutableListOf<String?>()
        for (n in cards.map { it.note }) if (said.lastOrNull() != n) said += n
        assertEquals(listOf(null, WAS_REFUSED, null, WAS_REFUSED), listOf(null) + said)
        assertEquals(null, cards.last().busy)
    }

    @Test
    fun `a link that dies says so and does not stay busy`() {
        pair.gone = true
        control.setMode(address, AncMode.ANC)
        settle()
        assertEquals(DeviceState.Unavailable("Lost the connection"), cards.last().state)
        assertEquals(null, cards.last().busy)
        assertEquals(null, Sessions.existing(address))
    }

    @Test
    fun `settings are read again after the pair was away, and not otherwise`() {
        // How often it went into reading; it stays busy for more than one screen.
        val readings = {
            val busy = cards.map { it.busy == "Reading its settings" }
            busy.zipWithNext().count { (before, now) -> now && !before }
        }
        onAir()
        control.onLinkChanged(address, dropSession = false)
        settle()
        settle()
        assertEquals(0, readings())
        // The link dropped and came back: another session.
        Sessions.drop(address)
        connected()
        onAir()
        control.onLinkChanged(address, dropSession = false)
        settle()
        settle()
        assertEquals(1, readings())
    }

    @Test
    fun `a broadcast does not ask again what is already known`() {
        val before = pair.reads
        onAir()
        control.onLinkChanged("00:00:00:00:00:00")
        settle()
        settle()
        assertEquals(1, screens.last().cards.size)
        assertEquals(before, pair.reads)
        onAir()
        control.refresh()
        settle()
        settle()
        assertTrue(pair.reads > before)
    }
}
