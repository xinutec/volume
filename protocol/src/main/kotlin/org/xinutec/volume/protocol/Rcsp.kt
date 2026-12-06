package org.xinutec.volume.protocol

/**
 * Jieli's RCSP, the control protocol behind a `JL_SPP` service record.
 *
 * ```
 * fe dc ba <flags> <opcode> <len: 2 BE> <param...> ef
 *          flags: 80 = command, |40 = a response is wanted
 *          param[0] = the sequence number, on a command
 * ```
 *
 * From `com/jieli/bluetooth` in the JLab APK (`ParseHelper.packSendBasePacket`;
 * `CHexConver.int2byte2` writes the length high byte first). No checksum: the frame is
 * `paramLen + 8` bytes. The framing constants are signed in the smali (`-0x2t` is `0xfe`).
 *
 * No device has answered this yet: the JLab app bundles the SDK, and the NewPie 32
 * advertises `JL_SPP`; neither is a reply.
 */
object Rcsp {
    /** `fe dc ba`: `ParseHelper.PREFIX_FLAG_FIRST`/`SECOND`/`THIRD`. */
    val HEAD = byteArrayOf(0xfe.toByte(), 0xdc.toByte(), 0xba.toByte())

    /** `ef`: `ParseHelper.END_FLAG`. */
    const val TAIL: Byte = 0xef.toByte()

    /** Flags bit: a command rather than a response. */
    const val COMMAND: Int = 0x80

    /** Flags bit: asks the device to answer. */
    const val WANT_RESPONSE: Int = 0x40

    /** Head, flags, opcode, two length bytes and the tail: everything but the param. */
    const val OVERHEAD = 8

    private const val FLAGS = 3
    private const val OPCODE = 4
    private const val LENGTH = 5
    private const val PARAM = 7

    /**
     * A command frame with [params] after the sequence number. [sn] is in the param block,
     * not the header: the length counts it.
     */
    fun command(
        opcode: Int,
        sn: Int,
        params: ByteArray = ByteArray(0),
        wantResponse: Boolean = true,
    ): ByteArray {
        val len = params.size + 1
        val out = ByteArray(len + OVERHEAD)
        HEAD.copyInto(out)
        out[FLAGS] = (COMMAND or if (wantResponse) WANT_RESPONSE else 0).toByte()
        out[OPCODE] = opcode.toByte()
        out[LENGTH] = ((len shr 8) and 0xff).toByte()
        out[LENGTH + 1] = (len and 0xff).toByte()
        out[PARAM] = sn.toByte()
        params.copyInto(out, PARAM + 1)
        out[out.size - 1] = TAIL
        return out
    }

    /**
     * The opcode of an RCSP frame, or null. Needs only the head and the opcode byte, not a
     * complete frame, so a truncated frame is still recognised (and refused by [Hazards])
     * rather than read as Bose.
     */
    fun opcode(frame: ByteArray): Int? {
        if (frame.size <= OPCODE) return null
        if (!(frame[0] == HEAD[0] && frame[1] == HEAD[1] && frame[2] == HEAD[2])) return null
        return frame[OPCODE].toInt() and 0xff
    }
}

/**
 * The RCSP opcodes this repo names, from `com/jieli/bluetooth/constant/Command.smali`.
 * None is wired to a driver: the reads are candidates for a first exchange, the rest
 * are named so [Hazards] can refuse them.
 */
object RcspCommand {
    // Reads: none changes state. Named for a first exchange, so unwired by design.
    // dev-lint: allow-unreferenced a read named for the first exchange, see the KDoc
    const val GET_TARGET_FEATURE_MAP = 0x02

    // dev-lint: allow-test-only a read named for the first exchange, see the KDoc
    const val GET_TARGET_INFO = 0x03

    // dev-lint: allow-test-only a read named for the first exchange, see the KDoc
    const val GET_SYS_INFO = 0x07

    // dev-lint: allow-unreferenced a read named for the first exchange, see the KDoc
    const val GET_DEVICE_CONFIG_INFO = 0xd9

    // Destructive; see [Hazards].
    const val DISCONNECT_CLASSIC_BLUETOOTH = 0x06
    const val EXTERNAL_FLASH_IO_CTRL = 0x1a
    const val FILE_BROWSE_DELETE = 0x1f
    const val FORMAT_DEVICE = 0x22
    const val DELETE_FILE_BY_NAME = 0x23
    const val OTA_FIRST = 0xe1
    const val OTA_LAST = 0xe8
    const val REBOOT_DEVICE = 0xe7
}
