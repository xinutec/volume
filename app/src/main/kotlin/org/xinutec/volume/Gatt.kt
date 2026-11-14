package org.xinutec.volume

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import org.xinutec.volume.protocol.OutFrame
import java.io.IOException
import java.util.UUID

/**
 * The BLE half of the probe. A vendor control channel need not be RFCOMM: the JBL Tour
 * One M2's is GATT, and its RFCOMM sockets are silent or speak something else. When a
 * controllable device has no RFCOMM channel that talks, look at LE.
 *
 * Blocking, like [Probe]: a latch per step keeps the calling code sequential.
 */
object Gatt {
    /** Whether a write reached the peer, and what came back after it. */
    data class Result(
        val sent: ByteArray,
        val received: ByteArray,
        val error: String?,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Result &&
                error == other.error &&
                sent.contentEquals(other.sent) &&
                received.contentEquals(other.received)

        override fun hashCode(): Int {
            var h = sent.contentHashCode()
            h = h * 31 + received.contentHashCode()
            return h * 31 + (error?.hashCode() ?: 0)
        }
    }

    /**
     * Connects and reports every service, characteristic and property (a characteristic
     * without NOTIFY cannot carry replies). Opens and writes nothing.
     */
    fun map(
        context: Context,
        device: BluetoothDevice,
        connectMs: Long,
    ): Pair<List<String>, String?> {
        val c =
            when (val step = GattTransport.connect(context, device, connectMs = connectMs)) {
                is GattStep.Failed -> return Pair(emptyList(), step.why)
                is GattStep.Done -> step.value
            }
        val lines = ArrayList<String>()
        try {
            c.services.forEach { svc ->
                lines.add(svc.uuid.toString())
                svc.characteristics.forEach { ch ->
                    lines.add("    ${ch.uuid}  ${flags(ch.properties)}")
                }
            }
        } finally {
            c.close()
        }
        return Pair(lines, null)
    }

    private fun flags(p: Int): String =
        listOfNotNull(
            "read".takeIf { p and BluetoothGattCharacteristic.PROPERTY_READ != 0 },
            "write".takeIf { p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 },
            "write-nr".takeIf { p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 },
            "NOTIFY".takeIf { p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 },
            "indicate".takeIf { p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 },
        ).joinToString(" ")

    /**
     * Connects [device] over LE, subscribes to [notify], writes each of [packets] to
     * [write], and reports what was notified after each. Uses [GattTransport], so probe and
     * app sessions apply the same checks.
     *
     * [device] should come from [Scan]: the LE address is neither the BR/EDR one nor
     * stable. [autoConnect] is for fixed addresses ([GattTransport.connect]). Replies cannot
     * be tied to writes with certainty (the JBL also reports battery every ten seconds).
     */
    fun exchange(
        context: Context,
        device: BluetoothDevice,
        service: UUID,
        write: UUID,
        notify: UUID,
        packets: List<OutFrame>,
        perMs: Long,
        quietMs: Long,
        autoConnect: Boolean,
        connectMs: Long,
        onResult: (Result) -> Unit,
    ): String? {
        val c =
            when (val step = GattTransport.connect(context, device, autoConnect, connectMs)) {
                is GattStep.Failed -> return step.why
                is GattStep.Done -> step.value
            }
        val t =
            when (val step = c.subscribe(service, write, notify, perMs, quietMs)) {
                is GattStep.Failed -> return step.why
                is GattStep.Done -> step.value
            }
        try {
            for (p in packets) {
                try {
                    onResult(Result(p.bytes, t.exchange(p), null))
                } catch (e: IOException) {
                    onResult(Result(p.bytes, ByteArray(0), e.message))
                    if (t.down) return "link dropped"
                }
            }
            return null
        } catch (e: SecurityException) {
            return "SecurityException: ${e.message}"
        } finally {
            t.close()
        }
    }
}
