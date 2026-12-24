package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import org.xinutec.volume.protocol.OutFrame
import org.xinutec.volume.protocol.Transport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * RFCOMM: Bose, Sony and the JLab. Holds its connection open for its whole life, as
 * [GattTransport] does, as a [Transport] must: Bose writes and Sony reads need one
 * connection.
 */
class RfcommTransport private constructor(
    private val socket: BluetoothSocket,
    private val perMs: Long,
    private val quietMs: Long,
    /**
     * When the protocol says the exchange is finished, so the read stops without waiting
     * out [quietMs]. Null for channels with no such rule (the Sony's exchanges are a
     * session, not request/reply).
     */
    private var finished: ((sent: ByteArray, got: ByteArray) -> Boolean)? = null,
) : Link {
    companion object {
        /**
         * Opens [uuid] on [device] and drains what it volunteers on connect; otherwise the
         * greeting comes back as the answer to the first request.
         */
        fun open(
            adapter: BluetoothAdapter,
            device: BluetoothDevice,
            uuid: UUID,
            perMs: Long = 1500,
            quietMs: Long = 400,
            finished: ((sent: ByteArray, got: ByteArray) -> Boolean)? = null,
        ): RfcommTransport? {
            val _ = runCatching { adapter.cancelDiscovery() }
            for (secure in listOf(true, false)) {
                val s =
                    runCatching {
                        if (secure) {
                            device.createRfcommSocketToServiceRecord(uuid)
                        } else {
                            device.createInsecureRfcommSocketToServiceRecord(uuid)
                        }
                    }.getOrNull() ?: continue
                if (runCatching { s.connect() }.isSuccess) {
                    val t = RfcommTransport(s, perMs, quietMs, finished)
                    t.readFor(700, 300)
                    return t
                }
                val _ = runCatching { s.close() }
            }
            return null
        }
    }

    override fun exchange(packet: OutFrame): ByteArray {
        send(packet)
        val done = finished
        // Checked after every chunk: the terminator can arrive with the frames before it.
        return window(perMs, quietMs, ::chunk) { got -> done != null && done(packet.bytes, got) }
    }

    /**
     * Sending an ack restarts the quiet timer: a stop-and-wait device sends its next frame
     * right after.
     */
    override fun exchange(packet: OutFrame, acksFor: (ByteArray) -> List<OutFrame>): ByteArray {
        send(packet)
        return window(perMs, quietMs, ::chunk, acking(acksFor, ::send))
    }

    /**
     * Adopts a terminator after the device is identified. A renamed device is identified by
     * asking it, so the socket opens before the rule can be chosen.
     */
    fun endsWith(f: (sent: ByteArray, got: ByteArray) -> Boolean) {
        finished = f
    }

    override fun send(packet: OutFrame) {
        socket.outputStream.write(packet.bytes)
        socket.outputStream.flush()
    }

    /**
     * A shorter window than [exchange]: nothing was sent, so this only asks whether the
     * device has said anything since.
     */
    override fun receive(): ByteArray = readFor(perMs / 3, quietMs)

    override fun close() {
        val _ = runCatching { socket.close() }
    }

    private fun readFor(totalMs: Long, quietMs: Long): ByteArray = window(totalMs, quietMs, ::chunk)

    private val buf = ByteArray(4096)

    /**
     * Whatever arrives within [waitMs], or null. Polls: a blocking read on a BT socket
     * cannot be interrupted.
     */
    private fun chunk(waitMs: Long): ByteArray? {
        val input = socket.inputStream
        val until = System.nanoTime() + waitMs * 1_000_000
        while (true) {
            val n = if (input.available() > 0) input.read(buf) else 0
            if (n > 0) return buf.copyOf(n)
            if (System.nanoTime() >= until) return null
            Thread.sleep(20)
        }
    }
}

/**
 * GATT: the JBL, the only device here not on RFCOMM. Reached at a scanned address with
 * `autoConnect = false` ([connect]). The probe ([Gatt]) uses it too.
 */
