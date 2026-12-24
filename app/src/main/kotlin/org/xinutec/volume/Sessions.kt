package org.xinutec.volume

import android.util.Log
import org.xinutec.volume.protocol.Leases
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The process's control channels, with one owner because there is one radio. The app,
 * tile and widget share it: a second control channel to a device fails (`GATT would not
 * open`).
 *
 * In split screen both halves stay resumed, so `onStop` never fires; the lease sweep is
 * what releases then.
 *
 * One thread, because concurrent connects contend for the radio and fail in ways that
 * look like protocol faults.
 */
object Sessions {
    /**
     * How long a channel stays open after its last use. A backstop; [releaseAll] on
     * background is the main mechanism. Long, since reopening costs a second on RFCOMM and
     * more after an LE scan.
     */
    private const val IDLE_MS = 120_000L

    val work: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    private val open = ConcurrentHashMap<String, Session>()
    private val leases = Leases(IDLE_MS)

    init {
        work.scheduleWithFixedDelay(::sweep, IDLE_MS, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    /**
     * Listeners told when a device's mode was changed elsewhere (the tile and the screen
     * share sessions). A notification, not a poll: nothing re-reads a device nobody is
     * looking at.
     */
    private val watchers = CopyOnWriteArrayList<(String) -> Unit>()

    fun watch(f: (String) -> Unit) {
        watchers += f
    }

    fun unwatch(f: (String) -> Unit) {
        watchers -= f
    }

    /** Something changed [address]; tells whoever shows it. */
    fun changed(address: String) =
        watchers.forEach { watcher ->
            runCatching { watcher(address) }
                .onFailure { Log.w(LIVE, "a watcher of $address failed", it) }
        }

    fun existing(address: String): Session? = open[address]

    fun remember(address: String, session: Session) {
        open[address] = session
    }

    fun held(): Set<String> = open.keys.toSet()

    /**
     * Runs [body] with [address]'s lease held, and releases it however it ends: in-flight
     * work never expires, so a missed release would hold the channel until the process
     * dies. Not reentrant.
     */
    fun <T> holding(address: String, body: () -> T): T {
        leases.begin(address)
        try {
            return body()
        } finally {
            // `containsKey`, not `in`: on a ConcurrentHashMap `in` is `containsValue` (KT-18053).
            if (open.containsKey(address)) {
                leases.end(address, System.currentTimeMillis())
            } else {
                leases.forget(address)
            }
        }
    }

    fun drop(address: String) {
        leases.forget(address)
        open.remove(address)?.let { val _ = runCatching { it.close() } }
    }

    /** Releases everything now; nothing is on screen. */
    fun releaseAll() =
        work.execute {
            if (open.isEmpty()) return@execute
            Log.i(LIVE, "releasing all: ${open.keys.joinToString()}")
            open.keys.toList().forEach(::drop)
        }

    private fun sweep() {
        // Already on the work thread.
        val due = leases.expired(System.currentTimeMillis())
        if (due.isEmpty()) return
        Log.i(LIVE, "lease expired, releasing: ${due.joinToString()}")
        due.forEach(::drop)
    }
}
