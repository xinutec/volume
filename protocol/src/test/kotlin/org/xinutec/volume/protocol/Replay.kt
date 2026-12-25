package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals

/**
 * A [Transport] that replays a recorded exchange, so drivers are tested without a phone.
 * Fixtures are real bytes from snoop captures and probe output, not written to match the
 * code. Strict about what is sent: a changed byte fails. Replies are as recorded.
 */
class Replay(
    private vararg val steps: Pair<String, String>,
) : Transport {
    private var at = 0

    /** Everything the driver sent, for asserting on writes with no reply. */
    val sent = mutableListOf<String>()

    /**
     * Checks every Sony-framed fixture (`3e ... 3c`) as it is used, so an invented checksum
     * cannot pass unnoticed (one inline fixture had `9a` where the bytes sum to `99`). JBL
     * and Bose fixtures have no checksum and pass through.
     */
    private fun validate(hex: String) {
        for (frame in Regex("3e(?: [0-9a-f]{2})+? 3c").findAll(hex).map { it.value }) {
            val b = SonyFrame.unescape(Hex.parse(frame.replace(" ", "")))
            if (b.size < 9) continue
            val body = b.copyOfRange(1, b.size - 1)
            val declared =
                ((body[2].toInt() and 0xff) shl 24) or
                    ((body[3].toInt() and 0xff) shl 16) or
                    ((body[4].toInt() and 0xff) shl 8) or
                    (body[5].toInt() and 0xff)
            assertEquals(
                "$frame declares a payload length it does not carry",
                declared,
                body.size - 7,
            )
            val sum = body.dropLast(1).fold(0) { a, x -> a + (x.toInt() and 0xff) } and 0xff
            assertEquals(
                "$frame has a checksum the device could not have sent",
                sum,
                body.last().toInt() and 0xff,
            )
        }
    }

    /**
     * Acks go into [sent] after the packet that drew the reply and before the next, as a
     * real transport sends them (on the wire, mid-window).
     */
    override fun exchange(
        packet: OutFrame,
        acksFor: (ByteArray) -> List<OutFrame>,
        done: (ByteArray) -> Boolean,
    ): ByteArray {
        val reply = replyTo(packet)
        acksFor(reply).forEach(::send)
        return reply
    }

    private fun replyTo(packet: OutFrame): ByteArray {
        val hex = Hex.format(packet.bytes)
        sent += hex
        check(at < steps.size) { "unexpected extra exchange: $hex" }
        val (expected, reply) = steps[at++]
        validate(reply)
        assertEquals("exchange ${at - 1} sent the wrong bytes", expected, hex)
        return Hex.parse(reply.replace(" ", ""))
    }

    override fun send(packet: OutFrame) {
        sent += Hex.format(packet.bytes)
    }

    /**
     * Frames the device volunteers, one per [receive]. Set by the test, separate from
     * [steps]: they are not replies to anything.
     */
    var volunteered: List<String> = emptyList()

    private var handed = 0

    /** Empty once [volunteered] runs out, like a quiet device. */
    override fun receive(): ByteArray {
        if (handed >= volunteered.size) return ByteArray(0)
        return Hex.parse(volunteered[handed++].replace(" ", ""))
    }

    /** Fails if the driver stopped early: a missing write is as wrong as a bad one. */
    fun assertDrained() {
        assertEquals("driver did not perform every recorded exchange", steps.size, at)
    }
}
