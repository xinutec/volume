package org.xinutec.volume.protocol

/**
 * What the screen shows for one headphone. Here, pure and tested, because the hard
 * part is choosing which sentence applies (unreachable, unidentified, driven but
 * unconfirmable), which a screenshot would not catch.
 */
data class DeviceCard(
    /** The bonded name, which the owner recognises. */
    val name: String,
    val address: String,
    val state: DeviceState,
    /**
     * What is being done with it right now, or null. Beside [state], not one of its cases,
     * so the card keeps showing everything it knows while a change is under way.
     */
    val busy: String? = null,
    /** What came of the last change, when that needs saying. The next one clears it. */
    val note: String? = null,
    /** What the device reported when asked for its settings, or null if never asked. */
    val settings: Settings? = null,
    /**
     * A question the device is asking its owner. The XM4 will not commit a key-assign
     * change until it is answered, and yes drops the audio link, so the owner decides.
     */
    val asking: String? = null,
) {
    /** Modes to offer; empty until the model is known. */
    val offer: List<AncMode>
        get() = (state as? DeviceState.Ready)?.modes.orEmpty()
}

/**
 * The QC45's ANC as the device models it: named slots on an eleven-point scale, two
 * built in and two the owner makes. Not part of [AncMode]: "Home" is a named level,
 * not a kind of ANC.
 *
 * [active] changes when the hardware button cycles slots, so it is always read.
 */
data class CncModes(
    val modes: List<BoseCncModes.Mode>,
    val active: Int?,
    /**
     * Occupancy, from `1f 08`. A free slot cannot be found from [modes]: an emptied
     * slot still answers with a full record.
     */
    val slots: BoseCncModes.Slots? = null,
) {
    /** The slot the device says is selected, if this list has it. */
    val current: BoseCncModes.Mode?
        get() = modes.firstOrNull { it.slot == active }

    /** The lowest empty slot, or null when the table is full. */
    val free: Int?
        get() = slots?.let { s -> (0 until s.capacity).firstOrNull { !s.holds(it) } }
}

sealed interface DeviceState {
    /** Bonded and drivable; nothing opened yet. */
    data object Idle : DeviceState

    /**
     * Connected and driving.
     *
     * @param mode null when the device's mode cannot be read (no read is known for it),
     *   not "not read yet".
     */
    data class Ready(
        val model: String,
        val modes: List<AncMode>,
        val mode: AncMode?,
    ) : DeviceState

    /** Not drivable, with the reason. */
    data class Unavailable(
        val why: String,
    ) : DeviceState

    /**
     * Nothing answered on the transport tried, and retrying will not change that.
     *
     * About one transport, not the device: the probe only opens SPP, and a JBL LIVE PRO
     * 2 in this state had `BES_GATT_SERVICE` on LE all along. Hence "over SPP" in the
     * wording.
     *
     * Unlike [Unavailable], it offers no Connect: the probe writes Bose frames
     * (`00 01 01 00`, `01 06 01 00`), and retrying would keep sending them to a device
     * known not to answer.
     */
    data class NoControl(
        val why: String,
    ) : DeviceState
}

/**
 * Why the list is empty. Each case is a different fact with a different thing for
 * the owner to do. Notably [BLUETOOTH_OFF]: `bondedDevices` is empty while the radio
 * is off, which would otherwise read as nothing paired. The words are the caller's.
 */
enum class Emptiness {
    /**
     * Nothing asked yet: the first frame, before the first refresh. Render it as
     * "looking", not a verdict.
     */
    LOOKING,

    /** No Bluetooth on this device. */
    NO_ADAPTER,

    /** The radio is off. Looks like [NONE_BONDED] from the bonded set alone. */
    BLUETOOTH_OFF,

    /** Not permitted to ask who is bonded. */
    NOT_PERMITTED,

    /** Nothing is paired with this phone. */
    NONE_BONDED,

    /** Pairs are known, none switched on. The ordinary empty case. */
    NONE_CONNECTED,

    /** Something is connected, but nothing this app can drive (a speaker, a laptop). */
    NONE_DRIVABLE,
}

