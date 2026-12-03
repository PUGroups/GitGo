package com.gitpusher.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private class Line(val text: String, val color: Color)
private class ReleaseItem(val title: String, val tag: String, val url: String, val label: String, val assets: List<Pair<String, String>>)
private class Snapshot(val lines: List<Line>, val running: Boolean, val releases: List<ReleaseItem>, val tags: List<String>)

private val plain = Color(0xFFC9D1D9)
private val green = Color(0xFF7EE2A0)
private val red = Color(0xFFFF8A80)
private val yellow = Color(0xFFFFD66B)

private fun JsonObject.text(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()

private fun state(item: JsonObject): Pair<String, Color> {
    val status = item.text("status")
    if (status != "completed") return (if (status == "in_progress") "[RUN ]" else "[WAIT]") to yellow
    return when (item.text("conclusion")) {
        "success" -> "[ OK ]" to green
        "skipped" -> "[SKIP]" to plain
        "cancelled" -> "[STOP]" to yellow
        else -> "[FAIL]" to red
    }
}

/** The latest run with its jobs and steps; a failed job also shows the end of its log. */
private suspend fun load(vm: MainViewModel): Snapshot = vm.withRepo { api, base ->
    val lines = ArrayList<Line>()
    var running = false
    try {
        val runs = api.get("$base/actions/runs?per_page=5")["workflow_runs"].asJsonArray.map { it.asJsonObject }
        if (runs.isEmpty()) lines.add(Line("No workflow runs yet", plain))
        runs.forEach { run ->
            val (mark, color) = state(run)
            lines.add(Line("$mark #${run.text("run_number")} ${run.text("name")} (${run.text("head_branch")})", color))
        }
        runs.firstOrNull()?.let { run ->
            running = run.text("status") != "completed"
            lines.add(Line("", plain))
            lines.add(Line("$ run #${run.text("run_number")}: ${run.text("display_title")}", plain))
            api.get("$base/actions/runs/${run.text("id")}/jobs")["jobs"].asJsonArray.map { it.asJsonObject }.forEach { job ->
                val (mark, color) = state(job)
                lines.add(Line("$mark ${job.text("name")}", color))
                job.get("steps")?.asJsonArray?.map { it.asJsonObject }?.forEach { step ->
                    val (stepMark, stepColor) = state(step)
                    lines.add(Line("  $stepMark ${step.text("name")}", stepColor))
                }
                if (job.text("conclusion") == "failure") {
                    val log = try { api.text("$base/actions/jobs/${job.text("id")}/logs") } catch (e: Exception) { "Log unavailable: ${e.message}" }
                    val all = log.lines().map { it.replace(Regex("^\\S+Z "), "").replace(Regex("\u001B\\[[0-9;]*m"), "") }
                    // Compiler errors first, then the last lines of the log.
                    lines.add(Line("", plain))
                    all.filter { it.startsWith("e: ") || "##[error]" in it }.take(40).forEach { lines.add(Line(it, red)) }
                    all.takeLast(60).forEach { lines.add(Line(it, plain)) }
                }
            }
        }
    } catch (e: Exception) {
        lines.add(Line("Actions: ${e.message}", red))
    }
    val releases = api.call("GET", "$base/releases?per_page=10").asJsonArray.map { it.asJsonObject }.map { r ->
        ReleaseItem(
            r.text("name").ifEmpty { r.text("tag_name") }, r.text("tag_name"), r.text("html_url"),
            when { r.get("draft").asBoolean -> "Draft"; r.get("prerelease").asBoolean -> "Pre-release"; else -> "Release" },
            r["assets"].asJsonArray.map { it.asJsonObject }.map { it.text("name") to it.text("browser_download_url") },
        )
    }
    val tags = api.call("GET", "$base/tags?per_page=30").asJsonArray.map { it.asJsonObject.text("name") }
    Snapshot(lines, running, releases, tags)
}

@Composable
fun ActionsScreen(vm: MainViewModel) {
    var data by remember { mutableStateOf<Snapshot?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    val uri = LocalUriHandler.current
    // Refreshes by itself while a run is in progress; leaving the tab stops it.
    LaunchedEffect(vm.repo, attempt) {
        do {
            loading = true
            try {
                data = load(vm); error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                data = null
            }
            loading = false
            val again = data?.running == true
            if (again) delay(8000)
        } while (again)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Button(onClick = { attempt++ }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
        IconLabel(R.drawable.gh_sync, vm.t("تحديث", "Refresh"))
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    // A terminal is always dark and left-to-right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0D1117))) {
            Text(
                "GitHub Actions · ${vm.repo}", Modifier.fillMaxWidth().background(Color(0xFF161B22)).padding(12.dp),
                color = Color(0xFF8B949E), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            )
            Column(Modifier.fillMaxWidth().height(320.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                data?.lines?.forEach { Text(it.text, color = it.color, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            }
        }
    }

    data?.let { snapshot ->
        ListCard(vm.t("الإصدارات", "Releases") + " (${snapshot.releases.size})") {
            if (snapshot.releases.isEmpty()) Text(vm.t("لا توجد إصدارات", "No releases"), color = muted)
            snapshot.releases.forEach { release ->
                TextButton(onClick = { uri.openUri(release.url) }) { IconLabel(R.drawable.gh_tag, release.title) }
                Text("${release.label} · ${release.tag}", color = muted, fontSize = 12.sp)
                release.assets.forEach { (name, url) ->
                    OutlinedButton(onClick = { uri.openUri(url) }) { IconLabel(R.drawable.gh_file, name) }
                }
                HorizontalDivider()
            }
        }
        ListCard(vm.t("التاغات", "Tags") + " (${snapshot.tags.size})") {
            if (snapshot.tags.isEmpty()) Text(vm.t("لا توجد تاغات", "No tags"), color = muted)
            snapshot.tags.forEach { tag ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.gh_tag, MaterialTheme.colorScheme.primary)
                    Text("⁦$tag⁩", Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun ListCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
