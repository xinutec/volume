package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fixtures are the real SDP records from the Pixel 9. */
class RegistryTest {
    private val std =
        setOf(
            "0000110b-0000-1000-8000-00805f9b34fb",
            "0000110e-0000-1000-8000-00805f9b34fb",
            "0000111e-0000-1000-8000-00805f9b34fb",
        )
    private val shared =
        setOf(
            "00000000-deca-fade-deca-deafdecacaff",
            "81c2e72a-0591-443e-a1ff-05f988593351",
            "931c7e8a-540f-4686-b798-e8df0a2ad9f7",
            "f8d1fbe4-7966-4334-8024-ff96c9330e15",
        )
    private val spp = "00001101-0000-1000-8000-00805f9b34fb"

    private val qc45 = std + shared + setOf(spp, Channels.BOSE_MUSIC)
    private val qc35 = std + shared + setOf(spp)
    private val jbl = std + shared + setOf(spp, Channels.FAST_PAIR)
    private val jlab = std + setOf(spp, Channels.FAST_PAIR, Channels.BES_OTA)
    private val sony = std + shared + setOf(Channels.SONY)

    @Test
    fun `each device gets its own driver and route`() {
        assertSame(
            Drivers.BoseQc45,
            Registry.fromAdvertisement("Bose QC Headphones", qc45)!!.driver,
        )
        assertTrue(Registry.fromAdvertisement("WH-1000XM4", sony)!!.driver is Drivers.SonyXm4)
        assertSame(Drivers.JblBes, Registry.fromAdvertisement("JBL TOUR ONE M2", jbl)!!.driver)
        assertSame(
            Drivers.JLabQcy,
            Registry.fromAdvertisement("JLab JBuds Sport ANC 4", jlab)!!.driver,
        )
    }

    /** The JBL is the only one routed over GATT, with no address. */
    @Test
    fun `the jbl routes to gatt and everyone else to rfcomm`() {
        val j = Registry.fromAdvertisement("JBL TOUR ONE M2", jbl)!!
        assertTrue(j.route is Route.Gatt)
        assertEquals(Channels.BES_GATT_SERVICE, (j.route as Route.Gatt).service)

        for (h in listOf(
            Registry.fromAdvertisement("Bose QC Headphones", qc45)!!,
            Registry.fromAdvertisement("WH-1000XM4", sony)!!,
            Registry.fromAdvertisement("JLab JBuds Sport ANC 4", jlab)!!,
        )) {
            assertTrue("${h.model} should be RFCOMM", h.route is Route.Rfcomm)
        }
    }

    /**
     * A speaker does not get a headphone's driver: the Revolve is BMAP on the QC35's
     * channel, and `identifyBose` cannot tell it from a QC45, so the name decides.
     */
    @Test
    fun `the revolve is a speaker with its own driver and no anc`() {
        val r = Registry.fromAdvertisement("Bose Revolve SoundLink", qc35)
        assertNotNull(r)
        assertSame(Drivers.BoseRevolve, r!!.driver)
        assertEquals("Bose SoundLink Revolve", r.model)
        assertFalse(r.driver is AncDriver)
    }

    /**
     * An unrecognised JBL is not driven as a Tour One M2: both use the same Fast Pair UUID,
     * only the name differs, and BES has factory reset at `aa 95`.
     */
    @Test
    fun `an unrecognised jbl model gets no driver rather than this one's`() {
        assertSame(
            Drivers.JblBes,
            Registry.fromAdvertisement("JBL TOUR ONE M2", jbl)!!.driver,
        )
        assertNull(Registry.fromAdvertisement("JBL Bar 2.1", jbl))
    }

    /**
     * The LIVE PRO 2 gets its own driver: same vendor, GATT service and name command as the
     * M2, different ANC.
     */
    @Test
    fun `the live pro 2 is driven as itself`() {
        assertSame(
            Drivers.JblLivePro2,
            Registry.fromAdvertisement("JBL LIVE PRO 2 TWS", jbl)!!.driver,
        )
        assertEquals(
            "JBL LIVE PRO 2",
            Registry.fromAdvertisement("JBL LIVE PRO 2 TWS", jbl)!!.model,
        )
    }

