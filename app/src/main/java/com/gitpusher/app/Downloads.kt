package com.gitpusher.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale

enum class DownloadState { RUNNING, DONE, FAILED, STOPPED }

private const val RESULT_ID = 4101
private const val CHANNEL = "downloads"
/** A separate high-importance channel: Android shows it as a banner at the top of the screen. */
private const val DONE_CHANNEL = "downloads_done"

/** A download waiting for the user to decide about an existing file. */
class PendingDownload(val context: Context, val name: String, val folder: String, val address: suspend () -> String)

/**
 * The one current download. It lives with the app process, not with a screen, and is mirrored in a
 * notification with stop, retry and open actions. All state changes happen on the main thread.
 */
object Downloads {
    const val PROGRESS_ID = 4100
    val running get() = name != null && state == DownloadState.RUNNING
    var name by mutableStateOf<String?>(null)
        private set
    var state by mutableStateOf(DownloadState.DONE)
        private set
    var percent by mutableStateOf(-1)
        private set
    var file by mutableStateOf<File?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** True until the "download complete" message is dismissed. */
    var announce by mutableStateOf(false)
    var pending by mutableStateOf<PendingDownload?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var call: Call? = null
    private var retryAction: (() -> Unit)? = null
    private val client = OkHttpClient()

    /** [address] must not depend on what is on screen: retry calls it again, because signed links expire. */
    fun start(context: Context, fileName: String, folder: String, address: suspend () -> String): Boolean {
        if (running) return false
        val clean = clean(fileName)
        if (File(folder, clean).exists()) pending = PendingDownload(context.applicationContext, clean, folder, address)
        else run(context.applicationContext, clean, folder, false, address)
        return true
    }

    fun resolve(fileName: String, replace: Boolean) {
        val p = pending ?: return
        pending = null
        run(p.context, clean(fileName), p.folder, replace, p.address)
    }

    fun cancelPending() { pending = null }

    private fun clean(fileName: String) = fileName.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trimStart('.').ifEmpty { "download" }

    private fun run(app: Context, fileName: String, folder: String, replace: Boolean, address: suspend () -> String) {
        if (running) return
        // A retry keeps the user's choice and does not ask again.
        retryAction = { run(app, fileName, folder, replace, address) }
        name = fileName; state = DownloadState.RUNNING; percent = -1; file = null; error = null; announce = false
        app.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
        DownloadService.start(app)
        notify(app)
        job = scope.launch {
            val self = coroutineContext[Job]
            try {
                val url = address()
                val saved = withContext(Dispatchers.IO) { save(app, url, File(folder), fileName, replace, self!!) }
                file = saved; state = DownloadState.DONE; announce = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (self?.isActive != true) return@launch // stopped by the user
                error = e.message ?: e.javaClass.simpleName
                state = DownloadState.FAILED
            }
            notify(app)
        }
    }

    fun stop(context: Context) {
        if (state != DownloadState.RUNNING) return
        job?.cancel()
        call?.cancel() // interrupts a blocked read
        state = DownloadState.STOPPED
        notify(context.applicationContext)
    }

    fun retry() { if (state == DownloadState.FAILED || state == DownloadState.STOPPED) retryAction?.invoke() }

    private fun save(app: Context, url: String, folder: File, clean: String, replace: Boolean, owner: Job): File {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot open the download folder")
        val part = File.createTempFile("download", ".part", folder)
        try {
            val request = client.newCall(Request.Builder().url(url).build())
            call = request
            owner.ensureActive()
            request.execute().use { res ->
                val body = res.body
                if (!res.isSuccessful || body == null) throw IOException("HTTP ${res.code}")
                val total = body.contentLength()
                var done = 0L
                var shown = -1
                part.outputStream().use { out ->
                    val input = body.byteStream()
                    val chunk = ByteArray(65536)
                    while (true) {
                        owner.ensureActive()
                        val read = input.read(chunk)
                        if (read < 0) break
                        out.write(chunk, 0, read)
                        done += read
                        val now = if (total > 0) (done * 100 / total).toInt() else -1
                        // Every second percent, so Android does not drop notification updates.
                        if (now >= shown + 2) {
                            shown = now
                            scope.launch { if (owner.isActive && state == DownloadState.RUNNING) { percent = now; notify(app) } }
                        }
                    }
                }
            }
            owner.ensureActive()
            // The old file is overwritten only when asked, and only after the new one arrived complete.
            var target = File(folder, clean)
            if (!replace && target.exists()) target = File(folder, freeName(clean) { File(folder, it).exists() })
            if (!part.renameTo(target)) throw IOException("Cannot save the file")
            return target
        } finally {
            part.delete()
        }
    }

