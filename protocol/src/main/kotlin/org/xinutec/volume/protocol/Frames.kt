package org.xinutec.volume.protocol

/**
 * Describes what a frame means, so it can be read before it is sent: hex
 * transpositions (`aa 77 03 00 06 05` vs `... 05 06`) are not checkable by eye.
 *
 * The text is read instead of the bytes, so an unknown command must read as unknown;
 * nothing here guesses a name.
 */
object Frames {
    /**
     * The BES commands decoded so far. Maintained by hand: a new command missing here reads
     * as unknown, which is the safe direction.
     */
    private val BES_NAMES =
        mapOf(
            0x21 to "status get",
            0x22 to "status reply",
            0x25 to "battery",
            0x77 to "gestures",
            0x82 to "smart audio/video get",
            0x83 to "smart audio/video reply",
            0x91 to "ANC",
            0x93 to "voice prompts",
            0x94 to "serial number",
            // Adjacent on purpose: `95` wipes the device, `97` switches it off.
            0x95 to "FACTORY RESET",
            0x97 to "power off",
            0x98 to "VoiceAware",
            0x99 to "environment noise check",
            0x9a to "ear canal test",
            0x9b to "multi status",
            0x9d to "spatial sound",
            0x9e to "low volume dynamic EQ",
            0x9f to "smart talk",
            0xa0 to "sound amplification (PSAP)",
            0xa1 to "Personi-Fi",
            0xa2 to "EQ curve",
            0xa5 to "max volume limiter",
            0xa8 to "left/right balance",
            0xb0 to "LE audio",
            0xb1 to "feature get/set",
        )

    /**
     * A sentence describing [payload] sent to [uuid] (GATT when null). [table] says which
     * Sony command table applies, as in [Hazards.check]; no default. Unused for non-Sony
     * payloads.
     */
    fun describe(uuid: String?, payload: ByteArray, table: SonyTable): String =
        when {
            payload.isEmpty() -> "nothing to send"
            uuid.equals(Channels.SONY, ignoreCase = true) -> sony(payload, table)
            uuid.equals(Channels.SPP, ignoreCase = true) -> bose(payload)
            payload[0] == Bes.HEADER -> bes(payload)
            else -> "${payload.size} bytes, no framing recognised: ${hex(payload)}"
        }

    private fun bose(payload: ByteArray): String {
        if (payload.size < 4) return "a short Bose frame: ${hex(payload)}"
        val block = payload[0].toInt() and 0xff
        val fn = payload[1].toInt() and 0xff
        val op = payload[2].toInt() and 0xff
        val len = payload[3].toInt() and 0xff
        val opName = BoseOperator.of(op.toByte())?.label ?: "operator %02x (unknown)".format(op)
        return "Bose block %02x function %02x, %s, %d payload byte%s"
            .format(block, fn, opName, len, if (len == 1) "" else "s")
    }

    /**
     * Direction comes from the command byte, never the shape: `JblAutoPlay.get()`
     * (`aa 21 01 38`) and `set(true)` (`aa 35 01 01`) look alike.
     *
     * "read" needs positive evidence: `Bes.STATUS_GET`, or `aa <named cmd> 01 01`. The
     * latter is safe because setters on named commands carry a SET sub-command and length
     * 2 or more, and the four-byte setter shape uses dedicated bytes (`35`) not in
     * [BES_NAMES]. Anything else states its size and no direction; gestures say "write"
     * because the binding is decoded.
     */
    private fun bes(payload: ByteArray): String {
        val cmd =
            payload.getOrNull(1)?.toInt()?.and(0xff)
                ?: return "a lone aa header, nothing to send"
        gesture(payload)?.let { return it }
        val name =
            BES_NAMES[cmd]?.let { "$it (aa %02x)".format(cmd) }
                ?: "aa %02x — unknown command".format(cmd)
        val shape =
            if (besReads(payload)) "read" else "${payload.size - 3} payload byte(s)"
        return "$name, $shape"
    }

    /**
     * Whether this BES frame is positively a read ([bes]). Shared with [reads] so the
     * printed sentence and the send gate cannot disagree.
     */
    private fun besReads(payload: ByteArray): Boolean {
        val cmd = payload.getOrNull(1)?.toInt()?.and(0xff) ?: return false
        if (cmd == (Bes.STATUS_GET.toInt() and 0xff)) return true
        return BES_NAMES.containsKey(cmd) &&
            payload.size == 4 &&
            payload[2] == 0x01.toByte() &&
            payload[3] == 0x01.toByte()
    }

    /** BMAP: byte 2 is the operator, `01` GET. `02` SET_GET and `05` START are not reads. */
    private fun boseReads(payload: ByteArray): Boolean =
        payload.size >= 4 && payload[2] == BoseOperator.GET.code

    /**
     * Whether [payload] is positively a read. False for anything it cannot place, because
     * this gates the dry-run: unknown means do not send. Reads are not gated; they change
     * nothing.
     */
    fun reads(uuid: String?, payload: ByteArray): Boolean =
        when {
            payload.isEmpty() -> false

            // No reliable Sony get/set rule, so every Sony frame counts as unknown.
            uuid.equals(Channels.SONY, ignoreCase = true) -> false

            uuid.equals(Channels.SPP, ignoreCase = true) -> boseReads(payload)

            payload[0] == Bes.HEADER -> besReads(payload)

            else -> false
        }

    /**
     * `aa 77 03 <SET> <gesture> <action>` as the binding it makes. The action is the sixth byte.
     */
    private fun gesture(payload: ByteArray): String? {
        if (payload.getOrNull(1) != JblGestures.CMD) return null
        val which = payload.getOrNull(4) ?: return null
        val action = payload.getOrNull(5) ?: return null
        val g = Gesture.entries.firstOrNull { it.wire == which } ?: return null
        val a = GestureAction.entries.firstOrNull { it.wire == action } ?: return null
        return "gestures (aa 77), write: ${g.label} → ${a.label}"
    }

    private fun sony(payload: ByteArray, table: SonyTable): String {
        val cmd = payload[0].toInt() and 0xff
        val name = if (table == SonyTable.TABLE_2) "table 2" else "table 1"
        return "Sony $name command %02x, %d byte%s: %s"
            .format(cmd, payload.size, if (payload.size == 1) "" else "s", hex(payload))
    }

    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }
}