class GattTransport private constructor(
    private val gatt: BluetoothGatt,
    private val writeChar: BluetoothGattCharacteristic,
    private val notifications: LinkedBlockingQueue<ByteArray>,
    private val writes: WriteAcks,
    private val perMs: Long,
    private val quietMs: Long,
) : Link {
    /** The outcome of the write in flight, from the GATT callback. */
    internal class WriteAcks {
        @Volatile private var pending = CountDownLatch(0)

        @Volatile var status = BluetoothGatt.GATT_SUCCESS
            private set

        @Volatile var dropped = false
            private set

        fun arm() {
            status = BluetoothGatt.GATT_SUCCESS
            pending = CountDownLatch(1)
        }

        fun written(s: Int) {
            status = s
            pending.countDown()
        }

        fun drop() {
            dropped = true
            pending.countDown()
        }

        fun await(ms: Long) = pending.await(ms, TimeUnit.MILLISECONDS)
    }

    /** Every callback on one link, as latches a blocking caller waits on. */
    internal class Callbacks : BluetoothGattCallback() {
        val notifications = LinkedBlockingQueue<ByteArray>()
        val writes = WriteAcks()

        @Volatile private var step = CountDownLatch(1)

        @Volatile var lastStatus = BluetoothGatt.GATT_SUCCESS
            private set

        @Volatile var dead = false
            private set

        /** Expects the next step's callback. */
        fun arm() {
            step = CountDownLatch(1)
        }

        fun await(ms: Long) = step.await(ms, TimeUnit.MILLISECONDS)

        private fun done(status: Int) {
            lastStatus = status
            step.countDown()
        }

        override fun onConnectionStateChange(g: BluetoothGatt, s: Int, new: Int) {
            if (new != BluetoothProfile.STATE_CONNECTED) {
                // Release waiters, or a dropped link hangs every remaining call for the full step
                // timeout.
                dead = true
                writes.drop()
            }
            done(s)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, s: Int) = done(s)

        override fun onMtuChanged(g: BluetoothGatt, m: Int, s: Int) = done(s)

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, s: Int) =
            done(s)

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            s: Int,
        ) = writes.written(s)

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            notifications.offer(value)
        }
    }

    /**
     * An LE link with services discovered and no channel bound: what the probe maps and [subscribe]
     * uses.
     */
    class Connection internal constructor(
        private val gatt: BluetoothGatt,
        private val cb: Callbacks,
    ) {
        val services: List<BluetoothGattService> get() = gatt.services

        /**
         * Subscribes to [notify] and writes via [write], both on [service]. Closes the link on
         * failure, naming the step.
         */
        fun subscribe(
            service: UUID,
            write: UUID,
            notify: UUID,
            perMs: Long = 1500,
            quietMs: Long = 500,
        ): GattStep<GattTransport> {
            fun fail(why: String): GattStep<GattTransport> {
                close()
                return GattStep.Failed(why)
            }
            val svc =
                gatt.getService(service)
                    ?: return fail(
                        "service $service not on this device — " +
                            services.joinToString { it.uuid.toString() },
                    )
            val w = svc.getCharacteristic(write) ?: return fail("no write characteristic $write")
            val n = svc.getCharacteristic(notify) ?: return fail("no notify characteristic $notify")
            // Both halves: local routing, then the descriptor write to the peer. The first alone
            // succeeds and delivers nothing.
            if (!gatt.setCharacteristicNotification(n, true)) {
                return fail("setCharacteristicNotification refused")
            }
            val ccc = n.getDescriptor(CCC) ?: return fail("notify char has no CCC descriptor")
            cb.arm()
            gatt.writeDescriptor(ccc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            if (!cb.await(STEP_MS)) return fail("CCC write timed out")
            val t = GattTransport(gatt, w, cb.notifications, cb.writes, perMs, quietMs)
            // Drain what the device volunteers on subscribe, before the first request.
            t.collect(700, 300)
            return GattStep.Done(t)
        }

        fun close() {
            val _ =
                runCatching {
                    gatt.disconnect()
                    gatt.close()
                }
        }
    }

    companion object {
        private val CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val STEP_MS = 10_000L

        /**
         * Connects [device] over LE and discovers its services. [device] should come from
         * [Scan], with [autoConnect] false: a rotating address never reappears, so an
         * accept-list wait times out (JBL: `true` fails with status 135 after 45 s, `false`
         * connects in about a second).
         */
        fun connect(
            context: Context,
            device: BluetoothDevice,
            autoConnect: Boolean = false,
            connectMs: Long = 20_000,
        ): GattStep<Connection> {
            val cb = Callbacks()
            val g =
                try {
                    device.connectGatt(context, autoConnect, cb, BluetoothDevice.TRANSPORT_LE)
                } catch (e: SecurityException) {
                    return GattStep.Failed("BLUETOOTH_CONNECT not granted: ${e.message}")
                } ?: return GattStep.Failed("connectGatt returned null")
            val c = Connection(g, cb)
            if (!cb.await(connectMs) || cb.dead) {
                c.close()
                return GattStep.Failed(
                    "no LE connection to ${device.address} in ${connectMs}ms (status ${cb.lastStatus})",
                )
            }
            // Before discovery: the default 23-byte MTU truncates longer replies.
            cb.arm()
            g.requestMtu(517)
            cb.await(STEP_MS)
            cb.arm()
            if (!g.discoverServices()) {
                c.close()
                return GattStep.Failed("discoverServices refused")
            }
            if (!cb.await(STEP_MS)) {
                c.close()
                return GattStep.Failed("service discovery timed out")
            }
            return GattStep.Done(c)
        }

        /** [connect], then [Connection.subscribe]: the transport a session uses. */
        fun open(
            context: Context,
            device: BluetoothDevice,
            service: UUID,
            write: UUID,
            notify: UUID,
        ): GattStep<GattTransport> =
            when (val c = connect(context, device)) {
                is GattStep.Failed -> c
                is GattStep.Done -> c.value.subscribe(service, write, notify)
            }
    }

    /** Whether the link has gone, so a caller can stop. */
    val down: Boolean get() = writes.dropped

    override fun exchange(packet: OutFrame): ByteArray {
        // Drop anything already queued: it arrived before this request, so it is an
        // unsolicited status frame, not the reply. Otherwise the reply is one frame behind
        // (a read after an ANC write reported the previous state).
        notifications.clear()
        send(packet)
        return collect(perMs, quietMs)
    }

    /**
     * No GATT device here uses acks, so [acksFor] always returns empty; implemented for
     * the interface.
     */
    override fun exchange(packet: OutFrame, acksFor: (ByteArray) -> List<OutFrame>): ByteArray {
        notifications.clear()
        send(packet)
        return window(perMs, quietMs, ::chunk, acking(acksFor, ::send))
    }

    /**
     * Writes, and throws unless the device acknowledged it, as an RFCOMM write throws on a
     * dead socket.
     */
    override fun send(packet: OutFrame) {
        if (writes.dropped) throw IOException("GATT link is down")
        writes.arm()
        val rc =
            gatt.writeCharacteristic(
                writeChar,
                packet.bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            )
        if (rc != BluetoothStatusCodes.SUCCESS) throw IOException("GATT write refused, rc=$rc")
        if (!writes.await(STEP_MS)) throw IOException("GATT write not acknowledged")
        if (writes.dropped) throw IOException("GATT link dropped during a write")
        if (writes.status != BluetoothGatt.GATT_SUCCESS) {
            throw IOException("GATT write failed, status ${writes.status}")
        }
    }

    /**
     * Does not clear the queue first, unlike [exchange]: with nothing asked, a queued frame
     * is the late answer or the notification the caller wants.
     */
    override fun receive(): ByteArray = collect(perMs / 3, quietMs)

    override fun close() {
        val _ =
            runCatching {
                gatt.disconnect()
                gatt.close()
            }
    }

    /** Notifications joined: a long reply is split by MTU. */
    private fun collect(totalMs: Long, quietMs: Long): ByteArray = window(totalMs, quietMs, ::chunk)

    private fun chunk(waitMs: Long): ByteArray? = notifications.poll(waitMs, TimeUnit.MILLISECONDS)
}

