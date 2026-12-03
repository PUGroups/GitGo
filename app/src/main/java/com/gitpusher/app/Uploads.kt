package com.gitpusher.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.util.Locale

private const val PROGRESS_ID = 4200
private const val RESULT_ID = 4201
private const val CHANNEL = "uploads"
private const val DONE_CHANNEL = "uploads_done"

/**
 * The one running push. Its scope lives with the process, not with a screen, so leaving the app does
 * not cancel it. All calls happen on the main thread.
 */
object Uploads {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var running = false
        private set
    private lateinit var app: Context
    private var title = ""
    private var text = ""
    private var percent = 0
    private var failed = false
    private var retryAction: (() -> Unit)? = null

    fun begin(context: Context, repository: String, status: String) {
        app = context.applicationContext
        running = true; failed = false; title = repository; text = status; percent = 0; retryAction = null
        manager().cancel(RESULT_ID)
        UploadService.start(app)
        show(PROGRESS_ID)
    }

    fun progress(value: Int, status: String) {
        if (!running) return
        percent = value; text = status
        show(PROGRESS_ID)
    }

    /** [retry] adds a button to the notification; it is only offered after a failure. */
    fun finish(success: Boolean, message: String, retry: (() -> Unit)? = null) {
        if (!running) return
        running = false; failed = !success; text = message; retryAction = retry
        UploadService.current?.finish()
        manager().cancel(PROGRESS_ID)
        show(RESULT_ID)
    }

    fun retry(context: Context) {
        val action = retryAction
        // After the process was closed there is nothing left to repeat.
        if (action == null) context.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
        else action()
    }

    private fun manager() = app.getSystemService(NotificationManager::class.java)

    private fun show(id: Int) {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager().notify(id, notification(app))
    }

    fun notification(context: Context): Notification {
        val arabic = context.getSharedPreferences("settings", 0).getBoolean("arabic", Locale.getDefault().language == "ar")
        fun t(ar: String, en: String) = if (arabic) ar else en
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, t("تقدم الرفع", "Upload progress"), NotificationManager.IMPORTANCE_LOW))
        // High importance: the result appears as a banner at the top of the screen.
        manager.createNotificationChannel(NotificationChannel(DONE_CHANNEL, t("نتيجة الرفع", "Upload result"), NotificationManager.IMPORTANCE_HIGH))
        val builder = NotificationCompat.Builder(context, if (running) CHANNEL else DONE_CHANNEL)
            .setSmallIcon(R.drawable.gh_upload).setOngoing(running).setAutoCancel(!running).setOnlyAlertOnce(running)
            .setContentTitle(
                when {
                    running -> t("جارٍ الرفع: ", "Uploading: ")
                    failed -> t("فشل الرفع: ", "Upload failed: ")
                    else -> t("تم الرفع: ", "Uploaded: ")
                } + title
            )
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        // Brings the existing screen forward instead of opening a second one.
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(context, 2, it, PendingIntent.FLAG_IMMUTABLE))
        }
        if (running) builder.setProgress(100, percent, percent <= 0)
        else {
            builder.setPriority(NotificationCompat.PRIORITY_HIGH)
            if (failed && retryAction != null) builder.addAction(
                0, t("إعادة الرفع", "Upload again"),
                PendingIntent.getBroadcast(context, 0, Intent(context, UploadReceiver::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
        }
        return builder.build()
    }

    val progressId get() = PROGRESS_ID
}

/** Keeps the process and the CPU awake while a push runs. */
class UploadService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        current = this
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        // Must be called even when the push already ended.
        ServiceCompat.startForeground(this, Uploads.progressId, Uploads.notification(this), type)
        if (!Uploads.running) finish()
        else if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gitgoup:upload")
                .apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }
        }
        return START_NOT_STICKY
    }

    fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // Android 15 limits how long this kind of service may run.
    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        wake?.takeIf { it.isHeld }?.release()
        wake = null
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        var current: UploadService? = null
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java))
            } catch (e: IllegalStateException) {
                // Android refused a start from the background: the push still runs while the process lives.
            }
        }
    }
}

/** The "upload again" button of the notification. */
class UploadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Uploads.retry(context)
}
