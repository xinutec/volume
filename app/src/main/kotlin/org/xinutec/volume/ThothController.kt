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
import java.util.concurrent.TimeUnit

/**
 * Log tag for the Mac link: requests, refusals, and why the card went blank.
 * `adb logcat -s VolumeThoth`.
 */
internal const val THOTH = "VolumeThoth"

/**
 * The Mac's audio, kept in step with the screen.
 *
 * Its own thread, not [Sessions.work]: that executor is single-threaded for the radio,
 * and one LE scan can hold it for 25 seconds.
 *
 * The server derives state from the hardware on every read, so changes made elsewhere
 * only show when re-read; hence a poll, paused while something is being dragged.
 */
class ThothController(
    context: Context,
    private val onScreen: (ThothScreen) -> Unit,
) {
    private val prefs = context.getSharedPreferences("thoth", Context.MODE_PRIVATE)
    private val work = Executors.newSingleThreadScheduledExecutor()
    private val client = ThothClient(ThothHttp { host })

    /** Where to look. Persisted across launches. */
    @Volatile
    var host: String = prefs.getString("host", null) ?: THOTH_DEFAULT_HOST
        private set

    private var screen = ThothScreen.looking(host)
    private var poller: ScheduledFuture<*>? = null
    private var ticks = 0L

    // Coalescing: one pending patch and one pending level per cabinet, flushed at most
    // every FLUSH_MS, so a drag is not a request per frame. Touched only on `work`.
    private var pending = PairPatch()
    private val pendingCabinets = mutableMapOf<String, Double>()
    private var flushDue = false
    private var inFlight = false
    private var lastActivity = 0L

    /**
     * Follows the Mac while the screen is up. The first emit is queued on `work`, not run
     * here on the UI thread: `screen` is otherwise only touched from `work`.
     */
    fun start() {
        if (poller != null) return
        work.execute { emit(screen.copy(host = host)) }
        poller = work.scheduleWithFixedDelay(::tick, 0, POLL_MS, TimeUnit.MILLISECONDS)
    }

    /** Off screen: stops polling. HTTP holds no link, so nothing to release. */
    fun stop() {
        poller?.cancel(false)
        poller = null
    }

    /** Points the card elsewhere and polls there now. */
    fun setHost(next: String) {
        val cleaned = next.trim().ifEmpty { THOTH_DEFAULT_HOST }
        host = cleaned
        prefs.edit().putString("host", cleaned).apply()
        work.execute {
            screen = ThothScreen.looking(cleaned)
            emit(screen)
            tick()
        }
    }

    // ---- reading -----------------------------------------------------------

    /**
     * One poll, skipped while an edit is pending, in flight, or under 2.5 s old: an
     * overlapping poll returns the level from before the last write and pulls the thumb
     * back.
     */
    private fun tick() {
        if (!idle()) return
        val n = ticks++
        try {
            val pair = client.pair()
            val cabinets = client.cabinets()
            // Read every tick: the pin, System Settings or a Bluetooth mic can change it.
            val input = client.input()
            // Outputs rarely change, so they are read a quarter as often.
            val outputs =
                if (n % DEVICES_EVERY == 0L || screen.outputs.isEmpty()) {
                    client.devices().speakers()
                } else {
                    screen.outputs
                }
            emit(
                ThothScreen(
                    host = host,
                    reach = ThothReach.LIVE,
                    pair = pair,
                    outputs = outputs,
                    input = input,
                    cabinets = cabinets,
                    refusal = screen.refusal,
                ),
            )
        } catch (e: ThothRefused) {
            pollFailed(e, reached = true)
        } catch (e: JSONException) {
            pollFailed(e, reached = true)
        } catch (e: Exception) {
            // Unroutable or timed out: the Mac did not answer.
            pollFailed(e, reached = false)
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
        work.schedule(::flush, FLUSH_MS, TimeUnit.MILLISECONDS)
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
            emit(screen.copy(refusal = "Not sent — ${e.message ?: e.javaClass.simpleName}"))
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
                emit(screen.copy(refusal = "Re-sync failed — ${e.message}"))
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

    /** A refusal or an unreadable body means the Mac answered, so not "away". */
    private fun pollFailed(e: Exception, reached: Boolean) {
        Log.i(THOTH, "poll $host: ${e.javaClass.simpleName}: ${e.message}")
        emit(screen.afterFailedPoll(reached))
    }

    private fun emit(next: ThothScreen) {
        screen = next
        onScreen(next)
    }

    private companion object {
        const val POLL_MS = 3_000L
        const val FLUSH_MS = 80L
        const val QUIET_MS = 2_500L
        const val DEVICES_EVERY = 4L
    }
}