    /**
     * Only the JBuds Sport ANC 4 gets the JLab driver; other JLab models are not driven
     * (the protocol's id space includes a factory reset, and there is no JLab equivalent of
     * [Registry.identifyBose]).
     */
    @Test
    fun `an unrecognised jlab model gets no driver rather than this one's`() {
        assertSame(
            Drivers.JLabQcy,
            Registry.fromAdvertisement("JLab JBuds Sport ANC 4", jlab)!!.driver,
        )
        assertNull(Registry.fromAdvertisement("JLab JBuds Air Sport", jlab))
        assertNull(Registry.fromAdvertisement("JLab Epic Air ANC", jlab))
    }

    /**
     * The QC45 and QC35 share vendor, channel and protocol but need different tables:
     * `01 06` is ANC on one and unsupported on the other.
     */
    @Test
    fun `the two bose models do not share a driver`() {
        val a = Registry.fromAdvertisement("Bose QC Headphones", qc45)!!.driver
        val b = Registry.fromAdvertisement("Bose QC35 II", qc35)!!.driver
        assertTrue(a !== b)
    }

    /** The session opener every Bose read goes behind (`Registry.wakeBose`). */
    private val wake = "00 01 01 00" to "00 01 03 05 31 2e 30 2e 34"

    /**
     * A QC35 renamed by its owner, whose record has only standard and shared UUIDs: the
     * answer is to ask it.
     */
    @Test
    fun `a renamed bose is not guessed at from its advertisement`() {
        assertNull(Registry.fromAdvertisement("LE-the user Headphon", qc35))
    }

    /** The block-`00` read first: without it a QC35 can answer `01 06` with nothing. */
    @Test
    fun `a renamed bose is identified by a read`() {
        // The QC35 answers 01 06 with a Status carrying its ANC value.
        val q35 = Replay(wake, "01 06 01 00" to "01 06 03 02 00 0b")
        assertSame(Drivers.BoseQc35, (Registry.identifyBose(q35) as BoseIdentity.Known).driver)
        q35.assertDrained()

        // The QC45 refuses it: operator 04, function not supported.
        val q45 = Replay(wake, "01 06 01 00" to "01 06 04 01 04")
        assertSame(Drivers.BoseQc45, (Registry.identifyBose(q45) as BoseIdentity.Known).driver)
        q45.assertDrained()
    }

    /** Reads only: this runs against worn headphones. */
    @Test
    fun `identification uses Gets and touches nothing`() {
        val t = Replay(wake, "01 06 01 00" to "01 06 03 02 00 0b")
        Registry.identifyBose(t)
        // Operator 01 is Get.
        assertEquals(listOf("00 01 01 00", "01 06 01 00"), t.sent)
    }

    /** Silence and an unexpected answer are different outcomes ([BoseIdentity]). */
    @Test
    fun `silence is not an answer of the wrong shape`() {
        val quiet = Registry.identifyBose(Replay(wake, "01 06 01 00" to ""))
        assertEquals(BoseIdentity.Silent(0), quiet)

        val odd = Registry.identifyBose(Replay(wake, "01 06 01 00" to "01 06 07 00"))
        assertTrue(odd is BoseIdentity.Unexpected)
    }

    /** A reply too short to carry an operator byte is silence. */
    @Test
    fun `a reply with no operator byte is silence`() {
        val stub = Registry.identifyBose(Replay(wake, "01 06 01 00" to "01 06"))
        assertEquals(BoseIdentity.Silent(2), stub)
    }

    @Test
    fun `a device with no control channel gets no driver`() {
        assertNull(Registry.fromAdvertisement("ACTON II", std))
    }

    @Test
    fun `a GATT device carries the name it advertises over LE`() {
        val m2 = Registry.fromAdvertisement("JBL TOUR ONE M2", setOf(Channels.FAST_PAIR))!!
        assertEquals("JBL TOUR", (m2.route as Route.Gatt).advertises)
        val lp2 = Registry.fromAdvertisement("JBL LIVE PRO 2 TWS", setOf(Channels.FAST_PAIR))!!
        assertEquals("JBL LIVE PRO 2", (lp2.route as Route.Gatt).advertises)
    }

    @Test
    fun `one rule decides what the app and the tile drive`() {
        val headphones = 0x0418
        val loudspeaker = 0x0414
        val laptop = 0x010c
        // Known from its record, whatever its class.
        assertTrue(Registry.drivable("Bose Revolve SoundLink", qc35, loudspeaker))
        // Unknown headphones on SPP: asked what they are.
        assertTrue(Registry.drivable("the user Headphones", qc35, headphones))
        assertFalse(Registry.drivable("Some Laptop", qc35, laptop))
        assertFalse(Registry.drivable("the user Headphones", std + shared, headphones))
    }
}
