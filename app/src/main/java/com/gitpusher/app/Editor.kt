package com.gitpusher.app

import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gitpusher.app.core.ApiException
import com.gitpusher.app.core.TextFile
import com.gitpusher.app.core.findAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.Base64

private const val MAX_BYTES = 300_000
private const val MAX_LINES = 6000
private const val HISTORY = 30

/** The open file. It lives in the view model, so changing tabs or rotating keeps unsaved edits. */
class EditorState {
    var path by mutableStateOf<String?>(null)
    var repo = ""
    var branch = ""
    var account = ""
    var sha = ""
    var file: TextFile? = null
    var text = ""
    var saved = ""
    var dirty by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var wrap by mutableStateOf(true)
    /** Raised when the text is replaced from outside the field. */
    var version by mutableStateOf(0)
    /** Raised on every change, so counters on screen follow the text. */
    var edits by mutableStateOf(0)
    val history = ArrayList<String>()
    private var remembered = 0L

    /** Keeps an undo point: always before a replace, otherwise at most one per pause in typing. */
    fun remember(previous: String, always: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!always && now - remembered < 1500) { remembered = now; return }
        remembered = now
        history.add(previous)
        if (history.size > HISTORY) history.removeAt(0)
    }

    fun change(value: String) { text = value; dirty = value != saved; edits++ }
    fun set(value: String) { change(value); version++ }
    fun close() { path = null; file = null; text = ""; saved = ""; dirty = false; history.clear(); version++ }
}

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
private fun encodePath(path: String) = path.split('/').joinToString("/") { encode(it) }

private suspend fun open(vm: MainViewModel, path: String) {
    val state = vm.editor
    val repo = vm.repoName() ?: return
    val branch = vm.branch.trim().ifEmpty { "main" }
    state.loading = true
    try {
        val json = vm.withApi { api -> api.get("/repos/$repo/contents/${encodePath(path)}?ref=${encode(branch)}") }
        val tooBig = vm.t("الملف كبير على المحرر (الحد 300 كيلوبايت و6000 سطر)", "Too large for the editor (limit 300 KB, 6000 lines)")
        if (json["type"].asString != "file") throw IllegalStateException(vm.t("ليس ملفًا عاديًا", "Not a regular file"))
        if (json["size"].asLong > MAX_BYTES) throw IllegalStateException(tooBig)
        val file = TextFile.read(Base64.getMimeDecoder().decode(json["content"].asString))
            ?: throw IllegalStateException(vm.t("ملف غير نصي، لا يمكن تعديله", "Not a text file, it cannot be edited"))
        if (file.text.count { it == '\n' } >= MAX_LINES) throw IllegalStateException(tooBig)
        state.repo = repo; state.branch = branch; state.account = vm.login.orEmpty()
        state.sha = json["sha"].asString; state.file = file
        state.saved = file.text; state.history.clear()
        state.set(file.text)
        state.path = path
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        vm.error = e.message ?: e.javaClass.simpleName
    } finally {
        state.loading = false
    }
}

/** Runs in the process scope: leaving the tab does not cancel a commit half way. */
private fun commit(vm: MainViewModel, message: String, done: (String) -> Unit) {
    val state = vm.editor
    val file = state.file ?: return
    val path = state.path ?: return
    if (state.saving) return
    state.saving = true
    val text = state.text
    val repo = state.repo
    Uploads.scope.launch {
        try {
            val body = mapOf(
                "message" to message, "branch" to state.branch, "sha" to state.sha,
                "content" to Base64.getEncoder().encodeToString(file.bytes(text)),
            )
            val answer = vm.withApi { api -> api.call("PUT", "/repos/$repo/contents/${encodePath(path)}", body).asJsonObject }
            // The same file is still open: continue from the committed version.
            if (state.path == path && state.repo == repo) {
                state.sha = answer["content"].asJsonObject["sha"].asString
                state.saved = text
                state.dirty = state.text != text
            }
            val sha = answer["commit"].asJsonObject["sha"].asString
            BuildWatch.watch(vm.getApplication(), repo, sha = sha)
            done(sha)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            vm.error = if ((e as? ApiException)?.status == 409) vm.t(
                "تغير الملف على GitHub بعد فتحه. انسخ تعديلك، ثم أعد فتح الملف.",
                "The file changed on GitHub since you opened it. Copy your edit, then open it again.",
            ) else e.message ?: e.javaClass.simpleName
        } finally {
            state.saving = false
        }
    }
}

