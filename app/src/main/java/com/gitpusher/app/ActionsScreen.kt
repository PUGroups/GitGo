package com.gitpusher.app

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
private class ReleaseItem(val id: Long, val body: String, val title: String, val tag: String, val url: String, val label: String, val assets: List<Pair<String, Long>>)
private class RunItem(val id: Long, val number: String, val name: String, val title: String, val branch: String, val mark: String, val color: Color, val done: Boolean)
private class Artifact(val id: Long, val name: String, val size: Long, val expired: Boolean)
private class Snapshot(val runs: List<RunItem>, val lines: List<Line>, val running: Boolean, val releases: List<ReleaseItem>, val tags: List<String>)
private class Deletion(val title: String, val message: String, val path: String)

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

/** The runs, and the jobs of the latest one; a failed job also shows the end of its log. */
private suspend fun load(vm: MainViewModel): Snapshot = vm.withRepo { api, base ->
    val items = ArrayList<RunItem>()
    val lines = ArrayList<Line>()
    var running = false
    try {
        val runs = api.get("$base/actions/runs?per_page=10")["workflow_runs"].asJsonArray.map { it.asJsonObject }
        if (runs.isEmpty()) lines.add(Line("No workflow runs yet", plain))
        runs.forEach { run ->
            val (mark, color) = state(run)
            val done = run.text("status") == "completed"
            if (!done) running = true
            items.add(RunItem(run["id"].asLong, run.text("run_number"), run.text("name"), run.text("display_title"), run.text("head_branch"), mark, color, done))
        }
        runs.firstOrNull()?.let { run ->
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
            r["id"].asLong, r.text("body"), r.text("name").ifEmpty { r.text("tag_name") }, r.text("tag_name"), r.text("html_url"),
            when { r.get("draft").asBoolean -> "Draft"; r.get("prerelease").asBoolean -> "Pre-release"; else -> "Release" },
            r["assets"].asJsonArray.map { it.asJsonObject }.map { it.text("name") to it["id"].asLong },
        )
    }
    val tags = api.call("GET", "$base/tags?per_page=30").asJsonArray.map { it.asJsonObject.text("name") }
    Snapshot(items, lines, running, releases, tags)
}

/** The saved download folder, the permission it needs, and the progress of the current download. */
@Composable
private fun DownloadCard(vm: MainViewModel, storage: StorageAccess) {
    var browsing by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ItemCard {
        Text(vm.t("مكان التنزيل", "Download folder"), fontWeight = FontWeight.Bold)
        Text("\u2066${vm.downloadDir}\u2069", color = muted, fontSize = 12.sp)
        FilledTonalButton(onClick = { if (storage.granted) browsing = true else storage.request() }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(
                if (storage.granted) R.drawable.gh_folder else R.drawable.gh_key,
                if (storage.granted) vm.t("تغيير المجلد", "Change folder") else vm.t("طلب إذن التخزين", "Allow storage access"),
            )
        }
    }
    if (browsing) FolderBrowser(vm, onDismiss = { browsing = false }, confirm = vm.t("حفظ هنا", "Save here")) {
        browsing = false
        vm.changeDownloadDir(it)
    }
}

