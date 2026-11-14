package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.xinutec.volume.protocol.Channels.Protocol

/**
 * Half of these assert that something is allowed: a guard that refuses everything
 * passes every "it refuses X" test. The reads below are ones this app sends constantly.
 */
class HazardsTest {
    private fun bytes(hex: String) =
        hex
            .replace(" ", "")
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

    /**
     * A malformed length byte: the device parses by it, so a mistyped frame is read as a
     * different frame.
     */
    @Test
    fun `a BES frame whose length byte disagrees with its payload is refused`() {
        // Says 1 payload byte, carries 2.
        val r = Hazards.check(null, bytes("aa a1 01 01 02"), SonyTable.TABLE_1, null)
        assertNotNull("a wrong length byte must not reach the wire", r)
        assertEquals(true, r!!.why.contains("length"))
        // Says 4, carries 1.
        assertNotNull(Hazards.check(null, bytes("aa 9b 04 01"), SonyTable.TABLE_1, null))
    }

    /**
     * The frames this app sends must pass. Taken from the builders, not typed here: a typed
     * fixture is what the guard catches.
     */
    @Test
    fun `every getter this repo builds satisfies the BES length invariant`() {
        val getters =
            listOf(
                "JblAutoOff" to JblAutoOff.get(),
                "JblEq" to JblEq.get(),
                "JblSafeSound" to JblSafeSound.get(),
                "JblSpatial" to JblSpatial.get(),
                "JblVoiceAware" to JblVoiceAware.get(),
                "JblSmartTalk" to JblSmartTalk.get(),
                "JblLowVolumeEq" to JblLowVolumeEq.get(),
                "JblBattery" to JblBattery.get(),
                "JblPsap" to JblPsap.get(),
                "JblGestures" to JblGestures.get(),
            )
        for ((name, frame) in getters) {
            assertNull(
                "$name must not be refused",
                Hazards.check(null, frame.bytes, SonyTable.TABLE_1, null),
            )
        }
    }

    /** `aa a2` is a known exception: its length byte is one short (`docs/protocols.md`). */
    @Test
    fun `the aa a2 curve is exempt from the length invariant`() {
        assertNull(Hazards.check(null, bytes("aa a2 02 01 01"), SonyTable.TABLE_1, null))
        // The reply shape, one byte longer than its length byte says.
        assertNull(Hazards.check(null, bytes("aa a2 03 02 01 01 00"), SonyTable.TABLE_1, null))
    }

    @Test
    fun `a frame that is not BES at all is left alone`() {
        // Bose BMAP over SPP has no `aa` header; the BES rule must not apply to it, nor to
        // arbitrary GATT probing.
        assertNull(Hazards.check(Channels.SPP, bytes("01 06 01 00"), SonyTable.TABLE_1, null))
        assertNull(Hazards.check(null, bytes("01 02 03"), SonyTable.TABLE_1, null))
    }

    @Test
    fun `the BES factory reset is refused`() {
        val r = Hazards.check(null, bytes("aa 95 00"), SonyTable.TABLE_1, null)
        assertNotNull("aa 95 must never go out by accident", r)
        assertEquals(true, r!!.why.contains("wipes"))
    }

    @Test
    fun `Bose CLEAR_DEVICE_LIST is refused`() {
        assertNotNull(Hazards.check(Channels.SPP, bytes("04 07 02 00"), SonyTable.TABLE_1, null))
        // Whatever the operator: `04 01 05` meant "a Start transaction, ask with 05", and
        // 04 07 answered 05.
        assertNotNull(Hazards.check(Channels.SPP, bytes("04 07 05 00"), SonyTable.TABLE_1, null))
        assertNotNull(Hazards.check(Channels.SPP, bytes("04 07 01 00"), SonyTable.TABLE_1, null))
    }

