package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A read ends when its answer is in. A device that keeps talking, or stays quiet after
 * answering, must not hold the window open: that was 400 to 500 ms on every read.
 */
class EarlyStopTest {
    /** Answers in pieces, and records how many it took before the driver was satisfied. */
    private class Pieces(
        private vararg val pieces: String,
    ) : Transport {
        var taken = 0

        override fun exchange(
            packet: OutFrame,
            acksFor: (ByteArray) -> List<OutFrame>,
            done: (ByteArray) -> Boolean,
        ): ByteArray {
            var got = ByteArray(0)
            for (p in pieces) {
                got += Hex.parse(p.replace(" ", ""))
                taken++
                val _ = acksFor(got)
                if (done(got)) break
            }
            return got
        }

        override fun send(packet: OutFrame) = Unit

        override fun receive() = ByteArray(0)
    }

    @Test
    fun `a JBL read stops at its answer, behind an unsolicited battery frame`() {
        val battery = "aa 25 0d 01 00 00 5a 5a ff ff ff ff ff ff ff ff"
        val t = Pieces(battery, "aa a5 03 02 01 01", battery)
        assertEquals(true, Drivers.JblBes.readVolumeLimit(t))
        assertEquals(2, t.taken)
    }

    @Test
    fun `a Sony read waits past the ack and stops at its answer`() {
        fun frame(vararg payload: Int) =
            Hex.format(
                SonyFrame
                    .encode(
                        SonyFrame.TYPE_DATA_MDR,
                        0,
                        ByteArray(payload.size) { payload[it].toByte() },
                    ).bytes,
            )
        val ack = Hex.format(SonyFrame.encode(SonyFrame.TYPE_ACK, 1, ByteArray(0)).bytes)
        // f7 03 answers another setting with the same command byte: not this read's answer.
        val t = Pieces(ack, frame(0xf7, 0x03, 0x00, 0x01), frame(0xf7, 0x04, 0x01, 0x10, 0x00), ack)
        assertTrue(Drivers.SonyXm4().readAutoOff(t) != null)
        assertEquals(3, t.taken)
    }
}
