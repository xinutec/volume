package org.xinutec.volume.protocol

/**
 * JBL Auto Play & Pause: set with `aa 35`, reported as status field `38`.
 *
 * ```
 * -> aa 35 01 <on>      <- aa 00 02 35 <on>      an ack, not the state
 * -> aa 21 01 38        <- aa 22 02 38 <on>
 * ```
 *
 * Setter and status field differ here (`31`-`33` set on the field they report). Tested
 * off and on, each confirmed by reading `38`.
 */
object JblAutoPlay {
    const val FIELD: Byte = 0x38
    const val SET: Byte = 0x35

    fun get(): OutFrame = Bes.encode(Bes.STATUS_GET, FIELD)

    fun set(on: Boolean): OutFrame = Bes.encode(SET, if (on) 0x01 else 0x00)

    fun state(reply: ByteArray): Boolean? {
        val p = Bes.status(reply, FIELD) ?: return null
        if (p.isEmpty()) return null
        return p[0] != 0x00.toByte()
    }
}

/**
 * Left/right balance: a switch and a level. [level] is carried, not offered: this
 * unit reports `64` (100), drawn as the slider's centre, and the range is unknown.
 */
data class Balance(
    val on: Boolean,
    val level: Int,
) {
    init {
        require(level in 0..0xff) { "balance level $level is not one byte" }
    }
}

/**
 * JBL left/right balance: `aa a8`.
 *
 * ```
 * -> aa a8 01 01                    <- aa a8 05 02 01 <on> 02 <level>
 * -> aa a8 05 00 01 <on> 02 <level> <- aa a8 05 02 01 <on> 02 <level>
 * ```
 *
 * Key/value pairs: `01` the switch's key, `02` the level's (as
 * `LeftRightSoundBalanceCmd` reads indexes 5 and 7). Tested on at centre and off,
 * which is inaudible.
 */
object JblBalance {
    const val CMD: Byte = 0xa8.toByte()

    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02
    private const val ON_KEY: Byte = 0x01
    private const val LEVEL_KEY: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun set(v: Balance): OutFrame =
        Bes.encode(CMD, SET, ON_KEY, if (v.on) 0x01 else 0x00, LEVEL_KEY, v.level.toByte())

    fun state(reply: ByteArray): Balance? {
        val v = Bes.answer(reply, CMD, STATUS, values = 4) ?: return null
        if (v[0] != ON_KEY || v[2] != LEVEL_KEY) return null
        return Balance(on = v[1] != 0x00.toByte(), level = v[3].toInt() and 0xff)
    }
}

/**
 * Personal Sound Amplification: read, never written, because it amplifies the
 * surroundings into the ears. Needs the user's explicit request for a writer.
 *
 * ```
 * -> aa a0 01 01     <- aa a0 07 02 01 <on> 02 <level> 03 <index>
 * ```
 *
 * Key/value pairs: `setOn` is index 5 (index 4 is the key `01`), level 7, index 9,
 * per `PSAPCmd`'s branch for this shape.
 */
object JblPsap {
    const val CMD: Byte = 0xa0.toByte()

    private const val STATUS: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun state(reply: ByteArray): Boolean? {
        val v = Bes.answer(reply, CMD, STATUS, values = 6) ?: return null
        if (v[0] != 0x01.toByte()) return null
        return v[1] != 0x00.toByte()
    }
}

/**
 * Switches the JBL off: `aa 97 00`.
 *
 * ```
 * -> aa 97 00     <- aa 00 02 97 00     an ack, before the link drops
 * ```
 *
 * Only the headphones' power button turns them back on. `aa 95`, two values away, is
 * factory reset; [Hazards] refuses it.
 */
object JblPowerOff {
    const val CMD: Byte = 0x97.toByte()

    fun off(): OutFrame = Bes.encode(CMD)
}

/**
 * How the JBL's ANC picks its strength. `AdvanceAncSettings` declares
 * `MANUAL_ADAPTIVE_ANC = 0` and `TRUE_ADAPTIVE_ANC = 1`: manual means
 * [AdvancedAnc.manualLevel] is used, not that ANC is off.
 */
