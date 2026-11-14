package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepTest {
    @Test
    fun `range parses a span and a single byte`() {
        assertEquals(0..0x12, Sweep.range("00-12"))
        assertEquals(4..4, Sweep.range("04"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an inverted range is refused`() {
        Sweep.range("12-00")
    }

    @Test
    fun `bose sweeps the block-by-function grid`() {
        val p = Sweep.bose(0..1, 0..2)
        assertEquals(6, p.size)
        assertEquals("00 00 01 00", Hex.format(p.first().bytes))
        assertEquals("01 02 01 00", Hex.format(p.last().bytes))
    }

    /**
     * Every packet a Bose sweep emits is operator 0x01 (Get) with a zero-length body. If this
     * fails, the sweep can write to the headphones.
     */
    @Test
    fun `every bose sweep packet is a zero-length GET`() {
        for (p in Sweep.bose(0..0x12, 0..0x0f)) {
            assertEquals(4, p.bytes.size)
            assertEquals(
                "operator must be Get in ${Hex.format(p.bytes)}",
                0x01.toByte(),
                p.bytes[2],
            )
            assertEquals("length must be zero in ${Hex.format(p.bytes)}", 0x00.toByte(), p.bytes[3])
        }
    }

    /**
     * Fast Pair has no operator, so a zero length is the whole shape: asserted for
     * predictability, not safety (see [Sweep.fastPair]).
     */
    @Test
    fun `every fast pair sweep packet has a zero length`() {
        for (p in Sweep.fastPair(0..0x0f, 0..0x0f)) {
            assertEquals(4, p.bytes.size)
            assertEquals(
                "length hi must be zero in ${Hex.format(p.bytes)}",
                0x00.toByte(),
                p.bytes[2],
            )
            assertEquals(
                "length lo must be zero in ${Hex.format(p.bytes)}",
                0x00.toByte(),
                p.bytes[3],
            )
        }
    }

    /** Messages seen on the wire can be reproduced by the sweep. */
    @Test
    fun `the sweep reproduces messages seen on the wire`() {
        val bose = Sweep.bose(0..0, 1..1)
        assertTrue("00 01 01 00" in bose.map { Hex.format(it.bytes) })
        val fastPair = Sweep.fastPair(4..7, 0x10..0x11)
        assertTrue("07 10 00 00" in fastPair.map { Hex.format(it.bytes) })
        assertTrue("04 11 00 00" in fastPair.map { Hex.format(it.bytes) })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a protocol with no sweep is refused rather than defaulted`() {
        Sweep.packets(Channels.Protocol.SONY_FRAMED, 0..1, 0..1)
    }
}
