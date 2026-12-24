package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import org.xinutec.volume.protocol.OutFrame
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** One RFCOMM exchange, reported in full: every field is what crossed the wire. */
data class Exchange(
    val secure: Boolean,
    val sent: ByteArray,
    val received: ByteArray,
    val error: String?,
) {
    override fun equals(other: Any?): Boolean =
        other is Exchange &&
            secure == other.secure &&
            error == other.error &&
            sent.contentEquals(other.sent) &&
            received.contentEquals(other.received)

    override fun hashCode(): Int {
        var h = secure.hashCode()
        h = h * 31 + sent.contentHashCode()
        h = h * 31 + received.contentHashCode()
        return h * 31 + (error?.hashCode() ?: 0)
    }
}

object Probe {
    /**
     * Opens [uuid] on [device], writes [payload], and reads whatever comes back.
     *
     * Tries the secure socket, then the insecure one: a vendor channel often refuses the
     * SSP-authenticated link ("read failed, socket might closed"). Which worked is
     * reported. Only one app can hold a device's RFCOMM channel, so force-stop the vendor
     * app first, or the connect fails for that reason.
     */
    fun exchange(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        uuid: UUID,
        payload: OutFrame,
        totalMs: Long,
        quietMs: Long,
    ): Exchange {
        // Discovery can starve the connect attempt.
        val _ = runCatching { adapter.cancelDiscovery() }

        var lastError: String? = null
        for (secure in listOf(true, false)) {
            var socket: BluetoothSocket? = null
            try {
                socket =
                    if (secure) {
                        device.createRfcommSocketToServiceRecord(uuid)
                    } else {
                        device.createInsecureRfcommSocketToServiceRecord(uuid)
                    }
                socket.connect()
                if (payload.bytes.isNotEmpty()) {
                    socket.outputStream.write(payload.bytes)
                    socket.outputStream.flush()
                }
                val got = readFor(socket.inputStream, totalMs, quietMs)
                return Exchange(secure, payload.bytes, got, null)
            } catch (e: IOException) {
                lastError = "${if (secure) "secure" else "insecure"}: ${e.message}"
            } catch (e: SecurityException) {
                // Missing BLUETOOTH_CONNECT: no retry fixes it, so skip the insecure attempt.
                return Exchange(
                    secure,
                    payload.bytes,
                    ByteArray(0),
                    "SecurityException: ${e.message}",
                )
            } finally {
                val _ = runCatching { socket?.close() }
            }
        }
        return Exchange(false, payload.bytes, ByteArray(0), lastError)
    }

    /**
     * Sends many packets down one socket and reports what each drew back. Needed for
     * transactions: the Bose ANC write is an operator-`05` Start, then the edit, which is
     * ignored without it (the device echoes the unchanged state). Other Bose writes (EQ,
     * multipoint, button) take a plain `02` (`docs/bose-settings.md`).
     *
     * Replies cannot be tied to sends with certainty: devices also send unsolicited
     * notifications, and slow answers land in the next window. [onResult] reports what
     * arrived after a send. Sends anything, writes included; read-only sweeps come from
     * [org.xinutec.volume.protocol.Sweep].
     */
    fun exchangeAll(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        uuid: UUID,
        packets: List<OutFrame>,
        perMs: Long,
        quietMs: Long,
        reconnect: Boolean = false,
        /**
         * Given what just arrived, every ack to send. Sony expects each DATA frame acked; a
         * window can hold several. Called from [readAcking], mid-window: the XM4 is
         * stop-and-wait, and acking after the window closes leaves every later reply one
         * window late.
         */
        acksFor: (ByteArray) -> List<OutFrame> = { emptyList() },
        onResult: (sent: ByteArray, got: ByteArray, killedLink: Boolean) -> Unit,
    ): String? {
        val _ = runCatching { adapter.cancelDiscovery() }
        var socket = open(device, uuid) ?: return "could not connect"
        try {
            // Drain what the device volunteers on connect, before the first packet.
            readFor(socket.inputStream, 700, 300)
            for (p in packets) {
                try {
                    socket.outputStream.write(p.bytes)
                    socket.outputStream.flush()
                    onResult(p.bytes, readAcking(socket, perMs, quietMs, acksFor), false)
                } catch (e: IOException) {
                    // The Fast Pair devices (JBL, JLab) reject a message by dropping the link, so a
                    // dead
                    // socket is a result for that packet; reconnect so a sweep continues.
                    if (!reconnect) return "${e.message}"
                    onResult(p.bytes, ByteArray(0), true)
                    val _ = runCatching { socket.close() }
                    socket = open(device, uuid) ?: return "link died and would not reopen"
                    readFor(socket.inputStream, 700, 300)
                }
            }
            return null
        } catch (e: SecurityException) {
            return "SecurityException: ${e.message}"
        } finally {
            val _ = runCatching { socket.close() }
        }
    }

    /** Secure first, then insecure; see [exchange]. */
    private fun open(device: BluetoothDevice, uuid: UUID): BluetoothSocket? {
        for (secure in listOf(true, false)) {
            val s =
                runCatching {
                    if (secure) {
                        device.createRfcommSocketToServiceRecord(uuid)
                    } else {
                        device.createInsecureRfcommSocketToServiceRecord(uuid)
                    }
                }.getOrNull() ?: continue
            if (runCatching { s.connect() }.isSuccess) return s
            val _ = runCatching { s.close() }
        }
        return null
    }

    /**
     * Collects bytes until the link is quiet for [quietMs] or [totalMs] passes. Polls
     * `available()`: a blocking Bluetooth read cannot be interrupted.
     */
    private fun readFor(input: InputStream, totalMs: Long, quietMs: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        val start = System.nanoTime()
        var lastData = start
        while ((System.nanoTime() - start) / 1_000_000 < totalMs) {
            val n = if (input.available() > 0) input.read(buf) else 0
            if (n > 0) {
                out.write(buf, 0, n)
                lastData = System.nanoTime()
            } else {
                val quietFor = (System.nanoTime() - lastData) / 1_000_000
                if (out.size() > 0 && quietFor > quietMs) break
                Thread.sleep(20)
            }
        }
        return out.toByteArray()
    }

    /**
     * [readFor], acking each frame as it completes, for stop-and-wait devices (the XM4
     * withholds its next DATA frame until the current one is acked). [acksFor] gets the
     * buffer so far and returns one ack per DATA frame in order; `sent` counts those already
     * sent. Sending an ack restarts the quiet timer.
     */
    private fun readAcking(
        socket: BluetoothSocket,
        totalMs: Long,
        quietMs: Long,
        acksFor: (ByteArray) -> List<OutFrame>,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        val start = System.nanoTime()
        var lastData = start
        var sent = 0
        while ((System.nanoTime() - start) / 1_000_000 < totalMs) {
            val n = if (socket.inputStream.available() > 0) socket.inputStream.read(buf) else 0
            if (n > 0) {
                out.write(buf, 0, n)
                lastData = System.nanoTime()
                val acks = acksFor(out.toByteArray())
                acks.drop(sent).forEach { ack ->
                    socket.outputStream.write(ack.bytes)
                    socket.outputStream.flush()
                    lastData = System.nanoTime()
                }
                sent = acks.size
            } else {
                val quietFor = (System.nanoTime() - lastData) / 1_000_000
                if (out.size() > 0 && quietFor > quietMs) break
                Thread.sleep(20)
            }
        }
        return out.toByteArray()
    }
}