    /**
     * REMOVE_DEVICE unpairs one device, but the address most at hand is the phone's own
     * (`04 04` returns it, `04 05` takes it).
     */
    @Test
    fun `Bose REMOVE_DEVICE is refused, and its harmless neighbours are not`() {
        assertNotNull(
            Hazards.check(
                Channels.SPP,
                bytes("04 03 02 06 aa bb cc dd ee ff"),
                SonyTable.TABLE_1,
                null,
            ),
        )
        // The reads around it stay usable.
        assertNull(Hazards.check(Channels.SPP, bytes("04 04 01 00"), SonyTable.TABLE_1, null))
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("04 05 01 06 aa bb cc dd ee ff"),
                SonyTable.TABLE_1,
                null,
            ),
        )
        // Nothing outside block 04 is affected.
        assertNull(Hazards.check(Channels.SPP, bytes("01 03 02 01 21"), SonyTable.TABLE_1, null))
    }

    /** The hazard is the parameter, not the command `38`. */
    @Test
    fun `Sony unpair is refused, and the same command with another action is not`() {
        assertNotNull(Hazards.check(Channels.SONY, bytes("38 01 02"), SonyTable.TABLE_2, null))
        assertNull(Hazards.check(Channels.SONY, bytes("38 01 01"), SonyTable.TABLE_2, null))
        assertNull(Hazards.check(Channels.SONY, bytes("38 01 00"), SonyTable.TABLE_2, null))
    }

    /** `38` is PERI_SET_PARAM only on table 2. */
    @Test
    fun `the Sony unpair check does not fire on table one`() {
        assertNull(Hazards.check(Channels.SONY, bytes("38 01 02"), SonyTable.TABLE_1, null))
    }

    /** All three volume actions, including `0x56` VOLUME_CONTROL. */
    @Test
    fun `every gesture action that changes the volume is refused`() {
        val volume = GestureAction.entries.filter { it.volume }
        assertEquals(3, volume.size)
        for (a in volume) {
            val frame = JblGestures.set(Gesture.LEFT_TAP, a)
            assertNotNull(
                "${a.label} binds a volume change",
                Hazards.check(null, frame.bytes, SonyTable.TABLE_1, null),
            )
        }
    }

    @Test
    fun `a gesture action that does not touch the volume is allowed`() {
        for (a in GestureAction.entries.filterNot { it.volume }) {
            val frame = JblGestures.set(Gesture.LEFT_TAP, a)
            assertNull(
                "${a.label} is ordinary",
                Hazards.check(null, frame.bytes, SonyTable.TABLE_1, null),
            )
        }
    }

    /** The reads this app makes on every settings load stay allowed. */
    @Test
    fun `ordinary traffic is not refused`() {
        assertNull(Hazards.check(Channels.SONY, SonyEq.get().bytes, SonyTable.TABLE_1, null))
        assertNull(
            Hazards.check(
                Channels.SONY,
                SonyEq.setLevels(listOf(0, 0, 0, 0, 0, 0)).bytes,
                SonyTable.TABLE_1,
                null,
            ),
        )
        assertNull(Hazards.check(Channels.SONY, SonyBattery.get().bytes, SonyTable.TABLE_1, null))
        assertNull(
            Hazards.check(
                Channels.SONY,
                SonyVoiceGuidance.set(true).bytes,
                SonyTable.TABLE_2,
                null,
            ),
        )
        assertNull(Hazards.check(Channels.SPP, BoseEq.get().bytes, SonyTable.TABLE_1, null))
        assertNull(Hazards.check(null, JblGestures.get().bytes, SonyTable.TABLE_1, null))
        assertNull(Hazards.check(null, JblPowerOff.off().bytes, SonyTable.TABLE_1, null))
    }

    /**
     * `aa 97` (power off) and `aa 95` (factory reset) are two apart; the guard refuses one
     * and not the other.
     */
    @Test
    fun `power off is allowed and the factory reset beside it is not`() {
        assertNull(Hazards.check(null, bytes("aa 97 00"), SonyTable.TABLE_1, null))
        assertNotNull(Hazards.check(null, bytes("aa 95 00"), SonyTable.TABLE_1, null))
    }

    @Test
    fun `an empty payload is not a hazard`() {
        assertNull(Hazards.check(Channels.SONY, ByteArray(0), SonyTable.TABLE_1, null))
    }

    /** A frame too short to carry the dangerous parameter is not refused on the command byte. */
    @Test
    fun `a truncated frame is judged on what it actually contains`() {
        assertNull(Hazards.check(Channels.SONY, bytes("38"), SonyTable.TABLE_2, null))
        assertNull(Hazards.check(Channels.SONY, bytes("38 01"), SonyTable.TABLE_2, null))
    }

    /**
     * The BMAP length rule, for `01 04 02 14`: a value typed into the length byte. The
     * device answers `04 01 01` bad-argument, which looks like a protocol fact.
     */
    @Test
    fun `a Bose frame whose length byte disagrees with its payload is refused`() {
        val r =
            Hazards.check(
                Channels.SPP,
                bytes("01 04 02 14"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            )
        assertNotNull(r)
        assertEquals(
            "Bose frame with a wrong length byte (says 20, carries 0)",
            r!!.what,
        )
    }

    /**
     * `06 01 00` was sent seven times, meant as `06 01 01 00`. Three bytes have no length
     * byte; the device re-framed the stream into commands nobody typed.
     */
    @Test
    fun `a Bose frame with no length byte at all is refused`() {
        assertNotNull(
            Hazards.check(
                Channels.SPP,
                bytes("06 01 00"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
    }

    /**
     * The JLab uses the same SPP UUID as the Bose models, and its ANC read
     * `c0 ff 00 44 ...` looks like BMAP declaring 68 bytes. The rule fires only on positive
     * evidence that the device is Bose.
     */
    @Test
    fun `the JLab's own read is not refused on the shared SPP uuid`() {
        val jlab = bytes("c0 ff 00 44 00 00 01 00 04")
        assertNull(Hazards.check(Channels.SPP, jlab, SonyTable.TABLE_1, protocol = Protocol.NONE))
        assertNull(
            "an unidentified device must not be guessed at",
            Hazards.check(Channels.SPP, jlab, SonyTable.TABLE_1, null),
        )
    }

    /** Without that evidence the rule does not fire, so unidentified devices can be probed. */
    @Test
    fun `an unidentified device keeps the old behaviour`() {
        assertNull(Hazards.check(Channels.SPP, bytes("01 04 02 14"), SonyTable.TABLE_1, null))
    }

    /** The reads this app sends on every card open survive the rule. */
    @Test
    fun `ordinary Bose frames are allowed under the length rule`() {
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("01 06 01 00"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("00 01 01 00"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("01 03 02 01 21"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
        assertNull(
            Hazards.check(
                Channels.SPP,
                BoseEq.get().bytes,
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("04 05 01 06 aa bb cc dd ee ff"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
    }

    /** A byte that is not a valid operator means not BMAP: the length byte is not a length. */
    @Test
    fun `a payload whose third byte is no operator is left alone`() {
        assertNull(
            Hazards.check(
                Channels.SPP,
                bytes("01 06 09 14"),
                SonyTable.TABLE_1,
                protocol = Protocol.BOSE,
            ),
        )
    }
}
