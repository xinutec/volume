package org.xinutec.volume.protocol

/**
 * The ANC modes the app asks for, in the same words on every headphone. Not a superset
 * of every vendor's vocabulary: [AncDriver.modes] says which of these a device has,
 * and anything finer (Bose levels and slots, Sony ambient steps) stays in its driver.
 */
enum class AncMode {
    /** Noise cancelling and ambient pass-through both off. */
    OFF,

    /** Noise cancelling on. */
    ANC,

    /**
     * Noise cancelling on, at a lower strength than [ANC]. Not a kind of [AMBIENT]:
     * nothing is passed through. The QC35's "Low" (Bose: "fine-tuned for audio listening
     * in quieter or windy environments").
     */
    ANC_LOW,

    /** Outside sound passed through. */
    AMBIENT,

    /** Voice-focused pass-through. JBL only. */
    TALK_THRU,
}

/**
 * A frame that may be sent. The constructor is internal to `:protocol`, so bytes
 * become sendable only through a builder here (frames captured from vendor apps and
 * reviewed) or through [Hazards.admit], the probe's checked path. Outside this module,
 * `exchange(myBytes)` does not compile. A value class, so it costs nothing at runtime.
 */
@JvmInline
value class OutFrame internal constructor(
    val bytes: ByteArray,
) {
    override fun toString(): String = bytes.joinToString(" ") { "%02x".format(it) }
}

/**
 * A byte channel to one headphone, already open. One instance is one connection: the
 * Bose ANC write is a Start-then-edit transaction, and Sony answers `GET_PARAM` only
 * in a session whose frames are acked; neither works with a fresh socket per packet.
 */
interface Transport {
    /**
     * Writes [packet] and returns what arrived in the reply window.
     *
     * [done] ends the window as soon as what has arrived holds the answer. Without it the
     * window lasts until the device has gone quiet, which costs 400 to 500 ms on every read.
     *
     * [acksFor] acks each frame while the window is still open. The XM4 is stop-and-wait: it
     * holds its next DATA frame until the current one is acked. Acking after the window means
     * one that starts with a volunteered frame holds only that frame, and the session stays
     * one behind. It gets everything received so far and returns one ack per frame, in order;
     * the transport sends the ones it has not sent yet.
     */
    fun exchange(
        packet: OutFrame,
        acksFor: (ByteArray) -> List<OutFrame> = { emptyList() },
        done: (ByteArray) -> Boolean = { false },
    ): ByteArray

    /** Writes [packet] without waiting, for protocol acks, which draw no reply. */
    fun send(packet: OutFrame)

    /**
     * Reads without sending, for frames that were volunteered or arrived late: a
     * notification in a reply window pushes the real answer into the next one.
     *
     * Empty when nothing arrived, an ordinary outcome: callers bound their own retries.
     */
    fun receive(): ByteArray
}

/** A device this app can drive, whatever it has. */
interface Driver {
    /**
     * Opens the conversation, once per [Transport]. Some protocols answer nothing until
     * a session is established (the Sony returns a bare ACK to reads on a fresh link).
     */
    fun prepare(t: Transport) {}

    /**
     * The name the device holds, or null. Usually better than Android's bonded name,
     * which can be a truncated LE advertisement name.
     */
    fun name(t: Transport): String? = null
}

/**
 * A driver's modes and their wire bytes, in one place, so [AncDriver.modes] cannot
 * offer a mode that read and write do not both know.
 */
class ModeTable(
    private val device: String,
    vararg wire: Pair<AncMode, Int>,
) {
    private val byMode = wire.associate { (mode, byte) -> mode to byte.toByte() }

    init {
        require(byMode.size == wire.size) { "$device: a mode appears twice" }
        require(byMode.values.toSet().size == byMode.size) { "$device: two modes share a byte" }
    }

    val modes: Set<AncMode> = byMode.keys

    /** The mode [byte] means, or null. */
    fun mode(byte: Byte?): AncMode? = byMode.entries.firstOrNull { it.value == byte }?.key

    /** Refuses a mode the device lacks, before any frame exists. */
    fun byte(mode: AncMode): Byte =
        byMode[mode] ?: throw IllegalArgumentException("$device has no $mode")
}

/** One headphone family's ANC control, in terms of [AncMode]. */
interface AncDriver : Driver {
    /** The subset of [AncMode] this device implements. */
    val modes: Set<AncMode>

    /**
     * Whether the device names its own modes, so [modes] is the wrong thing to show (the
     * QC45: Quiet, Aware, Home, Commute; [read] would call Commute "Ambient"). The driver
     * still accepts [AncMode] writes for the two ends, so [modes] is not empty.
     */
    val namesOwnModes: Boolean
        get() = false

    /** The [AncMode] chips to show: none when the device names its own modes. */
    fun offeredModes(): List<AncMode> = if (namesOwnModes) emptyList() else modes.toList()

    /**
     * The mode the device reports, or null when no read is known for it. A real state,
     * not a failure; the screen must not spin on it. No current device is in it.
     */
    fun read(t: Transport): AncMode?

    /** Sends the mode. Whether it took is [set]'s job, never the reply's. */
    fun write(t: Transport, mode: AncMode)
}

/**
 * What a checked write found. Generic because every setting has the same three
 * outcomes. Every caller-facing write is a `set*` returning one of these; a driver's
 * `write*` only decodes a reply, and which reply counts as evidence is decided in the
 * driver.
 */
sealed interface Confirmation<out T> {
    /** The device read back as asked. */
    data object Confirmed : Confirmation<Nothing>

    /** It read back as [actual], so the write did not take. */
    data class Contradicted<T>(
        val actual: T,
    ) : Confirmation<T>

    /**
     * Nothing could be read back, so the write cannot be checked. Never render as
     * success: the JLab answers a nonexistent mode with the same `47` as a real one.
     */
    data object Unverifiable : Confirmation<Nothing>
}

/** What a read-back says about a write of [want]; a mismatch carries what was read. */
fun <T : Any> confirm(want: T, after: T?): Confirmation<T> =
    when (after) {
        null -> Confirmation.Unverifiable
        want -> Confirmation.Confirmed
        else -> Confirmation.Contradicted(after)
    }

/** [confirm] for a read-back judged by [took] rather than compared. */
fun <T : Any> confirmBy(after: T?, took: (T) -> Boolean): Confirmation<T> =
    when {
        after == null -> Confirmation.Unverifiable
        took(after) -> Confirmation.Confirmed
        else -> Confirmation.Contradicted(after)
    }

/**
 * Writes, reads back, and reports which happened. A reply is not a confirmation:
 * the JLab acks nonexistent modes, and Bose echoes the unchanged state when a
 * transactional write lacks its opening packet.
 */
fun AncDriver.set(t: Transport, mode: AncMode): Confirmation<AncMode> {
    require(mode in modes) { "$mode is not one of $modes" }
    write(t, mode)
    return confirm(mode, read(t))
}
