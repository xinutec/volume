package org.xinutec.volume

import android.content.Context
import android.media.AudioManager

/**
 * The phone's media level, in the phone's own steps (25 on a Pixel): a percentage in
 * between would show a level the phone does not have. For an absolute-volume Bluetooth
 * sink this is the device's own volume, so the slider on its card is a real one.
 */
object MediaVolume {
    /** Sent on every change, the headphones' own buttons included. Not in the SDK, but long stable. */
    const val CHANGED = "android.media.VOLUME_CHANGED_ACTION"

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    fun step(context: Context): Int = audio(context).getStreamVolume(AudioManager.STREAM_MUSIC)

    fun steps(context: Context): Int = audio(context).getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    /** Without `FLAG_SHOW_UI`: the system panel would cover the slider. */
    fun set(context: Context, step: Int) =
        audio(context).setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
}