enum class AncTuning(
    val wire: Int,
) {
    MANUAL(0),
    ADAPTIVE(1),
    ;

    companion object {
        fun of(wire: Int): AncTuning? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * The vendor app's "Customize ANC" screen, as key/value pairs. Every field is nullable:
 * a frame carries only the keys the device sends (four of six on this unit). Levels are
 * raw numbers; their range is unknown.
 */
data class AdvancedAnc(
    val tuning: AncTuning? = null,
    val manualLevel: Int? = null,
    val ambientLevel: Int? = null,
    val leakageCompensation: Int? = null,
    val autoCompensation: Int? = null,
    val earCanalCompensation: Int? = null,
)

/**
 * JBL Customize ANC: `aa 91` sub-command `21` asks, `22` answers, `20` sets.
 *
 * ```
 * -> aa 91 01 21   <- aa 91 09 22 01 01 04 07 05 01 a1 07
 * ```
 *
 * A third shape on `aa 91`: a variable-length key/value list, not the mode commands'
 * fixed slots. The pair count is `(len - 1) / 2` (`AdvancedAncCmd.parse`); keys are
 * sparse, including `a1` (the ambient level), which comes last.
 *
 * No writer: `20` has never been sent and the levels' meaning is unknown.
 */
object JblAdvancedAnc {
    const val CMD: Byte = 0x91.toByte()

    /** `21` asks. `20` sets and is not offered. */
    const val GET_SUB: Byte = 0x21
    private const val STATUS_SUB: Byte = 0x22

    private const val ADAPTIVE: Byte = 0x01
    private const val MANUAL_LEVEL: Byte = 0x04
    private const val LEAKAGE: Byte = 0x05
    private const val EAR_CANAL: Byte = 0x06
    private const val AUTO_COMP: Byte = 0x08
    private const val AMBIENT_LEVEL: Byte = 0xa1.toByte()

    fun get(): OutFrame = Bes.encode(CMD, GET_SUB)

    fun state(reply: ByteArray): AdvancedAnc? {
        if (reply.size < 4) return null
        if (reply[0] != Bes.HEADER || reply[1] != CMD || reply[3] != STATUS_SUB) return null
        val pairs = ((reply[2].toInt() and 0xff) - 1) / 2
        if (pairs <= 0) return null
        var out = AdvancedAnc()
        for (i in 0 until pairs) {
            val at = i * 2 + 4
            // The length byte may claim more pairs than the buffer holds; stop at the end.
            if (at + 1 >= reply.size) return null
            val v = reply[at + 1].toInt() and 0xff
            out =
                when (reply[at]) {
                    ADAPTIVE -> out.copy(tuning = AncTuning.of(v))

                    MANUAL_LEVEL -> out.copy(manualLevel = v)

                    LEAKAGE -> out.copy(leakageCompensation = v)

                    EAR_CANAL -> out.copy(earCanalCompensation = v)

                    AUTO_COMP -> out.copy(autoCompensation = v)

                    AMBIENT_LEVEL -> out.copy(ambientLevel = v)

                    // Unknown keys are skipped, so a new one does not blank the row.
                    else -> out
                }
        }
        return out
    }
}

/**
 * JBL Voice Prompts, the switch only: `aa 93` sub-command `04` asks, `05` answers.
 *
 * ```
 * -> aa 93 01 04   <- aa 93 02 05 <on>
 * ```
 *
 * Identified by toggling the vendor app's switch (`aa 93 01 01` does not change).
 * No setter: neighbouring `aa 93` sub-commands reach the prompt language, which
 * `BesOTATask` pushes as an `OTA_LANGUAGE_TYPE` file over DFU, so guessing there could
 * start a file transfer.
 *
 * The length byte bounds the read: a reply can have a battery frame glued on
 * (`aa 93 02 05 01 aa 25 0d ...`).
 */
object JblVoicePrompts {
    const val CMD: Byte = 0x93.toByte()

    private const val GET_SUB: Byte = 0x04
    private const val STATUS_SUB: Byte = 0x05

    fun get(): OutFrame = Bes.encode(CMD, GET_SUB)

    fun state(reply: ByteArray): Boolean? {
        val v = Bes.answer(reply, CMD, STATUS_SUB, values = 1) ?: return null
        return v[0] != 0x00.toByte()
    }
}
