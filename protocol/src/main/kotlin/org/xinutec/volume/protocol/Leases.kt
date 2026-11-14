package org.xinutec.volume.protocol

/**
 * How long to keep a headphone's control channel open after use. Each held channel is
 * a live radio link, so a session is leased: held while plausibly still in use, then
 * released. Generous, because reopening costs a second on RFCOMM and much more after an
 * LE scan, and nothing else needs the channel.
 *
 * Here and pure because work in flight must never be swept however long it runs:
 * [begin]/[end] bracket it, and an address between them never expires.
 */
class Leases(
    private val idleMs: Long,
) {
    private val idleSince = mutableMapOf<String, Long>()
    private val working = mutableSetOf<String>()

    /** Work is starting on [address]; it cannot expire until [end]. */
    fun begin(address: String) {
        working += address
        idleSince -= address
    }

    /** Work has finished; the idle clock starts now. */
    fun end(address: String, now: Long) {
        working -= address
        idleSince[address] = now
    }

    /**
     * Addresses whose lease ran out, never one between [begin] and [end]: closing mid-
     * exchange would look like the device misbehaving.
     */
    fun expired(now: Long): Set<String> =
        idleSince
            .filterKeys { it !in working }
            .filterValues { now - it >= idleMs }
            .keys
            .toSet()

    /** Forgets [address]: it disconnected, or was closed here. */
    fun forget(address: String) {
        working -= address
        idleSince -= address
    }

    /** Whether anything is held, so a sweep can stop rescheduling. */
    fun idle(): Boolean = idleSince.isEmpty() && working.isEmpty()
}