/** A step of opening a GATT link: what it produced, or why it produced nothing. */
sealed interface GattStep<out T> {
    data class Done<T>(
        val value: T,
    ) : GattStep<T>

    data class Failed(
        val why: String,
    ) : GattStep<Nothing>
}

/**
 * Reads one reply window: until [totalMs] passes, until [quietMs] passes with nothing
 * new after data has arrived, or until [onData] says the reply is complete. [next] waits
 * up to the given time for the next chunk. Both transports use this.
 */
internal fun window(
    totalMs: Long,
    quietMs: Long,
    next: (waitMs: Long) -> ByteArray?,
    onData: (ByteArray) -> Boolean = { false },
): ByteArray {
    val out = ByteArrayOutputStream()
    val end = System.nanoTime() + totalMs * 1_000_000
    while (true) {
        val left = (end - System.nanoTime()) / 1_000_000
        if (left <= 0) break
        val got = next(minOf(quietMs, left))
        if (got == null) {
            if (out.size() > 0) break
            continue
        }
        out.write(got)
        if (onData(out.toByteArray())) break
    }
    return out.toByteArray()
}

/**
 * An `onData` for [window] that sends each ack [acksFor] finds, once. Sending one
 * restarts the quiet timer, since the device's next frame follows.
 */
internal fun acking(
    acksFor: (ByteArray) -> List<OutFrame>,
    send: (OutFrame) -> Unit,
): (ByteArray) -> Boolean {
    var acked = 0
    return { got ->
        val acks = acksFor(got)
        acks.drop(acked).forEach(send)
        acked = acks.size
        false
    }
}
