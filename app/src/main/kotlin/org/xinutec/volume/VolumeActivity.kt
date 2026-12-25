package org.xinutec.volume

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.PairPatch
import org.xinutec.volume.protocol.Screen

/**
 * The app: every bonded, drivable headphone and its ANC. Separate from
 * [MainActivity], the probe, which shares `:protocol` and the transports and can
 * investigate devices this screen cannot drive.
 *
 * This renders [Screen] and decides nothing: which sentence a device gets is
 * worked out and tested in `:protocol`.
 */
class VolumeActivity : ComponentActivity() {
    private var screen by mutableStateOf(Screen(emptyList(), Emptiness.LOOKING))
    private lateinit var control: DeviceController

    /** The phone's own volume; the slider of whichever headphones are playing. */
    private var media by mutableIntStateOf(0)

    private fun moveMedia(step: Int) {
        MediaVolume.set(this, step)
        media = MediaVolume.step(this)
    }

    // The Mac's audio, over the LAN, on its own controller and thread: one LE scan can
    // hold the headphones' executor for 25 seconds.
    private lateinit var thoth: ThothController
    private lateinit var thothUi: ThothUi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        control =
            DeviceController(this, adapter) { next ->
                runOnUiThread { screen = next }
            }
        thoth = ThothController(this) { next -> runOnUiThread { thothUi.adopt(next) } }
        thothUi = ThothUi(thoth.host)
        // dev-lint: allow-compose-insets VolumeScreen's Scaffold applies the insets, in its own file
        setContent {
            VolumeTheme {
                VolumeScreen(
                    screen,
                    control,
                    Media(media, MediaVolume.steps(this), ::moveMedia),
                    thothUi,
                    thothActions,
                )
            }
        }
    }

    /**
     * Follows the radio while on screen, so cards come and go with connections.
     * Registered here, not in [onCreate], so a backgrounded app opens no sockets.
     */
    override fun onStart() {
        super.onStart()
        val filter =
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                // The profile events matter; ACL alone is not enough. Presence is read from the
                // A2DP and headset proxies, which update after the link comes up
                // (`docs/liveness.md`):
                //
                //   53.768  ACL_CONNECTED           -> proxies say connected=0
                //   54.992  profile state changed   -> proxies say connected=1
                //
                // An ACL-only listener asks 1.24 s too early and no later event corrects it. On
                // disconnect the profile events lead ACL by 414 ms. A pair already connected at
                // launch broadcasts nothing; `onStart`'s refresh covers that.
                // `adb logcat -s VolumeLive` shows the sequence.
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(MediaVolume.CHANGED)
            }
        registerReceiver(links, filter)
        media = MediaVolume.step(this)
        // The audio framework's event, not a Bluetooth one: A2DP connects before the output
        // list changes, so the new output card learns it here (`DeviceController.outputsChanged`).
        getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(outputs, null)
        control.refresh()
        thoth.start()
    }

    /**
     * Off screen: stops following the radio and closes the channels. Otherwise a
     * backgrounded app holds a control link to every pair until Android destroys the
     * activity. The cards stay; coming back reopens the links.
     */
    override fun onStop() {
        super.onStop()
        val _ = runCatching { unregisterReceiver(links) }
        val _ =
            runCatching {
                getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(outputs)
            }
        control.release()
        thoth.stop()
    }

    /**
     * The volume keys move what is on top of the list. With headphones playing that is the
     * phone's own volume; without, the Mac's speakers, while the Mac answers.
     */
    private val keysAreTheMacs: Boolean
        get() = thothUi.drivesVolumeKeys && screen.cards.none(screen::ownsMediaVolume)

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val direction =
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> 1
                KeyEvent.KEYCODE_VOLUME_DOWN -> -1
                else -> return super.onKeyDown(keyCode, event)
            }
        if (!keysAreTheMacs) return super.onKeyDown(keyCode, event)
        thothUi.step(direction, thothActions)
        return true
    }

    /** The release must be consumed too, or the system shows its volume panel after every step. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val ours = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (ours && keysAreTheMacs) return true
        return super.onKeyUp(keyCode, event)
    }

    /** The Mac card's actions; everything that blocks is [ThothController]'s. */
    private val thothActions =
        object : ThothActions {
            override fun setLeft(uid: String) = thoth.push(PairPatch(left = uid))

            override fun setRight(uid: String) = thoth.push(PairPatch(right = uid))

            override fun setStereo(on: Boolean) = thoth.push(PairPatch(stereo = on))

            override fun setVolume(percent: Int) = thoth.push(PairPatch(volume = percent / 100.0))

            override fun setBalance(percent: Int) = thoth.push(PairPatch(balance = percent / 100.0))

            override fun refresh() = thoth.refresh()

            override fun recalibrate() = thoth.recalibrate()

            override fun chooseInput(uid: String) = thoth.chooseInput(uid)

            override fun pinInput(on: Boolean) = thoth.pinInput(on)

            override fun setCabinet(cabinet: String, percent: Int) =
                thoth.pushCabinet(cabinet, percent / 100.0)

            override fun setHost(host: String) = thoth.setHost(host)
        }

    /**
     * The audio outputs changed, so which card owns the media volume may have too. A
     * pair disconnecting promotes another output, which gets no Bluetooth broadcast of
     * its own.
     */
    private val outputs =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) =
                control.outputsChanged()

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) =
                control.outputsChanged()
        }

    private val links =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == MediaVolume.CHANGED) {
                    media = MediaVolume.step(context)
                    return
                }
                val device =
                    IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                // Logged with what the proxies then said, to show whether ACL alone would have
                // found it.
                Log.i(LIVE, "broadcast: ${intent.action?.substringAfterLast('.')}")
                // A profile change does not invalidate an open session; only ACL drops one.
                val acl = intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED
                control.onLinkChanged(device?.address ?: return, dropSession = acl)
            }
        }

    override fun onDestroy() {
        super.onDestroy()
        control.closeAll()
        thoth.close()
    }
}
