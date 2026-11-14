package org.xinutec.volume

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import org.xinutec.volume.protocol.set

/**
 * The probe's activity. Ops normally run in [ProbeService], which always receives its
 * intent; this is the same [Probes] with an [emit] that also shows the transcript on
 * screen. `probe.sh` uses it with `VOLUME_PROBE_ACTIVITY=1`.
 *
 * Hearing safety: this sends whatever it is given. Probe with reads, never use a volume
 * command as the round-trip test, and restore any level touched in the same step.
 */
class MainActivity : Activity() {
    private lateinit var view: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view =
            TextView(this).apply {
                typeface = Typeface.MONOSPACE
                textSize = 11f
                setPadding(24, 64, 24, 24)
                setTextIsSelectable(true)
                setTextColor(Color.WHITE)
            }
        setContentView(ScrollView(this).apply { addView(view) })
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val op = intent?.getStringExtra("op") ?: "list"
        // First, before anything can fail: `am start` can resume this activity without the new
        // intent, running the previous extras. `probe.sh` rejects a log without its own run id.
        intent?.getStringExtra("run")?.let { emit("run $it") }
        // Off the main thread: connect() blocks for seconds.
        Thread {
            runCatching { Probes(this, ::emit).dispatch(op, intent) }
                .onFailure { emit("FAILED: $it") }
        }.start()
    }

    private fun emit(line: String) {
        Log.i(TAG, line)
        runOnUiThread { view.append(line + "\n") }
    }

    companion object {
        const val TAG = "volume-probe"
    }
}
