package com.gitpusher.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Keeps the process and the CPU awake while a download runs. The download itself lives in [Downloads]. */
class DownloadService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        current = this
        // Must always be called first once the service was started in the foreground.
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, Downloads.PROGRESS_ID, Downloads.notification(this), type)
        if (!Downloads.running) finish() // it ended before the service was up
        else if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gitgoup:download")
                .apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }
        }
        return START_NOT_STICKY
    }

    fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // Android 15 limits how long this kind of service may run.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.stop(this)
        finish()
    }

    override fun onDestroy() {
        wake?.takeIf { it.isHeld }?.release()
        wake = null
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        var current: DownloadService? = null
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            } catch (e: IllegalStateException) {
                // Android refused a start from the background: the download still runs while the process lives.
            }
        }
    }
}
