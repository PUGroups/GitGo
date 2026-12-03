package com.gitpusher.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun JsonObject.str(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()

private class Pull(val number: Int, val title: String, val author: String, val head: String, val base: String, val sha: String, val draft: Boolean, val url: String)

@Composable
fun ManageButtons(vm: MainViewModel) {
    var pulls by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { pulls = true }, modifier = Modifier.weight(1f)) { IconLabel(R.drawable.gh_branch, "Pull requests") }
        OutlinedButton(onClick = { about = true }, modifier = Modifier.weight(1f)) { IconLabel(R.drawable.gh_repo, vm.t("تعديل About", "Edit About")) }
    }
    if (pulls) PullsDialog(vm) { pulls = false }
    if (about) AboutDialog(vm) { about = false }
}

@Composable
internal fun Sheet(title: String, onClose: () -> Unit, closeLabel: String, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                TextButton(onClick = onClose) { Text(closeLabel) }
            }
        }
    }
}

@Composable
private fun PullsDialog(vm: MainViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var pulls by remember { mutableStateOf<List<Pull>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    // The pull request waiting for confirmation; true = merge, false = approve.
    var asking by remember { mutableStateOf<Pair<Pull, Boolean>?>(null) }

    LaunchedEffect(reload) {
        pulls = try {
            vm.withRepo { api, base ->
                api.call("GET", "$base/pulls?state=open&per_page=30").asJsonArray.map { it.asJsonObject }.map { p ->
                    val head = p["head"].asJsonObject
                    Pull(
                        p["number"].asInt, p.str("title"), p["user"].asJsonObject.str("login"), head.str("ref"),
                        p["base"].asJsonObject.str("ref"), head.str("sha"), p["draft"].asBoolean, p.str("html_url"),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message
            emptyList()
        }
    }

    fun act(pull: Pull, merge: Boolean) {
        busy = true
        message = null
        scope.launch {
            try {
                vm.withRepo { api, base ->
                    // The commit id makes GitHub refuse if the branch changed after this list was loaded.
                    if (merge) api.call("PUT", "$base/pulls/${pull.number}/merge", mapOf("sha" to pull.sha))
                    else api.call("POST", "$base/pulls/${pull.number}/reviews", mapOf("event" to "APPROVE", "commit_id" to pull.sha))
                }
                message = "#${pull.number}: " + if (merge) vm.t("تم الدمج", "Merged") else vm.t("تمت الموافقة", "Approved")
                reload++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "#${pull.number}: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    Sheet("Pull requests", onClose, vm.t("إغلاق", "Close")) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        val list = pulls
        if (list == null || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (list != null && list.isEmpty()) Text(vm.t("لا توجد طلبات مفتوحة", "No open pull requests"), color = muted)
        list?.forEach { pull ->
            Text("#${pull.number} ${pull.title}", fontWeight = FontWeight.Bold)
            Text("⁦@${pull.author} · ${pull.head} -> ${pull.base}⁩", color = muted, fontSize = 12.sp)
            TextButton(onClick = { uri.openUri("${pull.url}/files") }) { IconLabel(R.drawable.gh_eye, vm.t("مراجعة التغييرات", "Review changes")) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { asking = pull to false }, enabled = !busy && !pull.draft) { Text(vm.t("موافقة", "Approve")) }
                Button(onClick = { asking = pull to true }, enabled = !busy && !pull.draft) { Text(vm.t("دمج", "Merge")) }
            }
            if (pull.draft) Text(vm.t("مسودة", "Draft"), color = muted, fontSize = 12.sp)
            HorizontalDivider()
        }
    }

    asking?.let { (pull, merge) ->
        AppDialog(
            icon = R.drawable.gh_alert, tone = Color(0xFFF5A524),
            title = if (merge) vm.t("دمج الطلب", "Merge pull request") else vm.t("الموافقة على الطلب", "Approve pull request"),
            message = "#${pull.number} ${pull.title}\n⁦${pull.head} -> ${pull.base}⁩\n" +
                vm.t("راجع التغييرات قبل المتابعة.", "Review the changes before you continue."),
            confirm = vm.t("متابعة", "Continue"), onConfirm = { asking = null; act(pull, merge) },
            cancel = vm.t("إلغاء", "Cancel"), onDismiss = { asking = null },
        )
    }
}

@Composable
private fun AboutDialog(vm: MainViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var description by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var topics by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val repo = vm.withRepo { api, base -> api.get(base) }
            description = repo.str("description")
            website = repo.str("homepage")
            topics = repo["topics"]?.asJsonArray?.joinToString(" ") { it.asString }.orEmpty()
            loaded = true // saving stays disabled otherwise, so a failed load cannot erase the details
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message
        }
        busy = false
    }

    fun save() {
        val names = topics.lowercase().split(' ', ',', '،', '\n').map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.distinct()
        if (names.size > 20 || names.any { !it.matches(Regex("[a-z0-9][a-z0-9-]{0,49}")) }) {
            message = vm.t("المواضيع: حتى 20، بحروف إنجليزية وأرقام وشرطة فقط", "Topics: up to 20, only a-z, 0-9 and hyphens")
            return
        }
        busy = true
        message = null
        scope.launch {
            try {
                vm.withRepo { api, base ->
                    api.call("PATCH", base, mapOf("description" to description.trim(), "homepage" to website.trim()))
                    api.call("PUT", "$base/topics", mapOf("names" to names))
                }
                message = vm.t("تم الحفظ", "Saved")
                vm.reloadRepoInfo()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message
            } finally {
                busy = false
            }
        }
    }

    Sheet(vm.t("تفاصيل المستودع", "Repository details"), onClose, vm.t("إغلاق", "Close")) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("About") }, minLines = 3)
        OutlinedTextField(website, { website = it }, Modifier.fillMaxWidth(), label = { Text(vm.t("الموقع", "Website")) }, singleLine = true)
        OutlinedTextField(topics, { topics = it }, Modifier.fillMaxWidth(), label = { Text("Topics") }, minLines = 2)
        Text(vm.t("افصل المواضيع بمسافة، مثل: android kotlin", "Separate topics with spaces, e.g. android kotlin"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Button(onClick = ::save, enabled = loaded && !busy, modifier = Modifier.fillMaxWidth()) { Text(vm.t("حفظ", "Save")) }
    }
}