/** The whole branch in one request, grouped by folder. Null when GitHub cuts a very large tree short. */
private suspend fun loadTree(vm: MainViewModel): Map<String, List<RepoEntry>>? {
    val repo = vm.repoName() ?: return null
    val branch = vm.branch.trim().ifEmpty { "main" }
    val json = vm.withApi { api -> api.get("/repos/$repo/git/trees/${encode(branch)}?recursive=1") }
    if (json["truncated"]?.asBoolean == true) return null
    return json["tree"].asJsonArray.map { it.asJsonObject }
        .map { RepoEntry(it["path"].asString.substringAfterLast('/'), it["path"].asString, it["type"].asString == "tree", it["size"]?.asLong ?: 0) }
        .filter { it.isFolder || it.size >= 0 }
        .groupBy { it.path.substringBeforeLast('/', "") }
        .mapValues { (_, list) -> list.sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() })) }
}

/** Follows folders that hold nothing but one other folder. */
private fun deepest(tree: Map<String, List<RepoEntry>>, start: String): String {
    var path = start
    while (true) path = tree[path]?.singleOrNull()?.takeIf { it.isFolder }?.path ?: return path
}

/** The nearest folder above that has something to choose from. */
private fun above(tree: Map<String, List<RepoEntry>>?, path: String): String {
    var parent = path.substringBeforeLast('/', "")
    while (parent.isNotEmpty() && tree?.get(parent)?.singleOrNull()?.isFolder == true) parent = parent.substringBeforeLast('/', "")
    return parent
}

