package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Auto Play & Pause, balance and PSAP. */
class JblMoreTest {
    // ---- auto play & pause -------------------------------------------------

    /**
     * 23:38, written off and back on, each confirmed by reading field `38`. The setter is
     * `35` and the status `38`; they do not mirror as `31`-`33` do.
     */
    @Test
    fun `auto play is set on 35 and read on 38`() {
        assertEquals("aa350100", hex(JblAutoPlay.set(on = false).bytes))
        assertEquals("aa350101", hex(JblAutoPlay.set(on = true).bytes))
        assertEquals("aa210138", hex(JblAutoPlay.get().bytes))
        assertEquals(true, JblAutoPlay.state(bytes("aa22023801")))
        assertEquals(false, JblAutoPlay.state(bytes("aa22023800")))
    }

    /** The ack `aa 00 02 35 <on>` is not the state. */
    @Test
    fun `the ack is not the state`() {
        assertNull(JblAutoPlay.state(bytes("aa00023501")))
        // Another status field is not this one.
        assertNull(JblAutoPlay.state(bytes("aa22023301")))
    }

    // ---- left / right balance ----------------------------------------------

    /** 23:39: switched on at centre and off again, both read back. */
    @Test
    fun `balance is read and written as key-value pairs`() {
        assertEquals(Balance(on = false, level = 100), JblBalance.state(bytes("aaa8050201000264")))
        assertEquals(Balance(on = true, level = 100), JblBalance.state(bytes("aaa8050201010264")))
        assertEquals("aaa8050001010264", hex(JblBalance.set(Balance(on = true, level = 100)).bytes))
        assertEquals("aaa80101", hex(JblBalance.get().bytes))
    }

    /** Index 4 is a key, not the switch; reading it as the switch reports off as on. */
    @Test
    fun `the key bytes are checked, so a positional read cannot pass`() {
        assertEquals(false, JblBalance.state(bytes("aaa8050201000264"))!!.on)
        // Keys in the wrong places: not this command's frame.
        assertNull(JblBalance.state(bytes("aaa8050203000264")))
        assertNull(JblBalance.state(bytes("aaa8050201000364")))
        // A set is not a status.
        assertNull(JblBalance.state(bytes("aaa8050001000264")))
        assertNull(JblBalance.state(bytes("aaa0050201000264")))
    }

    // ---- personal sound amplification --------------------------------------

    /**
     * The frame decodes to what the app shows (Disabled): `PSAPCmd`'s branch for this shape
     * reads the switch from index 5; index 4 is the key `01`.
     */
    @Test
    fun `psap reads off, which is what the vendor app shows`() {
        assertEquals(false, JblPsap.state(bytes("aaa00702010002640300")))
        assertEquals(true, JblPsap.state(bytes("aaa00702010102640300")))
        assertEquals("aaa00101", hex(JblPsap.get().bytes))
    }

    /** No writer, by design; see [JblPsap]. */
    @Test
    fun `another command is not read as psap`() {
        assertNull(JblPsap.state(bytes("aaa80702010002640300")))
        assertNull(JblPsap.state(bytes("aaa00700010002640300")))
        assertNull(JblPsap.state(bytes("aaa007020100")))
    }

    private fun bytes(s: String) = Hex.parse(s)

    private fun hex(b: ByteArray) = Hex.format(b).replace(" ", "")
}
