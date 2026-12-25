package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.util.Log
import org.xinutec.volume.protocol.AncDriver
import org.xinutec.volume.protocol.OneButton
import org.xinutec.volume.protocol.Registry
import org.xinutec.volume.protocol.resulting
import org.xinutec.volume.protocol.set
import java.util.concurrent.ScheduledExecutorService

/**
 * One control, one tap: shared by the Quick Settings tile and the home-screen widget,
 * so they cannot drift in which device they write to.
 *
 * Everything here blocks; never call it on the main thread: [Connected.addresses] waits
 * for `getProfileProxy`'s callback, which is delivered on the main thread, so it would
 * time out and report nothing connected. Use [work].
 */
object Tap {
    /**
     * [Sessions]'s thread: with a separate executor, the screen's read and the tile's write
     * interleave frames on one channel and replies attach to the wrong request.
     */
    val work: ScheduledExecutorService get() = Sessions.work

    /** What a surface should say; never more than was read. */
    data class State(
        val available: Boolean,
        val label: String,
        val detail: String?,
    )

    /** Who is here, without opening a control channel. */
    fun load(context: Context): State {
        val adapter =
            context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return State(false, "Volume", "No Bluetooth")
        if (!adapter.isEnabled) return State(false, "Volume", "Bluetooth off")
        val here = drivable(context, adapter)
        val target = OneButton.target(here.map { it.first }, Active.address(context))
        return when {
            here.isEmpty() -> State(false, "Volume", "Nothing connected")

            // Refuses rather than guesses: writing to the pair not in your ears would also report
            // success.
            target == null -> State(false, "Volume", "Two connected: open the app")

            else -> State(true, here.first { it.first == target }.second, "Tap to change")
        }
    }

    /**
     * Opens, reads, moves to the next mode, and reports what the device says.
     */
    fun next(context: Context): State {
        val adapter =
            context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return State(false, "Volume", "No Bluetooth")
        val here = drivable(context, adapter)
        val target =
            OneButton.target(here.map { it.first }, Active.address(context))
                ?: return load(context)
        return Sessions.holding(target) { drive(context, adapter, target) }
    }

    /**
     * Reuses the process's session, never opens a second: a headphone accepts one control
     * channel.
     */
    private fun drive(
        context: Context,
        adapter: android.bluetooth.BluetoothAdapter,
        target: String,
    ): State {
        Sessions.existing(target)?.let { return exchange(target, it) }
        val device =
            adapter.bondedDevices.orEmpty().firstOrNull { it.address == target }
                ?: return State(false, "Volume", "No longer paired")
        val uuids =
            device.uuids
                ?.map { it.uuid.toString() }
                ?.toSet()
                .orEmpty()
        var why = NoLink.REFUSED
        val session =
            Control.connect(
                context,
                adapter,
                device,
                device.name.orEmpty(),
                uuids,
                resolveLe = { _, advertises ->
                    Scan.find(adapter, advertises, 25_000)?.device
                },
                onNote = { Log.i(LIVE, "$target: $it") },
                onFail = { why = it },
            ) ?: return State(false, device.name ?: "Volume", why.say)
        // Handed to [Sessions], not closed: the screen may want it, and its lease decides.
        Sessions.remember(target, session)
        return exchange(target, session)
    }

    private fun exchange(target: String, s: Session): State {
        val driver =
            s.headphones.driver as? AncDriver
                ?: return State(false, s.headphones.model, "No noise cancelling")
        val current = runCatching { driver.read(s.transport) }.getOrNull()
        val to = OneButton.next(driver.modes.toList(), current)
        val confirmation = runCatching { driver.set(s.transport, to) }.getOrNull()
        Log.i(LIVE, "tap: $target $current -> $to ($confirmation)")
        // Tell the screen, which shares the session but would show the mode it last read.
        Sessions.changed(target)
        return State(
            available = true,
            label = s.headphones.model,
            // Says only what was confirmed: an unconfirmable write shows "sent".
            detail = confirmation?.resulting(to)?.let(::label) ?: "${label(to)} sent",
        )
    }

    /** Bonded, connected and drivable: address to name. */
    private fun drivable(context: Context, adapter: BluetoothAdapter): List<Pair<String, String>> {
        val here = Connected.addresses(context, adapter)
        return try {
            adapter.bondedDevices
                .orEmpty()
                .filter { it.address in here }
                .filter { d ->
                    val uuids =
                        d.uuids
                            ?.map { it.uuid.toString() }
                            ?.toSet()
                            .orEmpty()
                    Registry.drivable(d.name.orEmpty(), uuids, d.bluetoothClass?.deviceClass ?: 0)
                }.map { it.address to (it.name ?: it.address) }
        } catch (expected: SecurityException) {
            emptyList()
        }
    }
}
