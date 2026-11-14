package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class OneButtonTest {
    private val bose = "E4:58:BC:3E:9D:AA"
    private val sony = "80:99:E7:F9:D0:61"

    /**
     * With two pairs connected, the one playing audio is chosen: acting on the first in the
     * list would change the pair not in your ears, and the tile would report success.
     */
    @Test
    fun `the pair the audio is going to wins`() {
        assertEquals(sony, OneButton.target(listOf(bose, sony), active = sony))
        assertEquals(bose, OneButton.target(listOf(bose, sony), active = bose))
    }

    @Test
    fun `with one connected pair it needs no help`() {
        assertEquals(bose, OneButton.target(listOf(bose), active = null))
    }

    /** Ambiguous and unrouted: refuse rather than guess. */
    @Test
    fun `two connected and no audio route has no answer`() {
        assertNull(OneButton.target(listOf(bose, sony), active = null))
    }

    @Test
    fun `nothing connected has no answer`() {
        assertNull(OneButton.target(emptyList(), active = null))
        assertNull(OneButton.target(emptyList(), active = sony))
    }

    /** An active device that is not drivable does not decide the target. */
    @Test
    fun `an active device outside the list is ignored`() {
        assertEquals(bose, OneButton.target(listOf(bose), active = "AA:BB:CC:DD:EE:FF"))
        assertNull(OneButton.target(listOf(bose, sony), active = "AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun `the cycle follows the order the driver declares, and wraps`() {
        val modes = listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT)
        assertEquals(AncMode.ANC, OneButton.next(modes, AncMode.OFF))
        assertEquals(AncMode.AMBIENT, OneButton.next(modes, AncMode.ANC))
        assertEquals(AncMode.OFF, OneButton.next(modes, AncMode.AMBIENT))
    }

    /** A tap never resolves to the current mode: a no-op looks like a broken write. */
    @Test
    fun `the next mode is never the current one`() {
        for (modes in listOf(
            listOf(AncMode.ANC, AncMode.AMBIENT),
            listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT),
            listOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT, AncMode.TALK_THRU),
        )) {
            for (current in modes) {
                assert(OneButton.next(modes, current) != current) {
                    "$modes at $current cycled to itself"
                }
            }
        }
    }

    /** A device with one mode cannot cycle. */
    @Test
    fun `a single-mode device is the one case that cannot change`() {
        assertEquals(AncMode.ANC, OneButton.next(listOf(AncMode.ANC), AncMode.ANC))
    }

    /** No reported mode: the cycle starts at the first. */
    @Test
    fun `an unreadable device starts at the first mode`() {
        val modes = listOf(AncMode.ANC, AncMode.AMBIENT)
        assertEquals(AncMode.ANC, OneButton.next(modes, current = null))
    }

    /** A mode the device does not offer is no anchor either. */
    @Test
    fun `a current mode outside the list starts the cycle`() {
        assertEquals(
            AncMode.ANC,
            OneButton.next(listOf(AncMode.ANC, AncMode.AMBIENT), AncMode.TALK_THRU),
        )
    }

    @Test
    fun `no modes is a programming error, not a silent default`() {
        assertThrows(IllegalArgumentException::class.java) {
            OneButton.next(emptyList(), AncMode.ANC)
        }
    }
}