    private fun viewIntent(context: Context, target: File): Intent {
        val type = if (target.extension.equals("apk", true)) "application/vnd.android.package-archive"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(target.extension.lowercase(Locale.US)) ?: "*/*"
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", target), type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(context: Context) {
        val target = file ?: return
        try {
            context.startActivity(viewIntent(context, target))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, target.absolutePath, Toast.LENGTH_LONG).show()
        } catch (e: IllegalArgumentException) {
            Toast.makeText(context, target.absolutePath, Toast.LENGTH_LONG).show()
        }
    }

    private fun notify(app: Context) {
        val running = state == DownloadState.RUNNING
        // The result uses its own id, so removing the service's notification cannot remove it.
        if (!running) DownloadService.current?.finish()
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.notify(if (running) PROGRESS_ID else RESULT_ID, notification(app))
    }

    fun notification(app: Context): Notification {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val arabic = app.getSharedPreferences("settings", 0).getBoolean("arabic", Locale.getDefault().language == "ar")
        fun t(ar: String, en: String) = if (arabic) ar else en
        fun action(command: String) = PendingIntent.getBroadcast(
            app, command.hashCode(), Intent(app, DownloadReceiver::class.java).setAction(command),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val running = state == DownloadState.RUNNING
        val done = state == DownloadState.DONE
        if (done) manager.createNotificationChannel(
            NotificationChannel(DONE_CHANNEL, t("اكتمال التنزيل", "Download complete"), NotificationManager.IMPORTANCE_HIGH)
        )
        val builder = NotificationCompat.Builder(app, if (done) DONE_CHANNEL else CHANNEL).setSmallIcon(R.drawable.gh_download).setContentTitle(name)
            .setOnlyAlertOnce(!done).setOngoing(running).setAutoCancel(!running)
        // Android 8+ takes this from the channel; the priority is set to match it.
        if (done) builder.setPriority(NotificationCompat.PRIORITY_HIGH)
        builder.setContentIntent(PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        when (state) {
            DownloadState.RUNNING -> builder.setContentText(if (percent >= 0) "$percent%" else t("جارٍ التنزيل…", "Downloading…"))
                .setProgress(100, percent.coerceAtLeast(0), percent < 0).addAction(0, t("إيقاف", "Stop"), action("stop"))
            DownloadState.DONE -> {
                builder.setContentText(t("اكتمل التنزيل. اضغط للفتح", "Download complete. Tap to open"))
                file?.let {
                    try {
                        val open = PendingIntent.getActivity(app, 1, viewIntent(app, it), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        builder.setContentIntent(open).addAction(0, t("فتح", "Open"), open)
                    } catch (e: IllegalArgumentException) { /* outside the shared storage: tapping opens the app */ }
                }
            }
            DownloadState.FAILED -> builder.setContentText(t("فشل التنزيل", "Download failed")).addAction(0, t("إعادة المحاولة", "Retry"), action("retry"))
            DownloadState.STOPPED -> builder.setContentText(t("أُوقف التنزيل", "Download stopped")).addAction(0, t("إعادة المحاولة", "Retry"), action("retry"))
        }
        return builder.build()
    }

    internal fun dismissStale(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(PROGRESS_ID)
        manager.cancel(RESULT_ID)
    }
}

/** Handles the stop and retry buttons of the notification. */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // After the process was closed there is nothing left to control.
        if (Downloads.name == null) { Downloads.dismissStale(context); return }
        when (intent.action) {
            "stop" -> Downloads.stop(context)
            "retry" -> Downloads.retry()
        }
    }
}
