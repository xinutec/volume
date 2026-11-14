package org.xinutec.volume

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log

/**
 * ANC from the Quick Settings shade. The work runs on [Tap]'s process-level executor,
 * not in this service, which only lives while the shade is open: closing it mid-tap
 * loses the label update, not the write.
 *
 * Reinstalling the app silently removes the tile. Re-add with
 * `adb shell cmd statusbar add-tile org.xinutec.volume/.AncTileService`;
 * `cmd statusbar click-tile` only works while the shade is open
 * (`cmd statusbar expand-settings` first).
 */
class AncTileService : TileService() {
    /**
     * Off the main thread: [Connected.addresses] waits for a callback delivered on the main
     * thread, so from here it would time out and report nothing connected.
     */
    override fun onStartListening() {
        super.onStartListening()
        val context = applicationContext
        Tap.work.execute { show(Tap.load(context)) }
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        // Feedback first: the exchange takes a second or more.
        tile.subtitle = "…"
        tile.updateTile()
        val context = applicationContext
        Tap.work.execute {
            val next = Tap.next(context)
            // Every outcome is logged, including taps that found nothing to act on.
            Log.i(LIVE, "tile tap -> ${next.label}: ${next.detail}")
            show(next)
        }
    }

    private fun show(state: Tap.State) {
        val tile = qsTile
        // A null tile shows nothing; log which happened.
        Log.i(LIVE, "tile show: $state (qsTile=${tile != null})")
        if (tile == null) return
        tile.state = if (state.available) Tile.STATE_ACTIVE else Tile.STATE_UNAVAILABLE
        tile.label = state.label
        tile.subtitle = state.detail
        tile.icon = Icon.createWithResource(this, R.drawable.ic_anc)
        tile.updateTile()
    }
}
