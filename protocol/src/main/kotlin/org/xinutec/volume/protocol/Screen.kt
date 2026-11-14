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
     * What the device reported when asked for its settings, or null if never asked. On
     * the card, not on [DeviceState.Ready], so it survives the Ready -> Busy -> Ready of
     * every write.
     */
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

/** Focus on Voice, and whether the device is in the mode that allows changing it. */
data class Focus(
    val on: Boolean?,
    val settable: Boolean,
)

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
    /**
     * Whether a link is open: [Ready], or [Busy] using it. Defined once here because
     * [Busy] is easy to forget: gating the settings section on `is Ready` alone made it
     * vanish mid-write, shrinking the card and resetting the scroll.
     */
    val linkOpen: Boolean
        get() = this is Ready || this is Busy

    /** Bonded and drivable; nothing opened yet. */
    data object Idle : DeviceState

    data class Busy(
        val what: String,
    ) : DeviceState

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
        val note: Note? = null,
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
     * Whether the phone's media volume is this card's volume, so a slider on it is
     * real. A question for the screen: it needs the card's state and the global routing.
     *
     * Only for [DeviceState.NoControl] cards that are the active output. A merely
     * [DeviceState.Unavailable] device may have its own volume commands; a driven device
     * uses its own; a device that is not the output would have its slider move someone
     * else's level.
     *
     * Checked on a NewPie 32: absolute volume (`mAvrcpAbsVolSupported: true`), and its
     * buttons move the phone's AVRCP volume `2 -> 25` and back.
     */
    fun ownsMediaVolume(card: DeviceCard): Boolean =
        card.address == activeAddress && card.state is DeviceState.NoControl

    /** Replaces one card by address, keeping the rest and the order. */
    fun with(address: String, state: DeviceState): Screen =
        copy(cards = cards.map { if (it.address == address) it.copy(state = state) else it })

    /** Puts the device's question on its card, or clears it with null. */
    fun asking(address: String, question: String?): Screen =
        copy(cards = cards.map { if (it.address == address) it.copy(asking = question) else it })

    /**
     * Attaches a device's settings, only to a [DeviceState.Ready] card: the read takes
     * seconds, and the device may have gone meanwhile.
     */
    fun withSettings(address: String, settings: Settings): Screen =
        copy(
            cards =
                cards.map {
                    if (it.address == address && it.state is DeviceState.Ready) {
                        it.copy(settings = settings)
                    } else {
                        it
                    }
                },
        )

    /** Takes the name the device reports. Separate from [with]: it comes from a different read. */
    fun renamed(address: String, name: String): Screen =
        copy(cards = cards.map { if (it.address == address) it.copy(name = name) else it })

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

/** How loudly a note should read. */
enum class NoteKind {
    /** True but unwelcome: the write went out and cannot be checked. */
    CAUTION,

    /** It did not work. */
    PROBLEM,
}

data class Note(
    val text: String,
    val kind: NoteKind,
)

/**
 * Why a card has no mode to show: a read that did not answer (retry) or a device
 * without noise cancelling (accept).
 */
enum class NoMode {
    /** A read exists and did not answer. Transient; retry. */
    UNANSWERED,

    /** The device has no noise cancelling. */
    NO_MODES,
}

/** Which [NoMode] applies, or null when there is a mode. */
fun noMode(driver: Driver, mode: AncMode?): NoMode? =
    when {
        mode != null -> null
        driver !is AncDriver -> NoMode.NO_MODES
        else -> NoMode.UNANSWERED
    }

/**
 * What to say after a write, or null when nothing needs saying. A confirmed write
 * needs no note (the selected chip shows it). `Unverifiable` never reads as success:
 * it is the JLab's normal case, where a nonexistent mode draws the same reply.
 *
 * [label] supplies the vendors' words, which stay in the UI.
 */
fun Confirmation<AncMode>.note(requested: AncMode, label: (AncMode) -> String): Note? =
    when (this) {
        is Confirmation.Confirmed -> {
            null
        }

        is Confirmation.Contradicted -> {
            Note("asked for ${label(requested)}, it reports ${label(actual)}", NoteKind.PROBLEM)
        }

        is Confirmation.Unverifiable -> {
            Note("${label(requested)} sent — this one cannot confirm it", NoteKind.CAUTION)
        }
    }

/** The mode to show after a set; known only when confirmed. */
fun Confirmation<AncMode>.resulting(requested: AncMode): AncMode? =
    when (this) {
        is Confirmation.Confirmed -> requested
        is Confirmation.Contradicted -> actual
        is Confirmation.Unverifiable -> null
    }

/**
 * What to say about a gesture write. A refusal that was restored is a CAUTION, not a
 * PROBLEM: the button still does what it did. [describe] renders an action.
 */
fun GestureWrite.note(describe: (GestureAction) -> String): Note? =
    when (this) {
        is GestureWrite.Took -> {
            null
        }

        is GestureWrite.RefusedAndRestored -> {
            Note(
                "this pair will not put ${describe(wanted)} there; " +
                    "it is back to ${describe(restored)}",
                NoteKind.CAUTION,
            )
        }

        is GestureWrite.RefusedAndLost -> {
            Note(
                "refused ${describe(wanted)} AND would not take ${describe(was)} back — " +
                    "that control is now unassigned",
                NoteKind.PROBLEM,
            )
        }

        GestureWrite.Unanswered -> {
            Note("no answer, so it is not known whether that control changed", NoteKind.PROBLEM)
        }
    }

/**
 * [note] for a setting that is not a mode. Separate because the wording differs: a
 * contradicted settings write means the device refused ([Writability.Refused]).
 * [describe] renders the value.
 */
fun <T> Confirmation<T>.settingNote(describe: (T) -> String): Note? =
    when (this) {
        is Confirmation.Confirmed -> {
            null
        }

        is Confirmation.Contradicted -> {
            Note("this pair refused that; it still reports ${describe(actual)}", NoteKind.PROBLEM)
        }

        is Confirmation.Unverifiable -> {
            Note("sent — this one cannot confirm it", NoteKind.CAUTION)
        }
    }
