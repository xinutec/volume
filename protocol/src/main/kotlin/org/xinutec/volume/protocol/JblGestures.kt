package org.xinutec.volume.protocol

/**
 * The eight gestures the M2 reports, in its order. The SDK's `GestureType` has 23;
 * the rest are for other hardware (wire values in `docs/protocols.md`).
 *
 * LEFT_TAP is a physical button; only the right cup is a touch panel. Refusals are per
 * gesture and action, not per cup (`aa 77 03 00 0a 06` is accepted).
 */
enum class Gesture(
    val wire: Byte,
    val label: String,
) {
    LEFT_TAP(0x06, "left button"),
    LEFT_DOUBLE_TAP(0x07, "left button, twice"),
    LEFT_TRIPLE_TAP(0x08, "left button, three times"),
    LEFT_HOLD(0x0c, "left button, held"),
    RIGHT_TAP(0x09, "right tap"),
    RIGHT_DOUBLE_TAP(0x0a, "right tap, twice"),
    RIGHT_TRIPLE_TAP(0x0b, "right tap, three times"),
    RIGHT_HOLD(0x0e, "right tap, held"),
    ;

    companion object {
        fun of(wire: Byte): Gesture? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * What a gesture can be bound to: `GestureActionType`, transcribed from the SDK's
 * `values_Action` array. Three change the volume, including `VOLUME_CONTROL` at
 * `0x56`; [volume] marks them and [offerable] is what a UI may show.
 *
 * Past `0x0d` the ordinal is not the wire value (the array then runs down from
 * `0x60`). The array is not the whole space either: the device used `a1` for the
 * assistant, and the vendor's `product_gesture_config.json` has `0xA1` and `0xC8`
 * outside it. Trust only values a device has accepted.
 */
enum class GestureAction(
    val wire: Byte,
    val label: String,
    val volume: Boolean = false,
) {
    NONE(0x00, "nothing"),
    VOLUME_UP(0x01, "volume up", volume = true),
    VOLUME_DOWN(0x02, "volume down", volume = true),
    AMBIENT(0x03, "ambient aware"),
    TALK_THRU(0x04, "TalkThru"),
    NEXT_TRACK(0x05, "next track"),
    PREVIOUS_TRACK(0x06, "previous track"),
    ANC(0x07, "noise cancelling"),
    PLAY_PAUSE(0x08, "play / pause"),
    ANC_AMBIENT_AWARE(0x09, "noise cancelling + ambient"),
    PLAY_PAUSE_DISMISS_VA(0x0a, "play / pause, dismiss assistant"),
    ANC_AMBIENT(0x0b, "cycle noise cancelling and ambient"),
    ANC_OFF(0x0c, "noise cancelling off"),
    AMBIENT_OFF(0x0d, "ambient aware off"),
    GAME_CHAT_BALANCE(0x57, "game/chat balance"),
    VOLUME_CONTROL(0x56, "volume control", volume = true),
    MIC_MUTE(0x55, "mute the mic"),
    LED_STATUS(0x54, "LED"),
    CANCEL_ASSISTANT(0x60, "dismiss the assistant"),
    TALK_TO_ASSISTANT(0x5f, "talk to the assistant"),

    /**
     * `a1`, not in `values_Action`: the vendor app's Touch Panel bundle put it on right
     * tap-and-hold ("Activating Native Voice Assistant"). The only assistant value seen
     * accepted; `5f`/`60` are SDK values never accepted here.
     */
    ACTIVATE_ASSISTANT(0xa1.toByte(), "activate the voice assistant"),
    ;

    companion object {
        fun of(wire: Byte): GestureAction? = entries.firstOrNull { it.wire == wire }

        /**
         * What a control may be bound to from this app: derived from [volume], never hand-listed.
         */
        val offerable: List<GestureAction> get() = entries.filterNot { it.volume }
    }
}

/**
 * JBL gestures: `aa 77`, read and written.
 *
 * ```
 * -> aa 77 02 01 ff              <- aa 77 <1+2N> 02 [<gesture> <action>]...
 * -> aa 77 03 00 <g> <a>         <- aa 77 03 02 <g> <action it actually took>
 * -> aa 77 <1+2N> 00 [<g> <a>]...  the whole map at once
 * ```
 *
 * The length is `1 + 2N` (`CmdGen.genSetGestureInBach77`; the read's `11` = 1 + 16
 * agrees).
 *
 * A refused action is coerced to [GestureAction.NONE], clearing the binding: the reply
 * names the gesture and `00`. So a failed write is destructive, and [changed] tells
 * "took" from "wiped". The left button refuses `03`, `07`, `08` and every assistant,
 * with no visible pattern.
 *
 * `ff` is a read sentinel; `aa 71`/`aa 72` are the SDK's older single-gesture pair.
 */
object JblGestures {
    const val CMD: Byte = 0x77

    private const val GET: Byte = 0x01
    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02

    /** Not a [Gesture]: the wire uses `ff` for all. */
    private const val EVERY: Byte = 0xff.toByte()

    fun get(): OutFrame = Bes.encode(CMD, GET, EVERY)

    fun set(g: Gesture, a: GestureAction): OutFrame = Bes.encode(CMD, SET, g.wire, a.wire)

    /**
     * Every binding in a status frame, or null. Unknown gestures or actions are dropped;
     * an odd trailing byte makes the frame null.
     */
    fun state(reply: ByteArray): Map<Gesture, GestureAction>? {
        if (reply.size < 4) return null
        if (reply[0] != Bes.HEADER || reply[1] != CMD || reply[3] != STATUS) return null
        val len = reply[2].toInt() and 0xff
        if (len < 1 || reply.size < 3 + len) return null
        val pairs = len - 1
        if (pairs % 2 != 0) return null
        return buildMap {
            for (i in 0 until pairs step 2) {
                val g = Gesture.of(reply[4 + i]) ?: continue
                val a = GestureAction.of(reply[5 + i]) ?: continue
                put(g, a)
            }
        }
    }

    /**
     * The action the device reports for [g] after a write, or null if this is not its status frame.
     */
    fun changed(reply: ByteArray, g: Gesture): GestureAction? = state(reply)?.get(g)
}

/**
 * What a gesture write did. Four outcomes, not [Confirmation]'s three, because a
 * refusal clears the binding (`<gesture> 00`), and the owner must know whether it was
 * restored.
 */
sealed interface GestureWrite {
    /** The device took it. */
    data class Took(
        val action: GestureAction,
    ) : GestureWrite

    /**
     * Refused, and the old binding is back. [restored] is what the device reports after
     * the restore write.
     */
    data class RefusedAndRestored(
        val wanted: GestureAction,
        val restored: GestureAction,
    ) : GestureWrite

    /**
     * Refused, and the restore did not take: the binding is now empty. Never observed, but
     * the restore uses the path that just refused.
     */
    data class RefusedAndLost(
        val wanted: GestureAction,
        val was: GestureAction,
    ) : GestureWrite

    /** No status frame came back, so nothing is known, including whether it wrote. */
    data object Unanswered : GestureWrite
}
