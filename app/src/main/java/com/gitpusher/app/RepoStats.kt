package com.gitpusher.app

import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gitpusher.app.core.ApiException
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class Stats(val license: String?, val stars: Int, val watchers: Int, val forks: Int, val watching: Boolean)

private fun JsonObject.opt(key: String) = get(key)?.takeUnless { it.isJsonNull }

/** Readme, license and activity links, the counters, and the watch switch of the connected repository. */
@Composable
fun RepoStats(vm: MainViewModel, fullName: String) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var stats by remember(fullName) { mutableStateOf<Stats?>(null) }
    var failed by remember(fullName) { mutableStateOf<String?>(null) }
    var busy by remember(fullName) { mutableStateOf(false) }
    var reload by remember(fullName) { mutableStateOf(0) }
    // Title and text of the document being read.
    var document by remember(fullName) { mutableStateOf<Pair<String, String>?>(null) }

    fun run(block: suspend () -> Unit) {
        busy = true
        failed = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = e.message
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(fullName, reload) {
        try {
            stats = vm.withRepo { api, base ->
                val repo = api.get(base)
                val subscription = api.raw("GET", "$base/subscription") // 404 = not watching
                Stats(
                    repo.opt("license")?.asJsonObject?.opt("spdx_id")?.asString,
                    repo["stargazers_count"].asInt, repo["subscribers_count"].asInt, repo["forks_count"].asInt,
                    subscription.ok && subscription.obj["subscribed"].asBoolean,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = e.message
        }
    }

    fun read(title: String, endpoint: String) = run {
        val text = vm.withRepo { api, base ->
            val response = api.raw("GET", "$base/$endpoint")
            if (response.status == 404) throw ApiException(404, "$title: " + vm.t("غير موجود", "not found"))
            if (!response.ok) throw ApiException(response.status, response.message)
            String(Base64.decode(response.obj["content"].asString, Base64.DEFAULT))
        }
        document = title to if (text.length > 20000) text.take(20000) + "\n…" else text
    }

    val data = stats
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        failed?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        StatRow(R.drawable.gh_file, "Readme", "") { if (!busy) read("Readme", "readme") }
        StatRow(R.drawable.gh_file, "License", data?.license.orEmpty()) { if (!busy) read("License", "license") }
        StatRow(R.drawable.gh_commit, "Activity", "") { uri.openUri("https://github.com/$fullName/activity") }
        if (data != null) {
            StatRow(R.drawable.gh_star, "Stars", "${data.stars}") { uri.openUri("https://github.com/$fullName/stargazers") }
            StatRow(R.drawable.gh_eye, "Watchers", "${data.watchers}") { uri.openUri("https://github.com/$fullName/watchers") }
            StatRow(R.drawable.gh_branch, "Forks", "${data.forks}") { uri.openUri("https://github.com/$fullName/forks") }
            OutlinedButton(
                onClick = {
                    run {
                        vm.withRepo { api, base ->
                            if (data.watching) api.call("DELETE", "$base/subscription")
                            else api.call("PUT", "$base/subscription", mapOf("subscribed" to true))
                        }
                        reload++
                    }
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth(),
            ) { IconLabel(R.drawable.gh_eye, if (data.watching) vm.t("إلغاء المتابعة (Unwatch)", "Unwatch") else vm.t("متابعة (Watch)", "Watch")) }
        } else if (failed == null) Text(vm.t("جارٍ التحميل…", "Loading…"), color = muted, fontSize = 12.sp)
    }

    document?.let { (title, text) ->
        Sheet(title, { document = null }, vm.t("إغلاق", "Close")) {
            // Isolated so that English text keeps its direction in the Arabic layout.
            text.lines().forEach { Text("⁨$it⁩", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun StatRow(icon: Int, label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f).padding(horizontal = 10.dp))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}