@Composable
fun ActionsScreen(vm: MainViewModel) {
    var data by remember { mutableStateOf<Snapshot?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var logOf by remember(vm.repo) { mutableStateOf<RunItem?>(null) }
    var editing by remember(vm.repo) { mutableStateOf<ReleaseItem?>(null) }
    var rerunning by remember { mutableStateOf(false) }
    // GitHub's lists can lag behind a change for a moment, so the change is also applied here.
    val removed = remember(vm.repo) { mutableStateListOf<String>() }
    val edited = remember(vm.repo) { mutableStateMapOf<Long, Pair<String, String>>() }
    var deletion by remember { mutableStateOf<Deletion?>(null) }
    // Artifacts of the runs the user opened.
    val artifacts = remember(vm.repo) { mutableStateMapOf<Long, List<Artifact>>() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val storage = rememberStorageAccess()
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // Starts a download, or asks for the storage permission first.
    fun save(name: String, path: String, accept: String) {
        if (!storage.granted) { storage.request(); return }
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val address = vm.link(path, accept) ?: return
        val started = Downloads.start(context, name, vm.downloadDir, address)
        val message = if (started) vm.t("بدأ التنزيل", "Download started") else vm.t("انتظر انتهاء التنزيل الحالي", "Wait for the current download")
        // While the duplicate-name question is open nothing has started yet.
        if (Downloads.pending == null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.error = e.message ?: e.javaClass.simpleName
            }
        }
    }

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
    // Fetches now, and once more after GitHub has caught up.
    fun refresh() {
        attempt++
        scope.launch { delay(4000); attempt++ }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val danger = MaterialTheme.colorScheme.error
    Button(onClick = { removed.clear(); edited.clear(); attempt++ }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
        IconLabel(R.drawable.gh_sync, vm.t("تحديث", "Refresh"))
    }
    DownloadCard(vm, storage)
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = danger) }

    // A terminal is always dark and left-to-right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0D1117))) {
            Text(
                "GitHub Actions · ${vm.repo}", Modifier.fillMaxWidth().background(Color(0xFF161B22)).padding(12.dp),
                color = Color(0xFF8B949E), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            )
            Column(Modifier.fillMaxWidth().height(260.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                if (data == null && loading) Text("$ loading...", color = plain, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                data?.lines?.forEach { Text(it.text, color = it.color, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            }
        }
    }

    val loaded = data ?: return
    val snapshot = Snapshot(
        loaded.runs.filterNot { "actions/runs/${it.id}" in removed },
        loaded.lines, loaded.running,
        loaded.releases.filterNot { "releases/${it.id}" in removed }.map { r ->
            val change = edited[r.id]
            if (change == null) r else ReleaseItem(r.id, change.second, change.first.ifEmpty { r.tag }, r.tag, r.url, r.label, r.assets)
        },
        loaded.tags.filterNot { "git/refs/tags/" + it.split('/').joinToString("/") { part -> Uri.encode(part) } in removed },
    )
    Text(vm.t("العمليات", "Workflow runs") + " (${snapshot.runs.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    snapshot.runs.forEach { run ->
        ItemCard {
            Text("\u2066${run.mark} #${run.number} ${run.name}\u2069", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(run.title, fontSize = 13.sp)
            Text(run.branch, color = muted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(R.drawable.gh_eye, if (run.mark == "[FAIL]") vm.t("سجل الفشل", "Failure") else vm.t("السجل", "Log"), MaterialTheme.colorScheme.primary) { logOf = run }
                ActionButton(R.drawable.gh_zip, vm.t("المخرجات", "Files"), MaterialTheme.colorScheme.secondary) {
                    act {
                        artifacts[run.id] = vm.withRepo { api, base ->
                            api.get("$base/actions/runs/${run.id}/artifacts")["artifacts"].asJsonArray.map { it.asJsonObject }
                                .map { Artifact(it["id"].asLong, it.text("name"), it["size_in_bytes"].asLong, it["expired"].asBoolean) }
                        }
                    }
                }
                ActionButton(R.drawable.gh_x, vm.t("حذف", "Delete"), danger, enabled = run.done) {
                    deletion = Deletion(
                        vm.t("حذف العملية", "Delete run"),
                        "#${run.number} ${run.title}\n" + vm.t("يُحذف سجلها ومخرجاتها نهائيًا.", "Its logs and artifacts are deleted for good."),
                        "actions/runs/${run.id}",
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    rerunning = true
                    act {
                        try {
                            vm.withRepo { api, base -> api.call("POST", "$base/actions/runs/${run.id}/rerun") }
                            BuildWatch.watch(context, vm.repo.trim().removePrefix("https://github.com/").removeSuffix(".git"), run = run.id)
                            artifacts.remove(run.id)
                            Toast.makeText(context, vm.t("بدأت إعادة البناء", "Rebuild started"), Toast.LENGTH_SHORT).show()
                            delay(2000) // GitHub needs a moment to show the run as queued
                            attempt++
                        } finally {
                            rerunning = false
                        }
                    }
                },
                enabled = run.done && !rerunning, modifier = Modifier.fillMaxWidth(),
            ) { IconLabel(R.drawable.gh_sync, vm.t("إعادة البناء", "Re-run build")) }
            artifacts[run.id]?.let { list ->
                if (list.isEmpty()) Text(vm.t("لا توجد مخرجات", "No artifacts"), color = muted, fontSize = 12.sp)
                list.forEach { item ->
                    OutlinedButton(
                        onClick = { save("${item.name}.zip", "actions/artifacts/${item.id}/zip", "application/vnd.github+json") },
                        enabled = !item.expired, modifier = Modifier.fillMaxWidth(),
                    ) {
                        val size = if (item.size < 1048576) "${item.size / 1024} KB" else "${item.size / 1048576} MB"
                        IconLabel(R.drawable.gh_zip, "${item.name} · " + if (item.expired) vm.t("منتهي", "expired") else size)
                    }
                }
            }
        }
    }

    Text(vm.t("الإصدارات", "Releases") + " (${snapshot.releases.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    if (snapshot.releases.isEmpty()) Text(vm.t("لا توجد إصدارات", "No releases"), color = muted)
    snapshot.releases.forEach { release ->
        ItemCard {
            TextButton(onClick = { uri.openUri(release.url) }) { IconLabel(R.drawable.gh_tag, release.title) }
            Text("${release.label} · ${release.tag}", color = muted, fontSize = 12.sp)
            if (release.body.isNotBlank()) {
                var expanded by remember(release.id) { mutableStateOf(false) }
                // Folded, the notes scroll inside their own box; the page moves on at either end.
                val scroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().then(if (expanded) Modifier else Modifier.heightIn(max = 220.dp).clipToBounds().verticalScroll(scroll))) {
                    Markdown(release.body)
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) vm.t("إخفاء", "Show less") else vm.t("عرض الوصف كاملًا", "Show all notes"))
                }
            }
            FilledTonalButton(onClick = { editing = release }, modifier = Modifier.fillMaxWidth()) {
                Text(vm.t("تعديل العنوان والوصف", "Edit title and notes"))
            }
            FilledTonalButton(
                onClick = {
                    deletion = Deletion(
                        vm.t("حذف الإصدار", "Delete release"),
                        "\u2066${release.title}\u2069\n" + vm.t(
                            "يُحذف الإصدار وملفاته المرفقة نهائيًا. يبقى التاغ \u2066${release.tag}\u2069.",
                            "The release and its attached files are deleted for good. The tag ${release.tag} stays.",
                        ),
                        "releases/${release.id}",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = danger.copy(alpha = 0.12f), contentColor = danger),
            ) { IconLabel(R.drawable.gh_x, vm.t("حذف الإصدار", "Delete release")) }
            release.assets.forEach { (name, id) ->
                OutlinedButton(onClick = { save(name, "releases/assets/$id", "application/octet-stream") }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_file, name) }
            }
        }
    }

    Text(vm.t("التاغات", "Tags") + " (${snapshot.tags.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    if (snapshot.tags.isEmpty()) Text(vm.t("لا توجد تاغات", "No tags"), color = muted)
    snapshot.tags.forEach { tag ->
        ItemCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.gh_tag, MaterialTheme.colorScheme.primary)
                Text("\u2066$tag\u2069", Modifier.weight(1f).padding(horizontal = 10.dp))
                FilledTonalButton(
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = danger.copy(alpha = 0.12f), contentColor = danger),
                    onClick = {
                    val released = snapshot.releases.any { it.tag == tag }
                    deletion = Deletion(
                        vm.t("حذف التاغ", "Delete tag"),
                        "\u2066$tag\u2069\n" + vm.t("يُحذف من GitHub نهائيًا.", "It is removed from GitHub.") +
                            if (released) vm.t("\nله إصدار، وسيتحول الإصدار إلى مسودة.", "\nIt has a release, which will become a draft.") else "",
                        "git/refs/tags/" + tag.split('/').joinToString("/") { Uri.encode(it) },
                    )
                }) { IconLabel(R.drawable.gh_x, vm.t("حذف", "Delete")) }
            }
        }
    }

    logOf?.let { run -> LogDialog(vm, run) { logOf = null } }
    editing?.let { release -> EditReleaseDialog(vm, release, onSaved = { title, notes -> edited[release.id] = title to notes; editing = null; refresh() }) { editing = null } }

    deletion?.let { target ->
        AppDialog(
            icon = R.drawable.gh_alert, tone = danger, title = target.title, message = target.message,
            confirm = vm.t("حذف", "Delete"),
            onConfirm = {
                deletion = null
                act {
                    vm.withRepo { api, base -> api.call("DELETE", "$base/${target.path}") }
                    removed.add(target.path)
                    refresh()
                }
            },
            cancel = vm.t("إلغاء", "Cancel"), onDismiss = { deletion = null },
        )
    }
}

