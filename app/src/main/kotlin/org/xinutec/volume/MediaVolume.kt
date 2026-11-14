package org.xinutec.volume

import android.content.Context
import android.media.AudioManager

/**
 * The phone's media level as a percentage. For an absolute-volume Bluetooth sink this
 * is the device's own volume, so a card without a control channel can still have a real
 * slider. The stream is stepped (25 on a Pixel 9), so percentages do not round-trip
 * exactly (62% reads back as 60%).
 */
object MediaVolume {
    /** The level 0 to 100, or null without an audio service. */
    fun percent(context: Context): Int? {
        val audio = context.getSystemService(AudioManager::class.java) ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return null
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    /** How many steps the stream has. */
    fun steps(context: Context): Int =
        context
            .getSystemService(
                AudioManager::class.java,
            )?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            ?: 0

    /** Sets the level 0 to 100, without `FLAG_SHOW_UI`: the system panel would cover the slider. */
    fun set(context: Context, percent: Int) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return
        val step = (percent.coerceIn(0, 100) * max + 50) / 100
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, step.coerceIn(0, max), 0)
    }
}
