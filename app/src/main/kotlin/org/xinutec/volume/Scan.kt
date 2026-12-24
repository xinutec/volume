package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import org.xinutec.volume.protocol.Hex
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Finds a device's current LE address. These headphones advertise a rotating private
 * address, so bonded lists, Fast Pair greetings and old notes go stale; a direct
 * connect to a stale address waits 45 s and returns status 135.
 *
 * Matches on name, service UUID or service-data bytes, since devices differ. The JBL
 * puts its name in the scan response, a separate packet ([run] merges them).
 */
object Scan {
    /** One advertising device, flattened for printing. */
    data class Seen(
        val address: String,
        val name: String?,
        val rssi: Int,
        val services: List<String>,
        /** Service data by 16-bit UUID short code, hex. Fast Pair's `fe2c` is here. */
        val serviceData: Map<String, String>,
        /**
         * Connect through this, not `getRemoteDevice(address)`: the address is random, and a
         * device built from the string is assumed public (status 135 after the timeout). The
         * scanner's object carries the address type.
         */
        val device: BluetoothDevice? = null,
    ) {
        /** Merges a later sighting of the same device, keeping what is known. */
        operator fun plus(other: Seen): Seen =
            Seen(
                address,
                name ?: other.name,
                maxOf(rssi, other.rssi),
                (services + other.services).distinct(),
                serviceData + other.serviceData,
                device ?: other.device,
            )

        /** Everything matchable about this device, lowercased, for [contains]. */
        fun haystack(): String =
            (
                listOf(address, name.orEmpty()) + services +
                    serviceData.map { "${it.key}:${it.value}" }
            ).joinToString(" ").lowercase()

        override fun toString(): String {
            val s = if (services.isEmpty()) "" else "  ${services.joinToString(" ")}"
            val d = serviceData.entries.joinToString("") { "  ${it.key}=${it.value}" }
            return "$address  ${rssi}dBm  ${name ?: "(no name)"}$s$d"
        }
    }

    /**
     * Scans for [timeoutMs], returning every distinct device, or stops once [stopWhen]
     * matches. Low-latency mode: someone is waiting at a terminal.
     */
    fun run(
        adapter: BluetoothAdapter,
        timeoutMs: Long,
        stopWhen: (Seen) -> Boolean = { false },
    ): Pair<List<Seen>, String?> {
        val scanner =
            adapter.bluetoothLeScanner ?: return Pair(emptyList(), "no LE scanner (adapter off?)")
        val found = ConcurrentHashMap<String, Seen>()
        val hit = CountDownLatch(1)
        var failure: String? = null

        val callback =
            object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val record = result.scanRecord
                    val seen =
                        Seen(
                            result.device.address,
                            record?.deviceName,
                            result.rssi,
                            record?.serviceUuids?.map { it.uuid.toString() }.orEmpty(),
                            record?.serviceData.orEmpty().entries.associate { (uuid, bytes) ->
                                // Short code only; `fe2c` is how Fast Pair is written.
                                uuid.uuid.toString().substring(4, 8) to Hex.format(bytes)
                            },
                            result.device,
                        )
                    // Merge sightings: the advertisement and scan response are separate packets,
                    // and
                    // only one carries the name.
                    val merged =
                        found.compute(
                            seen.address,
                        ) { _, prior -> prior?.plus(seen) ?: seen }
                    if (merged != null && stopWhen(merged)) hit.countDown()
                }

                override fun onScanFailed(errorCode: Int) {
                    failure = "scan failed, error $errorCode"
                    hit.countDown()
                }
            }

        val settings =
            ScanSettings
                .Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
        return try {
            scanner.startScan(emptyList(), settings, callback)
            hit.await(timeoutMs, TimeUnit.MILLISECONDS)
            Pair(found.values.sortedByDescending { it.rssi }, failure)
        } catch (e: SecurityException) {
            Pair(emptyList(), "BLUETOOTH_SCAN not granted: ${e.message}")
        } finally {
            val _ = runCatching { scanner.stopScan(callback) }
        }
    }

    /**
     * The first advertiser matching [needle] (name, service UUID or service-data bytes), as
     * something connectable. Service data covers devices that advertise no name: the Fast
     * Pair model ID appears in the `fe2c` data.
     */
    fun find(adapter: BluetoothAdapter, needle: String, timeoutMs: Long): Seen? {
        val want = needle.lowercase()
        val (seen, _) = run(adapter, timeoutMs) { it.haystack().contains(want) }
        return seen.firstOrNull { it.haystack().contains(want) }
    }
}
