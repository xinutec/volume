package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Jieli's RCSP envelope, against what the SDK's `packSendBasePacket` assembles. No
 * device has answered RCSP yet, so these pin the SDK's frame.
 */
class RcspTest {
    private fun bytes(s: String) = Hex.parse(s)

    private fun hex(b: ByteArray) = Hex.format(b).replace(" ", "")

    /**
     * A `GET_TARGET_INFO` read is nine bytes: `paramLen + 8`, the param being the sequence
     * number. `c0` is command (`80`) plus response wanted (`40`).
     */
    @Test
    fun `a read frame is the SDK's shape`() {
        assertEquals(
            "fedcbac0030001" + "07" + "ef",
            hex(Rcsp.command(RcspCommand.GET_TARGET_INFO, sn = 7)),
        )
    }

    /** The length counts the sequence number, which is in the param block. */
    @Test
    fun `the length counts the sequence number and the params`() {
        val f = Rcsp.command(RcspCommand.GET_SYS_INFO, sn = 1, params = byteArrayOf(1, 2, 3))
        assertEquals(4, (f[5].toInt() shl 8) or f[6].toInt())
        assertEquals(4 + Rcsp.OVERHEAD, f.size)
    }

    /** Two bytes, high first (`CHexConver.int2byte2`). */
    @Test
    fun `the length is big-endian`() {
        val f = Rcsp.command(RcspCommand.GET_SYS_INFO, sn = 0, params = ByteArray(300))
        assertEquals(0x01, f[5].toInt() and 0xff)
        assertEquals(0x2d, f[6].toInt() and 0xff)
    }

    /** Without a response wanted, the `40` bit is clear. */
    @Test
    fun `a frame that wants no answer clears one bit`() {
        val f = Rcsp.command(RcspCommand.GET_SYS_INFO, sn = 0, wantResponse = false)
        assertEquals(0x80, f[3].toInt() and 0xff)
    }

    /** The head is `fe dc ba`, what the signed smali constants decode to. */
    @Test
    fun `a frame that is not RCSP has no opcode`() {
        assertEquals(RcspCommand.GET_SYS_INFO, Rcsp.opcode(Rcsp.command(0x07, 0)))
        assertNull(Rcsp.opcode(bytes("aa21013300")))
        assertNull(Rcsp.opcode(bytes("fedc")))
    }

    /**
     * A truncated destructive frame is still refused (it once fell through to the Bose rules
     * and was described as "Bose block fe").
     */
    @Test
    fun `a truncated destructive frame is still refused`() {
        val short = Rcsp.command(RcspCommand.FORMAT_DEVICE, 0).copyOf(7)
        assertEquals(RcspCommand.FORMAT_DEVICE, Rcsp.opcode(short))
        assertNotNull(Hazards.check(Channels.SPP, short, SonyTable.TABLE_1, null))
    }

    // ---- the deny-list, written before anything was sent ----------------------

    /**
     * The destructive opcodes are refused, by name. Keyed on the payload's head bytes, since
     * the device it protects is detected as `UNKNOWN / NONE`.
     */
    @Test
    fun `the destructive RCSP opcodes are refused`() {
        for (op in listOf(0x22, 0xe7, 0x1a, 0x1f, 0x23, 0x06)) {
            val r = Hazards.check(Channels.SPP, Rcsp.command(op, 0), SonyTable.TABLE_1, null)
            assertNotNull("opcode %02x was admitted".format(op), r)
        }
        for (op in 0xe1..0xe8) {
            val r = Hazards.check(Channels.SPP, Rcsp.command(op, 0), SonyTable.TABLE_1, null)
            assertNotNull("OTA opcode %02x was admitted".format(op), r)
        }
    }

    /** The reads are not refused. */
    @Test
    fun `the RCSP reads are admitted`() {
        for (op in listOf(0x02, 0x03, 0x07, 0xd9)) {
            val r = Hazards.check(Channels.SPP, Rcsp.command(op, 0), SonyTable.TABLE_1, null)
            assertNull("opcode %02x was refused".format(op), r)
        }
    }

    /** The refusal names the command and the consequence. */
    @Test
    fun `a refusal says what it refused and why`() {
        val r = Hazards.check(Channels.SPP, Rcsp.command(0x22, 0), SonyTable.TABLE_1, null)!!
        assertEquals("RCSP 22", r.what)
        assertEquals(true, r.why.contains("FORMAT_DEVICE"))
    }
}
