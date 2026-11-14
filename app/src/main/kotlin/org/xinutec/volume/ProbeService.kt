package org.xinutec.volume

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log

/**
 * The probe as a foreground service. `am start` to an already-running activity can
 * skip the intent ("its current task has been brought to the front"; `onNewIntent`
 * does not fire), while a service gets `onStartCommand` for every start. That failure
 * did not reproduce in 20 runs afterwards, so this is a structural fix, not a
 * demonstrated one; `probe.sh`'s run-id check would catch a skipped run.
 *
 * Foreground because a background service started from `adb` is refused, and a run
 * holds an RFCOMM socket for tens of seconds (`connectedDevice`).
 */
class ProbeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        foreground()
        val op = intent?.getStringExtra("op") ?: "list"
        // First, before anything can fail: `probe.sh` rejects a transcript without its own run id.
        intent?.getStringExtra("run")?.let { emit("run $it") }
        // Off the main thread: an exchange blocks for seconds.
        Thread {
            runCatching { Probes(this, ::emit).dispatch(op, intent) }
                .onFailure { emit("FAILED: $it") }
            // [startId]: a second op arriving meanwhile must not be stopped by this one finishing.
            stopSelf(startId)
        }.start()
        // Not sticky: a redelivered intent would resend its bytes unattended.
        return START_NOT_STICKY
    }

    private fun foreground() {
        val channel =
            NotificationChannel(
                CHANNEL,
                "Probe runs",
                // MIN, so the phone does not buzz on every read.
                NotificationManager.IMPORTANCE_MIN,
            )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(
            1,
            Notification
                .Builder(this, CHANNEL)
                .setContentTitle("Volume probe")
                .setSmallIcon(R.drawable.ic_anc)
                .build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
    }

    private fun emit(line: String) = Log.i(MainActivity.TAG, line).let { }

    companion object {
        private const val CHANNEL = "probe"
    }
}
