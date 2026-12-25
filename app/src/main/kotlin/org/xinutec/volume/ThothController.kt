package org.xinutec.volume

import android.content.Context
import android.util.Log
import org.json.JSONException
import org.xinutec.volume.protocol.InputPick
import org.xinutec.volume.protocol.PairPatch
import org.xinutec.volume.protocol.THOTH_DEFAULT_HOST
import org.xinutec.volume.protocol.ThothClient
import org.xinutec.volume.protocol.ThothInput
import org.xinutec.volume.protocol.ThothReach
import org.xinutec.volume.protocol.ThothRefused
import org.xinutec.volume.protocol.ThothScreen
import org.xinutec.volume.protocol.afterFailedPoll
import org.xinutec.volume.protocol.pickIs
import org.xinutec.volume.protocol.speakers
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit.MILLISECONDS

/**
 * Log tag for the Mac link: requests, refusals, and why the card went blank.
 * `adb logcat -s VolumeThoth`.
 */
internal const val THOTH = "VolumeThoth"

/**
 * The Mac's audio, kept in step with the screen.
 *
 * Its own threads, not [Sessions.work]: that executor is single-threaded for the radio,
 * and one LE scan can hold it for 25 seconds.
 *
 * The server derives state from the hardware on every read, so changes made elsewhere
 * only show when re-read; hence a poll, whose answers are dropped while something is
 * being dragged.
 */