@Composable
private fun FilePicker(vm: MainViewModel, onClose: () -> Unit, onPick: (String) -> Unit) {
    var path by remember { mutableStateOf(vm.editor.path?.substringBeforeLast('/', "").orEmpty()) }
    var tree by remember { mutableStateOf<Map<String, List<RepoEntry>>?>(null) }
    var entries by remember { mutableStateOf<List<RepoEntry>?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        error = null; loaded = false
        try {
            tree = loadTree(vm)
            tree?.let { if (path !in it) path = "" }
            if (path.isEmpty()) tree?.let { path = deepest(it, "") }
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
    }
    LaunchedEffect(path, loaded) {
        if (!loaded) return@LaunchedEffect
        val all = tree
        if (all != null) entries = all[path].orEmpty()
        else {
            // Very large repositories are listed one folder at a time.
            entries = null; error = null
            try {
                entries = vm.listRepo(path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
        }
    }
    Sheet(vm.t("اختر ملفًا", "Choose a file"), onClose, vm.t("إغلاق", "Close")) {
        MovingText("${vm.repo} /$path")
        // At the top of a compacted repository there is nothing above to go to.
        val up = above(tree, path)
        if (path.isNotEmpty() && tree?.let { deepest(it, "") } != path) TextButton(onClick = { path = up }) {
            IconLabel(R.drawable.gh_up, vm.t("المجلد الأعلى", "Parent folder"))
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { attempt++ }) { Text(vm.t("إعادة المحاولة", "Retry")) }
        }
        if (entries == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        entries?.let { list ->
            LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                items(list) { entry ->
                    // A chain of single folders is one row, such as src/main/java.
                    val target = if (entry.isFolder) tree?.let { deepest(it, entry.path) } ?: entry.path else entry.path
                    val label = if (path.isEmpty()) target else target.removePrefix("$path/")
                    Row(
                        Modifier.fillMaxWidth().clickable { if (entry.isFolder) path = target else onPick(entry.path) }.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Glyph(if (entry.isFolder) R.drawable.gh_folder else R.drawable.gh_file, MaterialTheme.colorScheme.primary, 18.dp)
                        Text("⁦$label⁩", Modifier.weight(1f).padding(horizontal = 10.dp))
                    }
                }
            }
        }
    }
}

/** One left-to-right line that scrolls by itself when it does not fit. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MovingText(text: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE), maxLines = 1,
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One toolbar tile: icon above label, filled when its option is on. */
@Composable
private fun RowScope.Tool(icon: Int, label: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tone = when {
        !enabled -> scheme.outline
        selected -> scheme.onPrimary
        else -> scheme.primary
    }
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (selected && enabled) scheme.primary else scheme.surface)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Glyph(icon, tone, 18.dp)
        Text(label, color = tone, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun EditorScreen(vm: MainViewModel) {
    val state = vm.editor
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var committing by remember { mutableStateOf(false) }
    // What to do once the user agrees to lose the unsaved edit.
    var discard by remember { mutableStateOf<(() -> Unit)?>(null) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(0) }
    var view by remember { mutableStateOf<CodeView?>(null) }

    // Another account must not see the previous account's open file.
    LaunchedEffect(vm.login) { if (state.path != null && state.account != vm.login) state.close() }

    fun find(): List<Int> = findAll(state.text, query, !matchCase)
    fun go(step: Int) {
        val found = find()
        if (found.isEmpty()) return
        current = Math.floorMod(current + step, found.size)
        view?.show(found[current], query.length)
    }
    fun leave(action: () -> Unit) { if (state.dirty) discard = action else action() }

    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val path = state.path
        // Five equal tiles that always fit, so none is scrolled out of sight.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tool(R.drawable.gh_folder, vm.t("فتح", "Open")) {
                if (vm.repo.isBlank()) vm.error = vm.t("اختر مستودعًا من تبويب المستودع أولًا", "Choose a repository in the Repo tab first")
                else leave { picking = true }
            }
            Tool(R.drawable.gh_search, vm.t("بحث", "Search"), enabled = path != null, selected = searching) {
                searching = !searching
                if (!searching) view?.search("", true)
            }
            Tool(R.drawable.gh_wrap, vm.t("التفاف", "Wrap"), enabled = path != null, selected = state.wrap) { state.wrap = !state.wrap }
            Tool(R.drawable.gh_undo, vm.t("تراجع", "Undo"), enabled = path != null) {
                if (state.history.isNotEmpty()) state.set(state.history.removeAt(state.history.lastIndex))
            }
            Tool(R.drawable.gh_x, vm.t("إغلاق", "Close"), enabled = path != null) { leave { state.close(); searching = false } }
        }
        if (state.loading || state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (path == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.t("افتح ملفًا من المستودع لتعديله", "Open a repository file to edit it"), color = scheme.onSurfaceVariant)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surface).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "⁦${if (state.dirty) "* " else ""}${path.substringAfterLast('/')}⁩",
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    MovingText(path)
                    Text("⁦${state.repo} @ ${state.branch}⁩", fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(onClick = { committing = true }, enabled = state.dirty && !state.saving) { IconLabel(R.drawable.gh_commit, "Commit") }
            }
            if (searching) {
                val count = remember(query, matchCase, state.edits) { findAll(state.text, query, !matchCase).size }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(scheme.surface).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            query, { query = it; current = 0; view?.search(it, !matchCase) }, Modifier.weight(1f), singleLine = true,
                            shape = RoundedCornerShape(14.dp), placeholder = { Text(vm.t("بحث", "Find")) },
                            leadingIcon = { Glyph(R.drawable.gh_search, scheme.onSurfaceVariant, 16.dp) },
                            suffix = { Text(if (count == 0) "0" else "⁦${minOf(current + 1, count)}/$count⁩", fontSize = 12.sp) },
                        )
                        IconButton(onClick = { go(-1) }, enabled = count > 0) { Glyph(R.drawable.gh_up, size = 18.dp) }
                        IconButton(onClick = { go(1) }, enabled = count > 0) { Glyph(R.drawable.gh_down, size = 18.dp) }
                    }
                    OutlinedTextField(
                        replacement, { replacement = it }, Modifier.fillMaxWidth(), singleLine = true,
                        shape = RoundedCornerShape(14.dp), placeholder = { Text(vm.t("استبدال بـ", "Replace with")) },
                        leadingIcon = { Glyph(R.drawable.gh_sync, scheme.onSurfaceVariant, 16.dp) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = matchCase, onClick = { matchCase = !matchCase; current = 0; view?.search(query, !matchCase) }, label = { Text("Aa") })
                        OutlinedButton(
                            onClick = {
                                val found = find()
                                if (found.isEmpty()) return@OutlinedButton
                                current = current.coerceIn(0, found.lastIndex)
                                val at = found[current]
                                state.remember(state.text, always = true)
                                state.set(state.text.replaceRange(at, at + query.length, replacement))
                                // Continue after the replaced text, even if it contains the search term.
                                current = find().indexOfFirst { it >= at + replacement.length }.coerceAtLeast(0)
                            },
                            enabled = count > 0, modifier = Modifier.weight(1f),
                        ) { Text(vm.t("استبدال", "Replace"), maxLines = 1) }
                        Button(
                            onClick = {
                                val found = find()
                                if (found.isEmpty()) return@Button
                                state.remember(state.text, always = true)
                                state.set(state.text.replace(query, replacement, ignoreCase = !matchCase))
                                current = 0
                                Toast.makeText(context, vm.t("استُبدل: ", "Replaced: ") + found.size, Toast.LENGTH_SHORT).show()
                            },
                            enabled = count > 0, modifier = Modifier.weight(1f),
                        ) { Text(vm.t("الكل", "All") + " ($count)", maxLines = 1) }
                    }
                }
            }
            // A new view per file; replaced text is pushed into it without losing the scroll position.
            key(path) {
                var shown by remember { mutableStateOf(-1) }
                AndroidView(
                    factory = { CodeView(it).also { created -> view = created } },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color(0xFF0D1117)),
                    update = { editor ->
                        editor.fileName = path
                        editor.onChanged = { value -> state.remember(state.text); state.change(value) }
                        if (shown != state.version) {
                            shown = state.version
                            val x = editor.scrollX
                            val y = editor.scrollY
                            val cursor = editor.selectionStart
                            editor.load(state.text)
                            editor.setSelection(cursor.coerceIn(0, state.text.length))
                            editor.post { editor.scrollTo(x, y) }
                        }
                        editor.wrap(state.wrap)
                        editor.search(if (searching) query else "", !matchCase)
                    },
                )
            }
        }
    }

    if (picking) FilePicker(vm, onClose = { picking = false }) { picked ->
        picking = false
        scope.launch { open(vm, picked) }
    }
    discard?.let { action ->
        AppDialog(
            icon = R.drawable.gh_alert, tone = MaterialTheme.colorScheme.error,
            title = vm.t("تعديل غير محفوظ", "Unsaved changes"), message = vm.t("ستفقد تعديلاتك على هذا الملف.", "Your edits to this file will be lost."),
            confirm = vm.t("تجاهل", "Discard"), onConfirm = { discard = null; state.set(state.saved); action() },
            cancel = vm.t("إلغاء", "Cancel"), onDismiss = { discard = null },
        )
    }
    if (committing) {
        var message by remember { mutableStateOf("Update " + state.path.orEmpty().substringAfterLast('/')) }
        Sheet("Commit", { committing = false }, vm.t("إلغاء", "Cancel")) {
            Text("\u2066${state.repo} @ ${state.branch}\u2069", fontSize = 12.sp)
            OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth(), label = { Text(vm.t("رسالة الـ commit", "Commit message")) })
            Button(
                onClick = {
                    committing = false
                    context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view?.windowToken, 0)
                    val app = context.applicationContext
                    commit(vm, message.trim()) { sha -> Toast.makeText(app, "Commit ${sha.take(7)}", Toast.LENGTH_LONG).show() }
                },
                enabled = message.isNotBlank(), modifier = Modifier.fillMaxWidth(),
            ) { Text(vm.t("حفظ ورفع", "Commit and push")) }
        }
    }
}
