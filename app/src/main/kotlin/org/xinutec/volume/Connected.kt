package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Which bonded devices are connected now; nothing can be driven over a link that does
 * not exist. A2DP and headset combined: headphones are on at least one, depending on
 * whether audio is playing. `BluetoothManager.getConnectedDevices` only covers GATT.
 */
object Connected {
    private const val PROXY_MS = 3000L

    fun addresses(context: Context, adapter: BluetoothAdapter): Set<String> =
        (
            forProfile(context, adapter, BluetoothProfile.A2DP) +
                forProfile(context, adapter, BluetoothProfile.HEADSET)
        ).toSet()

    private fun forProfile(
        context: Context,
        adapter: BluetoothAdapter,
        profile: Int,
    ): List<String> {
        var proxy: BluetoothProfile? = null
        val ready = CountDownLatch(1)
        val listener =
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, service: BluetoothProfile) {
                    proxy = service
                    ready.countDown()
                }

                override fun onServiceDisconnected(p: Int) {
                    ready.countDown()
                }
            }
        return try {
            if (!adapter.getProfileProxy(context, listener, profile)) return emptyList()
            ready.await(PROXY_MS, TimeUnit.MILLISECONDS)
            proxy?.connectedDevices.orEmpty().map(BluetoothDevice::getAddress)
        } catch (expected: SecurityException) {
            emptyList()
        } finally {
            // Proxies are limited and leak across activity restarts.
            proxy?.let { val _ = runCatching { adapter.closeProfileProxy(profile, it) } }
        }
    }
}