/** The screen, in the order the list is drawn. */
data class Screen(
    val cards: List<DeviceCard>,
    /** Why [cards] is empty; required exactly when it is, with no default. */
    val emptiness: Emptiness? = null,
    /**
     * Which card the phone's audio goes to, or null if it goes elsewhere. One address,
     * not a flag per card: per-card copies went stale twice.
     */
    val activeAddress: String? = null,
) {
    init {
        require(cards.isEmpty() == (emptiness != null)) {
            "an empty screen must say why it is empty, and a populated one must not"
        }
    }

    /**
     * Whether the phone's media volume is this card's volume: it is, for whichever device
     * the audio goes to. Any other card's slider would move someone else's level.
     */
    fun ownsMediaVolume(card: DeviceCard): Boolean = card.address == activeAddress

    /** Replaces one card's state. */
    fun with(address: String, state: DeviceState): Screen =
        change(address) { it.copy(state = state) }

    /** Says what is being done with one card, until [idle]. */
    fun busy(address: String, what: String): Screen =
        change(address) { it.copy(busy = what, note = null) }

    /** Nothing asked of this card is left to do. */
    fun idle(address: String): Screen = change(address) { it.copy(busy = null) }

    /** Says what came of a change; null when nothing needs saying. */
    fun noting(address: String, note: String?): Screen = change(address) { it.copy(note = note) }

    /** Puts the device's question on its card, or clears it with null. */
    fun asking(address: String, question: String?): Screen =
        change(address) { it.copy(asking = question) }

    /**
     * Attaches a device's settings, only to a [DeviceState.Ready] card: the read takes
     * a moment, and the device may have gone meanwhile.
     */
    fun withSettings(address: String, settings: Settings): Screen =
        change(address) {
            if (it.state is DeviceState.Ready) it.copy(settings = settings) else it
        }

    /** Takes the name the device reports. Separate from [with]: it comes from a different read. */
    fun renamed(address: String, name: String): Screen = change(address) { it.copy(name = name) }

    private fun change(address: String, how: (DeviceCard) -> DeviceCard): Screen =
        copy(cards = cards.map { if (it.address == address) how(it) else it })

    /**
     * Brings the list in line with [present], keeping what is known: existing addresses
     * keep their cards, new ones arrive [DeviceState.Idle], gone ones are dropped.
     *
     * @param present address to bonded name, in drawing order.
     * @param whenEmpty what to say if [present] is empty; only the caller knows why.
     * @param active where the audio goes now ([activeAddress]).
     */
    fun reconciled(
        present: List<Pair<String, String>>,
        whenEmpty: Emptiness,
        active: String? = null,
    ): Screen {
        val known = cards.associateBy { it.address }
        return Screen(
            present.map { (address, name) ->
                known[address] ?: DeviceCard(name, address, DeviceState.Idle)
            },
            emptiness = whenEmpty.takeIf { present.isEmpty() },
            activeAddress = active,
        )
    }
}

/**
 * What to say after a write, or null when nothing needs saying. A confirmed write
 * needs no note (the selected chip shows it). `Unverifiable` never reads as success:
 * it is the JLab's normal case, where a nonexistent mode draws the same reply.
 *
 * [label] supplies the vendors' words, which stay in the UI.
 */
fun Confirmation<AncMode>.note(requested: AncMode, label: (AncMode) -> String): String? =
    when (this) {
        is Confirmation.Confirmed -> {
            null
        }

        is Confirmation.Contradicted -> {
            "Asked for ${label(requested)}, but it reports ${label(actual)}"
        }

        is Confirmation.Unverifiable -> {
            "${label(requested)} sent. These headphones cannot confirm it."
        }
    }

/** The mode to show after a set; known only when confirmed. */
fun Confirmation<AncMode>.resulting(requested: AncMode): AncMode? =
    when (this) {
        is Confirmation.Confirmed -> requested
        is Confirmation.Contradicted -> actual
        is Confirmation.Unverifiable -> null
    }

/** What to say about a gesture write. [describe] renders an action. */
fun GestureWrite.note(describe: (GestureAction) -> String): String? =
    when (this) {
        is GestureWrite.Took -> {
            null
        }

        is GestureWrite.RefusedAndRestored -> {
            "These headphones will not put ${describe(wanted)} there. " +
                "It is back to ${describe(restored)}."
        }

        is GestureWrite.RefusedAndLost -> {
            "Refused ${describe(wanted)}, and would not take ${describe(was)} back. " +
                "That control now does nothing."
        }

        GestureWrite.Unanswered -> {
            "No answer, so it may or may not have changed."
        }
    }

/**
 * [note] for a setting that is not a mode. Separate because the wording differs: a
 * contradicted settings write means the device refused.
 * [describe] renders the value.
 */
fun <T> Confirmation<T>.settingNote(describe: (T) -> String): String? =
    when (this) {
        is Confirmation.Confirmed -> {
            null
        }

        is Confirmation.Contradicted -> {
            "Refused. It still reports ${describe(actual)}."
        }

        is Confirmation.Unverifiable -> {
            "Sent. These headphones cannot confirm it."
        }
    }