@Composable
private fun ItemCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/** Three equal buttons under each run: icon above label, tinted with its own colour. */
@Composable
private fun RowScope.ActionButton(icon: Int, label: String, tone: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) tone else MaterialTheme.colorScheme.outline
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Glyph(icon, color, 18.dp)
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private const val LOG_LINES = 300

private class LogPart(val lines: List<Line>, val count: Int)
private class RunLog(val errors: LogPart, val warnings: LogPart, val full: LogPart)

private fun isError(line: String) = line.startsWith("e: ") || "##[error]" in line || line.startsWith("error:", true) ||
    (line.startsWith("> Task ") && line.endsWith(" FAILED"))

private fun isWarning(line: String) = line.startsWith("w: ") || "##[warning]" in line || line.startsWith("warning:", true) ||
    line.startsWith("npm warn", true) || line.startsWith("Deprecated Gradle features")

/** Indexes of the lines that explain a failure, including Gradle's summary. */
private fun errorIndexes(all: List<String>): List<Int> {
    val keep = sortedSetOf<Int>()
    all.forEachIndexed { i, line ->
        if (isError(line)) keep.add(i)
        if (line.startsWith("* What went wrong")) keep.addAll(i until minOf(i + 6, all.size))
    }
    return keep.toList()
}

/** Errors, warnings and the end of the log of each job, at most [LOG_LINES] lines of each per job. */
private suspend fun runLog(vm: MainViewModel, id: Long): RunLog = vm.withRepo { api, base ->
    val errors = ArrayList<Line>()
    val warnings = ArrayList<Line>()
    val full = ArrayList<Line>()
    var errorCount = 0
    var warningCount = 0
    api.get("$base/actions/runs/$id/jobs")["jobs"].asJsonArray.map { it.asJsonObject }.forEach { job ->
        val (mark, color) = state(job)
        val title = Line("$mark ${job.text("name")}", color)
        val steps = job.get("steps")?.asJsonArray?.map { it.asJsonObject }.orEmpty()
        full.add(title)
        steps.forEach { step ->
            val (stepMark, stepColor) = state(step)
            full.add(Line("  $stepMark ${step.text("name")}", stepColor))
        }
        val failedSteps = steps.filter { it.text("conclusion") == "failure" }.map { Line("Failed step: ${it.text("name")}", red) }
        if (job.text("status") != "completed") return@forEach
        full.add(Line("", plain))
        val all = try {
            api.text("$base/actions/jobs/${job.text("id")}/logs").lines()
                .map { it.replace(Regex("^\\S+Z "), "").replace(Regex("\u001B\\[[0-9;]*m"), "") }
        } catch (e: Exception) {
            full.add(Line("Log unavailable: ${e.message}", red))
            if (job.text("conclusion") == "failure") { errors.add(title); errors.addAll(failedSteps); errors.add(Line("Log unavailable: ${e.message}", red)) }
            return@forEach
        }
        // Each line keeps its number in the job's log.
        fun line(i: Int): Line {
            val text = all[i]
            val tone = when { isError(text) -> red; isWarning(text) -> yellow; else -> plain }
            return Line("${i + 1}  $text", tone)
        }
        val failed = job.text("conclusion") == "failure"
        val foundErrors = errorIndexes(all)
        if (failed || foundErrors.isNotEmpty()) {
            errors.add(title)
            errors.addAll(failedSteps)
            errorCount += foundErrors.size
            // Without a recognised error line, the end of the log is the best clue.
            val shown = if (foundErrors.isEmpty()) all.indices.toList().takeLast(40) else foundErrors.takeLast(LOG_LINES)
            shown.forEach { errors.add(line(it)) }
            errors.add(Line("", plain))
        }
        val foundWarnings = all.indices.filter { isWarning(all[it]) }
        if (foundWarnings.isNotEmpty()) {
            warnings.add(title)
            warningCount += foundWarnings.size
            foundWarnings.takeLast(LOG_LINES).forEach { warnings.add(line(it).let { found -> Line(found.text, yellow) }) }
            warnings.add(Line("", plain))
        }
        all.indices.toList().takeLast(LOG_LINES).forEach { full.add(line(it)) }
    }
    if (full.isEmpty()) full.add(Line("No jobs", plain))
    RunLog(LogPart(errors, errorCount), LogPart(warnings, warningCount), LogPart(full, full.size))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogDialog(vm: MainViewModel, run: RunItem, onClose: () -> Unit) {
    var log by remember(run.id) { mutableStateOf<RunLog?>(null) }
    var failure by remember(run.id) { mutableStateOf<String?>(null) }
    // 0 errors, 1 warnings, 2 full log.
    var view by remember(run.id) { mutableStateOf(2) }
    val context = LocalContext.current
    LaunchedEffect(run.id) {
        try {
            val loaded = runLog(vm, run.id)
            view = if (loaded.errors.lines.isNotEmpty()) 0 else 2
            log = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        }
    }
    val part = log?.let { listOf(it.errors, it.warnings, it.full)[view] }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF0D1117)).padding(12.dp)) {
            Text("⁦#${run.number} ${run.name}⁩", color = plain, fontWeight = FontWeight.Bold)
            if (log == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            failure?.let { Text(it, color = red, fontSize = 12.sp) }
            log?.let { loaded ->
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(vm.t("الأخطاء", "Errors") + " (${loaded.errors.count})", red, 0),
                        Triple(vm.t("التحذيرات", "Warnings") + " (${loaded.warnings.count})", yellow, 1),
                        Triple(vm.t("السجل", "Log"), plain, 2),
                    ).forEach { (label, tone, index) ->
                        FilterChip(
                            selected = view == index, onClick = { view = index }, label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(labelColor = tone, selectedLabelColor = tone, selectedContainerColor = tone.copy(alpha = 0.2f)),
                        )
                    }
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                // A new list per view, so each one opens at its top.
                key(view) {
                    LazyColumn(Modifier.fillMaxWidth().height(340.dp).padding(vertical = 8.dp)) {
                        items(part?.lines.orEmpty()) { Text(it.text, color = it.color, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                    }
                }
            }
            if (part != null && part.lines.isEmpty()) Text(
                if (view == 0) vm.t("لا توجد أخطاء", "No errors") else vm.t("لا توجد تحذيرات", "No warnings"), color = plain,
            )
            Button(
                onClick = {
                    // The clipboard cannot take very large text; the end of a log matters most.
                    val text = part?.lines.orEmpty().joinToString("\n") { it.text }.takeLast(100_000)
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("GitGoUp Actions log", "${vm.repo} run #${run.number}\n\n$text"))
                    Toast.makeText(context, vm.t("تم النسخ", "Copied"), Toast.LENGTH_SHORT).show()
                },
                enabled = part?.lines?.isNotEmpty() == true, modifier = Modifier.fillMaxWidth(),
            ) { Text(listOf(vm.t("نسخ الأخطاء", "Copy errors"), vm.t("نسخ التحذيرات", "Copy warnings"), vm.t("نسخ السجل", "Copy log"))[view]) }
            TextButton(onClick = onClose) { Text(vm.t("إغلاق", "Close")) }
        }
    }
}

@Composable
private fun EditReleaseDialog(vm: MainViewModel, release: ReleaseItem, onSaved: (String, String) -> Unit, onClose: () -> Unit) {
    var title by remember(release.id) { mutableStateOf(release.title) }
    var notes by remember(release.id) { mutableStateOf(release.body) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Sheet(vm.t("تعديل الإصدار", "Edit release") + " \u2066${release.tag}\u2069", onClose, vm.t("إلغاء", "Cancel")) {
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(vm.t("العنوان", "Title")) }, singleLine = true)
        NotesField(vm, notes, { notes = it }, vm.t("الوصف", "Notes"), lines = 6)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        vm.withRepo { api, base ->
                            api.call("PATCH", "$base/releases/${release.id}", mapOf("name" to title.trim(), "body" to notes))
                        }
                        onSaved(title.trim(), notes)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth(),
        ) { Text(vm.t("حفظ", "Save")) }
    }
}
