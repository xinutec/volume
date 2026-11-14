package org.xinutec.volume.protocol

/**
 * Builds the packets for a read-surface sweep: which `(block, function)` pairs a device
 * answers. Separate from the socket work so tests can check that no packet is
 * Set-shaped.
 */
object Sweep {
    /** Inclusive byte range, parsed from `"00-12"` or a single `"04"`. */
    fun range(s: String): IntRange {
        val parts = s.split("-")
        require(parts.size in 1..2) { "range must be 'aa' or 'aa-bb': '$s'" }
        val lo = Hex.parse(parts[0]).first().toInt() and 0xff
        val hi = if (parts.size == 2) Hex.parse(parts[1]).first().toInt() and 0xff else lo
        require(lo <= hi) { "range is inverted: '$s'" }
        return lo..hi
    }

    /**
     * Bose: `[function block][function][operator][payload length]`. Operator fixed at `0x01`
     * (Get) and length at `0x00`, deliberately not parameters: they are what makes a sweep
     * safe on live headphones.
     */
    fun bose(blocks: IntRange, functions: IntRange): List<OutFrame> =
        blocks.flatMap { b ->
            functions.map { f -> OutFrame(byteArrayOf(b.toByte(), f.toByte(), 0x01, 0x00)) }
        }

    /**
     * Fast Pair message stream (JBL, JLab): `[group][code][length: 2 bytes BE]`, length
     * zero. Not a safety guarantee: this protocol has no Get, so a zero-length body is a
     * message (the device answers `ff 01`).
     *
     * Group `04` is Device Action; its first code rings the headphones. Limit the range to
     * the group under study.
     */
    fun fastPair(groups: IntRange, codes: IntRange): List<OutFrame> =
        groups.flatMap { g ->
            codes.map { c -> OutFrame(byteArrayOf(g.toByte(), c.toByte(), 0x00, 0x00)) }
        }

    /** Refuses protocols without a sweep here; the Sony's tables are not walked. */
    fun packets(
        protocol: Channels.Protocol,
        blocks: IntRange,
        functions: IntRange,
    ): List<OutFrame> =
        when (protocol) {
            Channels.Protocol.BOSE -> {
                bose(blocks, functions)
            }

            Channels.Protocol.FAST_PAIR -> {
                fastPair(blocks, functions)
            }

            Channels.Protocol.SONY_FRAMED, Channels.Protocol.NONE -> {
                throw IllegalArgumentException("no sweep for $protocol")
            }
        }
}
