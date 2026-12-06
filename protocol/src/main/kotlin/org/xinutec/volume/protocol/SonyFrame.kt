package org.xinutec.volume.protocol

/**
 * Sony's framing on the `96cc203e-...` RFCOMM channel, confirmed against the Headphones
 * Connect capture (`docs/sony-settings.md`).
 *
 * ```
 *   3e | type(1) | seq(1) | length(4, big-endian, of payload) | payload | sum(1) | 3c
 * ```
 *
 * `sum` is the bytes between the markers, mod 256. Inside that region the three marker
 * values are escaped. Length and checksum are over the unescaped body: in the band
 * table `3e 0c 00 00000015 5b...01 3d 2e 80 54 3c`, `3d 2e` is an escaped `3e`, and
 * read raw the top band is 15662 Hz instead of 16000.
 */
object SonyFrame {
    const val START: Byte = 0x3e
    const val END: Byte = 0x3c
    const val ESCAPE: Byte = 0x3d

    // dev-lint: allow-test-only one of the types the probe finds out about

    /** Message types. Which one a model answers on is what the probe finds out. */
    const val TYPE_DATA: Byte = 0x00
    const val TYPE_ACK: Byte = 0x01
    const val TYPE_DATA_MDR: Byte = 0x0c
    const val TYPE_DATA_MDR_NO2: Byte = 0x0e

    /**
     * Which command table [type] selects; the same byte means different things on each.
     * An enum with no default, so a caller cannot silently get table 1 (where
     * [Hazards]'s unpair check does not apply).
     */
    fun tableOf(type: Byte): SonyTable =
        if (type == TYPE_DATA_MDR_NO2) SonyTable.TABLE_2 else SonyTable.TABLE_1

    /**
     * Escapes the marker bytes: an `0x3d` lead, then the byte with bit 4 cleared
     * (`0x3e`->`0x2e`, `0x3c`->`0x2c`, `0x3d`->`0x2d`). Checked against the capture.
     */
    fun escape(body: ByteArray): ByteArray {
        val out = ArrayList<Byte>(body.size + 4)
        for (b in body) {
            if (b == START || b == END || b == ESCAPE) {
                out.add(ESCAPE)
                out.add((b.toInt() and 0xef).toByte())
            } else {
                out.add(b)
            }
        }
        return out.toByteArray()
    }

    /**
     * Inverse of [escape]. A trailing lone escape byte is malformed; it is kept so the
     * truncation shows in the hex.
     */
    fun unescape(body: ByteArray): ByteArray {
        val out = ArrayList<Byte>(body.size)
        var i = 0
        while (i < body.size) {
            val b = body[i]
            if (b == ESCAPE && i + 1 < body.size) {
                out.add((body[i + 1].toInt() or 0x10).toByte())
                i += 2
            } else {
                out.add(b)
                i += 1
            }
        }
        return out.toByteArray()
    }

    /** Sum of the unescaped body, mod 256. */
    fun checksum(body: ByteArray): Byte =
        body.fold(0) { acc, b -> acc + (b.toInt() and 0xff) }.toByte()

    /** A complete frame around [payload]. */
    fun encode(type: Byte, seq: Byte, payload: ByteArray): OutFrame {
        val n = payload.size
        val body =
            byteArrayOf(
                type,
                seq,
                ((n ushr 24) and 0xff).toByte(),
                ((n ushr 16) and 0xff).toByte(),
                ((n ushr 8) and 0xff).toByte(),
                (n and 0xff).toByte(),
            ) + payload
        val withSum = body + checksum(body)
        return OutFrame(byteArrayOf(START) + escape(withSum) + byteArrayOf(END))
    }

    /** A decoded frame, and whether its checksum held. */
    data class Frame(
        val type: Byte,
        val seq: Byte,
        val payload: ByteArray,
        val checksumOk: Boolean,
    ) {
        // ByteArray in a data class: equals/hashCode compare contents for the tests.
        override fun equals(other: Any?): Boolean =
            other is Frame &&
                type == other.type &&
                seq == other.seq &&
                checksumOk == other.checksumOk &&
                payload.contentEquals(other.payload)

        override fun hashCode(): Int =
            (((type.toInt() * 31) + seq) * 31 + payload.contentHashCode()) * 31 +
                checksumOk.hashCode()

        override fun toString(): String =
            "Frame(type=%02x seq=%02x sum=%s payload=%s)".format(
                type,
                seq,
                if (checksumOk) "ok" else "BAD",
                Hex.format(payload),
            )
    }

    /**
     * Every complete frame in [buf]. Bytes before the first `0x3e` and after the last
     * `0x3c` are ignored, so a partial tail is left for the next read.
     */
    fun decodeAll(buf: ByteArray): List<Frame> {
        val frames = ArrayList<Frame>()
        var i = 0
        while (i < buf.size) {
            if (buf[i] != START) {
                i++
                continue
            }
            val end = (i + 1 until buf.size).firstOrNull { buf[it] == END } ?: break
            val body = unescape(buf.copyOfRange(i + 1, end))
            // type + seq + 4 length + checksum = 7 bytes before any payload.
            if (body.size >= 7) {
                val declared =
                    ((body[2].toInt() and 0xff) shl 24) or
                        ((body[3].toInt() and 0xff) shl 16) or
                        ((body[4].toInt() and 0xff) shl 8) or
                        (body[5].toInt() and 0xff)
                val payload = body.copyOfRange(6, body.size - 1)
                val ok =
                    checksum(body.copyOfRange(0, body.size - 1)) == body[body.size - 1] &&
                        declared == payload.size
                frames.add(Frame(body[0], body[1], payload, ok))
            }
            i = end + 1
        }
        return frames
    }
}

/** The Sony's two command tables; see [SonyFrame.tableOf]. */
enum class SonyTable { TABLE_1, TABLE_2 }

/**
 * A Sony payload and its command table, set by the builder: `48` is `VPT_SET_PARAM` on
 * table 1 and `VOICE_GUIDANCE_SET_PARAM` on table 2, and the payload cannot say which.
 */
class SonyPayload private constructor(
    val table: SonyTable,
    val bytes: ByteArray,
) {
    /** The frame type that carries this table. */
    val type: Byte
        get() =
            if (table ==
                SonyTable.TABLE_2
            ) {
                SonyFrame.TYPE_DATA_MDR_NO2
            } else {
                SonyFrame.TYPE_DATA_MDR
            }

    override fun toString(): String = "$table ${Hex.format(bytes)}"

    internal companion object {
        fun table1(vararg bytes: Byte) = SonyPayload(SonyTable.TABLE_1, bytes)

        fun table2(vararg bytes: Byte) = SonyPayload(SonyTable.TABLE_2, bytes)
    }
}