class ThothController(
    context: Context,
    private val onScreen: (ThothScreen) -> Unit,
) {
    private val prefs = context.getSharedPreferences("thoth", Context.MODE_PRIVATE)

    /** Owns the state and sends every change. */
    private val work = Executors.newSingleThreadScheduledExecutor()

    /**
     * Only reads, so that no change waits for one, and a thread for each kind: the Mac asks
     * the cabinets over SSH, and one that is off takes seconds to say so.
     */
    private val speakerReads = Executors.newSingleThreadScheduledExecutor()
    private val cabinetReads = Executors.newSingleThreadScheduledExecutor()
    private val client = ThothClient(ThothHttp { host })

    /** Where to look. Persisted across launches. */
    @Volatile
    var host: String = prefs.getString("host", null) ?: THOTH_DEFAULT_HOST
        private set

    private var screen = ThothScreen.looking(host)
    private var polls: List<ScheduledFuture<*>> = emptyList()

    /** Polls of the speakers that went unanswered in a row. Touched only on `work`. */
    private var missed = 0

    // Coalescing: one pending patch and one pending level per cabinet, flushed at most
    // every FLUSH_MS, so a drag is not a request per frame. Touched only on `work`.
    private var pending = PairPatch()
    private val pendingCabinets = mutableMapOf<String, Double>()
    private var flushDue = false
    private var inFlight = false
    private var lastActivity = 0L

    /** Follows the Mac while the screen is up. */
    fun start() {
        if (polls.isNotEmpty()) return
        work.execute { emit(screen.copy(host = host)) }
        polls =
            listOf(
                speakerReads.scheduleWithFixedDelay(::askSpeakers, 0, POLL_MS, MILLISECONDS),
                cabinetReads.scheduleWithFixedDelay(::askCabinets, 0, CABINETS_MS, MILLISECONDS),
            )
    }

    /** Off screen: stops polling. HTTP holds no link, so nothing to release. */
    fun stop() {
        polls.forEach { it.cancel(false) }
        polls = emptyList()
    }

    /** The screen is gone for good; what was already asked for still goes out. */
    fun close() {
        stop()
        speakerReads.shutdownNow()
        cabinetReads.shutdownNow()
        work.shutdown()
    }

    /** Asks now, without waiting for the next poll. */
    fun refresh() {
        speakerReads.execute(::askSpeakers)
        cabinetReads.execute(::askCabinets)
    }

    /** Points the card elsewhere and asks there now. */
    fun setHost(next: String) {
        val cleaned = next.trim().ifEmpty { THOTH_DEFAULT_HOST }
        host = cleaned
        prefs.edit().putString("host", cleaned).apply()
        work.execute { emit(ThothScreen.looking(cleaned)) }
        refresh()
    }

    // ---- reading -----------------------------------------------------------

    /**
     * The speakers first, and on screen as soon as they are known. What else the Mac has
     * comes after, and failing to read it says nothing about them.
     */
    private fun askSpeakers() {
        val from = host
        val pair =
            try {
                client.pair()
            } catch (e: ThothRefused) {
                return missed(from, e, reached = true)
            } catch (e: JSONException) {
                return missed(from, e, reached = true)
            } catch (e: Exception) {
                // Unroutable or timed out: the Mac did not answer.
                return missed(from, e, reached = false)
            }
        show(from) {
            missed = 0
            it.copy(reach = ThothReach.LIVE, pair = pair)
        }
        ask(from, client::input) { screen, input -> screen.copy(input = input) }
        ask(
            from,
            { client.devices().speakers() },
        ) { screen, outputs -> screen.copy(outputs = outputs) }
    }

    private fun askCabinets() =
        ask(host, client::cabinets) { screen, cabinets -> screen.copy(cabinets = cabinets) }

    private fun <T> ask(from: String, read: () -> T, put: (ThothScreen, T) -> ThothScreen) {
        val got =
            try {
                read()
            } catch (e: Exception) {
                Log.i(THOTH, "read $from: $e")
                return
            }
        show(from) { put(it, got) }
    }

    /**
     * Puts a reading on the screen, unless the card now points elsewhere or an edit is
     * pending, in flight, or under 2.5 s old: the reading can be from before the edit, and
     * would pull the thumb back.
     */
    private fun show(from: String, change: (ThothScreen) -> ThothScreen) =
        work.execute { if (from == host && idle()) emit(change(screen)) }

    /** One unanswered poll is a busy Mac or a slow Wi-Fi; two in a row is a Mac that is not there. */
    private fun missed(from: String, why: Exception, reached: Boolean) {
        Log.i(THOTH, "poll $from: $why")
        show(from) {
            missed++
            if (it.reach == ThothReach.LIVE && missed < 2) it else it.afterFailedPoll(reached)
        }
    }

    // ---- writing -----------------------------------------------------------

    /** Queue a pair change; sent within [FLUSH_MS]. */
    fun push(patch: PairPatch) =
        work.execute {
            pending = pending.and(patch)
            lastActivity = System.currentTimeMillis()
            scheduleFlush()
        }

    /** Queue a cabinet level; sent within [FLUSH_MS]. */
    fun pushCabinet(cabinet: String, volume: Double) =
        work.execute {
            pendingCabinets[cabinet] = volume
            lastActivity = System.currentTimeMillis()
            scheduleFlush()
        }

    private fun scheduleFlush() {
        if (flushDue) return
        flushDue = true
        work.schedule(::flush, FLUSH_MS, MILLISECONDS)
    }

    private fun flush() {
        flushDue = false
        val patch = pending
        val cabinets = pendingCabinets.toMap()
        pending = PairPatch()
        pendingCabinets.clear()
        if (patch.empty && cabinets.isEmpty()) return
        inFlight = true
        try {
            if (!patch.empty) {
                val next = client.setPair(patch)
                // Adopt the reply for a structural change (speaker, stereo), which should show at
                // once; drop it for a level, where it would reset a drag in progress. The poll
                // re-reads levels after the drag.
                if (patch.left != null || patch.right != null || patch.stereo != null) {
                    emit(screen.copy(pair = next, refusal = null))
                } else if (screen.refusal != null) {
                    emit(screen.copy(refusal = null))
                }
            }
            for ((cabinet, volume) in cabinets) client.setCabinet(cabinet, volume)
        } catch (e: ThothRefused) {
            // Reached, and refused with a reason meant to be shown.
            Log.i(THOTH, "refused: ${e.status} ${e.reason}")
            emit(screen.copy(refusal = e.reason))
        } catch (e: Exception) {
            Log.i(THOTH, "write $host: ${e.javaClass.simpleName}: ${e.message}")
            emit(screen.copy(refusal = "Not sent: the Mac did not answer"))
        } finally {
            inFlight = false
            lastActivity = System.currentTimeMillis()
        }
    }

    /**
     * Re-locks the two speakers' clocks. Immediate. A failure goes on the card: drift is
     * hard to hear, so a silent failure would look like success.
     */
    fun recalibrate() =
        work.execute {
            try {
                emit(screen.copy(pair = client.recalibrate(), refusal = null))
            } catch (e: Exception) {
                Log.i(THOTH, "recalibrate: ${e.message}")
                emit(screen.copy(refusal = "Re-sync failed"))
            }
            lastActivity = System.currentTimeMillis()
        }

    /**
     * Chooses the default input. [pickIs] decides which call: with a pin set, a plain
     * switch is undone by the server, so the pin is moved instead.
     */
    fun chooseInput(uid: String) =
        write { input ->
            when (input.pickIs()) {
                InputPick.SET -> client.setInput(uid)
                InputPick.REPIN -> client.setInputPin(uid)
            }
        }

    /** Pins the live default, or clears the pin. */
    fun pinInput(on: Boolean) =
        write { input -> client.setInputPin(if (on) input.current else null) }

    private fun write(call: (ThothInput) -> ThothInput) =
        work.execute {
            val input = screen.input ?: return@execute
            try {
                emit(screen.copy(input = call(input), refusal = null))
            } catch (e: ThothRefused) {
                emit(screen.copy(refusal = e.reason))
            } catch (e: Exception) {
                Log.i(THOTH, "input: ${e.message}")
            }
            lastActivity = System.currentTimeMillis()
        }

    // ---- plumbing ----------------------------------------------------------

    /** No edit pending, in flight, or just finished. */
    private fun idle(): Boolean =
        pending.empty &&
            pendingCabinets.isEmpty() &&
            !inFlight &&
            System.currentTimeMillis() - lastActivity >= QUIET_MS

    private fun emit(next: ThothScreen) {
        screen = next
        onScreen(next)
    }

    private companion object {
        const val POLL_MS = 3_000L
        const val CABINETS_MS = 5_000L
        const val FLUSH_MS = 80L
        const val QUIET_MS = 2_500L
    }
}
