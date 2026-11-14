package org.xinutec.volume.protocol

/**
 * The charge the headphones report, and whether they are charging. One number, though
 * the JBL frame has two (`BatteryInfoCmd`'s master and slave, from the TWS SDK); on the
 * over-ear they have always been equal. [percent] is the master.
 */
data class Battery(
    val percent: Int,
    /**
     * Whether it is charging, or null when the device does not say (the QC35 has no
     * `02 05` CHARGER_DETECT).
     */
    val charging: Boolean?,
)

/**
 * JBL battery: `aa 25`, volunteered every ten seconds.
 *
 * ```
 * <- aa 25 0d 01 00 00 <slave> <master> <box> ff ff ff ff ff ff ff
 * ```
 *
 * Each level byte is a charging bit (`& 0x80`) and a 7-bit percentage (`& 0x7f`); over
 * 100 means no cell (`BatteryInfoCmd`), hence the `ff`s and the box slot on an over-ear.
 *
 * Index 7 is read because `parseBatteryInfo` does: both bytes have always been equal,
 * so no capture tells master from slave. `5a` matched the app's 90%.
 */
object JblBattery {
    const val CMD: Byte = 0x25

    /** Asks for the frame: `aa 25 01 01` answers at once, rather than waiting up to ten seconds. */
    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    /**
     * `aa 25 00`, the frame the vendor app sends (`generateGetBatteryInfoCmd` takes no
     * argument), and the only one a LIVE PRO 2 answers. [get] stays because the Tour One M2
     * is known to answer it; if an M2 also answers this, the two can merge. Both replies
     * decode the same.
     */
    fun getSdk(): OutFrame = Bes.encode(CMD)

    /** `parseBatteryInfo` reads levels only when the sub-command is `01`. */
    private const val LEVELS: Byte = 0x01

    private const val SLAVE = 6
    private const val MASTER = 7

    /** Over 100 means no cell there (`BatteryInfoCmd`). */
    private const val ABSENT = 100

    private fun level(b: Byte): Battery? {
        val v = b.toInt() and 0xff
        val percent = v and 0x7f
        if (percent > ABSENT) return null
        return Battery(percent = percent, charging = (v and 0x80) != 0)
    }

    /**
     * The charge in a notification, or null. Checks the command byte: the frame arrives
     * unsolicited, sometimes glued to other replies.
     */
    fun state(frame: ByteArray): Battery? {
        if (frame.size <= MASTER) return null
        if (frame[0] != Bes.HEADER || frame[1] != CMD || frame[3] != LEVELS) return null
        return level(frame[MASTER])
    }

    /**
     * The charge and whether the two cup slots agreed, from one frame: the agreement is
     * what lets one byte stand for the pair.
     */
    fun charge(frame: ByteArray): JblCharge? {
        val differ = cupsDiffer(frame) ?: return null
        val battery = state(frame) ?: return null
        return JblCharge(battery, differ)
    }

    /** Whether the two cup slots disagree. */
    fun cupsDiffer(frame: ByteArray): Boolean? {
        if (frame.size <= MASTER) return null
        if (frame[0] != Bes.HEADER || frame[1] != CMD || frame[3] != LEVELS) return null
        return frame[SLAVE] != frame[MASTER]
    }
}

/**
 * A battery reading and whether the cups agreed. When [cupsDiffer] is true, [battery]
 * is one cup, unknown which ([JblBattery]), and the card must say so.
 */
data class JblCharge(
    val battery: Battery,
    val cupsDiffer: Boolean,
)
