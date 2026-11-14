package org.xinutec.volume

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * Which connected pair the audio goes to, so a one-tap control does not change the pair
 * that is not in your ears. `BluetoothA2dp.getActiveDevice()` is `@hide`, so this reads
 * the audio framework's output list, which lists available routes: one A2DP output is an
 * answer, several give null. [org.xinutec.volume.protocol.OneButton] decides what to do
 * with null.
 */
object Active {
    fun address(context: Context): String? {
        val audio = context.getSystemService(AudioManager::class.java) ?: return null
        val a2dp =
            audio
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                // Empty, not null, without BLUETOOTH_CONNECT: looks like nothing connected.
                .mapNotNull { it.address.takeIf(String::isNotBlank) }
                .distinct()
        return a2dp.singleOrNull()
    }
}
