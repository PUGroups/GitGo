package com.gitpusher.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.gitpusher.app.core.GitHubApi
import com.google.gson.JsonObject
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Waits in the background for GitHub Actions to finish, then posts one notification. */
class BuildWatch(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val repo = inputData.getString("repo") ?: return Result.failure()
        val sha = inputData.getString("sha")
        val run = inputData.getLong("run", 0)
        val since = inputData.getLong("since", 0)
        val token = TokenStore(applicationContext).load() ?: return Result.failure()
        try {
            val api = GitHubApi(OkTransport(), token)
            val runs: List<JsonObject> =
                if (run != 0L) listOf(api.get("/repos/$repo/actions/runs/$run"))
                else api.get("/repos/$repo/actions/runs?head_sha=$sha&per_page=20")["workflow_runs"].asJsonArray
                    .map { it.asJsonObject }
                    // A tag on an old commit must not report that commit's earlier runs.
                    .filter { Instant.parse(it["created_at"].asString).toEpochMilli() >= since }
            if (runs.isNotEmpty() && runs.all { it["status"].asString == "completed" }) {
                val ok = runs.all { it["conclusion"].asString in listOf("success", "skipped") }
                notifyResult(repo, ok, runs.first()["run_number"].asInt)
                return Result.success()
            }
            // No run at all after a while means the repository has no workflow for this push.
            if (runs.isEmpty() && runAttemptCount >= 8) return Result.success()
        } catch (e: Exception) {
            // Network or API trouble: try again later.
        }
        return if (runAttemptCount < 30) Result.retry() else Result.failure()
    }

    private fun notifyResult(repo: String, ok: Boolean, number: Int) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("builds", "Builds", NotificationManager.IMPORTANCE_DEFAULT))
        val arabic = context.getSharedPreferences("settings", 0).getBoolean("arabic", java.util.Locale.getDefault().language == "ar")
        val title = if (ok) (if (arabic) "نجح البناء" else "Build succeeded") else (if (arabic) "فشل البناء" else "Build failed")
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            repo.hashCode(),
            NotificationCompat.Builder(context, "builds").setSmallIcon(if (ok) R.drawable.gh_check else R.drawable.gh_alert)
                .setContentTitle(title).setContentText("$repo #$number").setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    companion object {
        /** Give either the pushed commit [sha] or the id of a [run]. A newer request for a repository replaces the older. */
        fun watch(context: Context, repo: String, sha: String? = null, run: Long = 0) {
            val request = OneTimeWorkRequestBuilder<BuildWatch>()
                .setInputData(workDataOf("repo" to repo, "sha" to sha, "run" to run, "since" to System.currentTimeMillis() - 120_000))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(45, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 20, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("build:$repo", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
