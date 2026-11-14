package org.xinutec.volume.protocol

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the Mac answers, unless overridden. A LAN address, so it moves with the lease;
 * `:app` stores an override and offers it when this one stops working.
 */
const val THOTH_PORT = 8089

const val THOTH_DEFAULT_HOST = "192.168.1.81:$THOTH_PORT"

/** How much of the Mac is answering. */
enum class ThothReach {
    /** Asked, nothing back yet: first paint after the card appears. */
    LOOKING,

    /** Answering; the state below is current. */
    LIVE,

    /** Not answering: off this network, asleep, or the service is down. */
    AWAY,
}

/** An output device the Mac can play through. */
data class ThothDevice(
    val name: String,
    val uid: String,
    /** A Multi-Output group, not a speaker; never a left/right candidate. */
    val aggregate: Boolean,
)

/** A device the Mac can record from. */
data class ThothInputDevice(
    val name: String,
    val uid: String,
)

/**
 * The system default input and the pin on it. The pin exists because macOS points the
 * default input at whatever connects (a Bluetooth speaker's hands-free mic); the
 * server puts it back.
 */
data class ThothInput(
    val devices: List<ThothInputDevice>,
    /** UID of the live default, or null when there is none. */
    val current: String?,
    /** UID the server re-asserts, or null for no pin. */
    val pinned: String?,
)

/** Which call a pick of a new input device has to make. */
enum class InputPick {
    /** No pin standing: switch the default and leave policy alone. */
    SET,

    /**
     * A pin is set, so the pick must move it: setting the default while pinned is undone
     * by the server within a second or two.
     */
    REPIN,
}

/** The stereo pair: two speakers driven as one output. */
data class ThothPair(
    /** UID of the left speaker, or null when unset. */
    val left: String?,
    val right: String?,
    /** True = the pair is split L/R; false = both speakers play everything. */
    val stereo: Boolean,
    /** -1 hard left, 0 centre, +1 hard right. */
    val balance: Double,
    /** 0 to 1, the louder side's level. */
    val volume: Double,
    /** The Multi-Output group exists and is the thing being driven. */
    val active: Boolean,
)

/** An arcade cabinet's volume. */
data class ThothCabinet(
    val host: String,
    val status: CabinetStatus,
    /** 0 to 1; present only when there is a control to read. */
    val volume: Double?,
    /** The ALSA step behind [volume]. */
    val raw: Int?,
    /**
     * How many steps the cabinet's mixer has (a scale, not a limit), so [raw] reads as a
     * percentage.
     */
    val steps: Int?,
)

/** What a cabinet is doing. */
enum class CabinetStatus {
    ONLINE,

    /**
     * Up, but its softvol control does not exist yet (silent since boot), so there is no
     * level. It plays unattenuated until a level is set, which creates the control.
     */
    NO_CONTROL,

    OFFLINE,

    /** Reachable, but not in `known_hosts`: a key to check. */
    UNVERIFIED,

    /**
     * A status this app does not know. Not [OFFLINE], which would say the cabinet is off
     * when the app is out of date.
     */
    UNKNOWN,
    ;

    companion object {
        fun of(wire: String): CabinetStatus =
            when (wire) {
                "online" -> ONLINE
                "no-control" -> NO_CONTROL
                "offline" -> OFFLINE
                "unverified" -> UNVERIFIED
                else -> UNKNOWN
            }
    }
}

/**
 * The devices that can be a left or right: the pair's own Multi-Output group is in the
 * same list and cannot contain itself.
 */
fun List<ThothDevice>.speakers(): List<ThothDevice> = filter { !it.aggregate }

/** Up, and therefore settable. */
val ThothCabinet.reachable: Boolean
    get() = status == CabinetStatus.ONLINE || status == CabinetStatus.NO_CONTROL

/** The percentage to show. A cabinet with no control plays unattenuated, so 100. */
val ThothCabinet.percent: Int
    get() =
        when {
            status == CabinetStatus.ONLINE && volume != null -> (volume * 100).roundToInt()
            status == CabinetStatus.NO_CONTROL -> 100
            else -> 0
        }

/** What to say about a cabinet that has no slider, or null when it has one. */
val ThothCabinet.note: String?
    get() =
        when (status) {
            CabinetStatus.ONLINE -> null
            CabinetStatus.NO_CONTROL -> "silent since boot — set a level to fix one"
            CabinetStatus.OFFLINE -> "off"
            CabinetStatus.UNVERIFIED -> "host key not known"
            CabinetStatus.UNKNOWN -> "unrecognised status"
        }

/** 0 to 1 as a whole percentage. */
val ThothPair.volumePercent: Int
    get() = (volume * 100).roundToInt()

/** -1 to +1 as -100 to +100. */
val ThothPair.balancePercent: Int
    get() = (balance * 100).roundToInt()

/**
 * Balance from a coarse and a fine control, as -1 to +1. Two controls because the
 * useful range is a few percent around centre, too fine for a thumb on one ±100 slider.
 */
fun balanceOf(coarse: Int, fine: Int): Double = max(-1.0, min(1.0, (coarse + fine) / 100.0))

/** Which call a pick of a new input must make, given the pin. */
fun ThothInput.pickIs(): InputPick = if (pinned == null) InputPick.SET else InputPick.REPIN

/**
 * Everything the Mac card draws and every decision behind it, tested here without a
 * phone or network. `:app` only renders it, as with [Screen].
 */
data class ThothScreen(
    /** Where this was asked, so a failure message can name it. */
    val host: String,
    val reach: ThothReach,
    val pair: ThothPair?,
    /** Real speakers only; a group cannot contain itself. */
    val outputs: List<ThothDevice>,
    val input: ThothInput?,
    val cabinets: List<ThothCabinet>,
    /**
     * The last thing the server refused, in its own words, or null. Shown on screen so a
     * refusal does not look like a control that did nothing.
     */
    val refusal: String? = null,
) {
    /**
     * The line to show instead of controls, or null. [ThothReach.LIVE] with no pair
     * happens (the pair read can fail alone) and reads as away.
     */
    val trouble: String?
        get() =
            when {
                reach == ThothReach.LOOKING -> "Looking for the Mac at $host…"
                reach == ThothReach.AWAY -> "Not reachable at $host — off this network?"
                pair == null -> "Reached $host, but it did not describe its speakers"
                else -> null
            }

    /** Nothing came back, so nothing about the Mac is known. */
    val blank: Boolean
        get() = trouble != null

    companion object {
        fun looking(host: String) =
            ThothScreen(host, ThothReach.LOOKING, null, emptyList(), null, emptyList())

        fun away(host: String) =
            ThothScreen(host, ThothReach.AWAY, null, emptyList(), null, emptyList())
    }
}

/**
 * The screen after a failed poll. [reached]: the Mac answered with something this app
 * cannot read, which is not "off this network".
 */
fun ThothScreen.afterFailedPoll(reached: Boolean): ThothScreen =
    if (reached) copy(reach = ThothReach.LIVE, pair = null) else ThothScreen.away(host)
