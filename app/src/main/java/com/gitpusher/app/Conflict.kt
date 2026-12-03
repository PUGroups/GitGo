package com.gitpusher.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "name (1).ext", counting up until [taken] says the name is free. */
fun freeName(name: String, taken: (String) -> Boolean): String {
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var n = 1
    while (taken("$stem ($n)$ext")) n++
    return "$stem ($n)$ext"
}

/**
 * Asks what to do with a name that already exists. [onSkip] and the others receive whether the choice
 * covers all remaining files; [onRename] gets null then, meaning each file is numbered automatically.
 */
@Composable
fun ConflictDialog(
    vm: MainViewModel, name: String, suggestion: String, taken: (String) -> Boolean, remaining: Int,
    onReplace: (all: Boolean) -> Unit, onRename: (newName: String?) -> Unit, onSkip: (all: Boolean) -> Unit,
) {
    var typed by remember(name, remaining) { mutableStateOf(suggestion) }
    var all by remember { mutableStateOf(false) }
    val applyAll = all && remaining > 1
    val clean = typed.trim()
    val valid = clean.isNotEmpty() && clean != "." && clean != ".." && clean.none { it in "\\/:*?\"<>|" || it < ' ' } && !taken(clean)
    AlertDialog(
        onDismissRequest = { onSkip(true) },
        icon = { Glyph(R.drawable.gh_alert, Color(0xFFF5A524), 28.dp) },
        title = { Text(vm.t("الملف موجود مسبقًا", "File already exists")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("\u2066$name\u2069", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = !applyAll,
                    isError = !applyAll && !valid, label = { Text(vm.t("الاسم الجديد", "New name")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                if (!applyAll && !valid) Text(vm.t("اسم غير صالح أو مستخدم", "Invalid or already used name"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                if (remaining > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(all, { all = it })
                    Text(vm.t("تطبيق على الكل ($remaining)", "Apply to all ($remaining)"))
                }
                Button(onClick = { onReplace(applyAll) }, modifier = Modifier.fillMaxWidth()) { Text(vm.t("استبدال", "Replace")) }
                OutlinedButton(onClick = { onRename(if (applyAll) null else clean) }, enabled = applyAll || valid, modifier = Modifier.fillMaxWidth()) {
                    Text(vm.t("تغيير الاسم", "Rename"))
                }
                TextButton(onClick = { onSkip(applyAll) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (remaining > 1) vm.t("تخطي", "Skip") else vm.t("إلغاء", "Cancel"))
                }
            }
        },
        confirmButton = {},
    )
}

/** The two places that can meet an existing name: a download and hand-added files. */
@Composable
fun ConflictHost(vm: MainViewModel) {
    Downloads.pending?.let { p ->
        val taken = { n: String -> java.io.File(p.folder, n).exists() }
        ConflictDialog(
            vm, p.name, remember(p) { freeName(p.name, taken) }, taken, 1,
            onReplace = { Downloads.resolve(p.name, replace = true) },
            onRename = { Downloads.resolve(it ?: freeName(p.name, taken), replace = false) },
            onSkip = { Downloads.cancelPending() },
        )
    }
    vm.conflict?.let { c ->
        val file = c.queue.first()
        val folder = file.name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val taken = { n: String -> c.isTaken(folder + n) }
        ConflictDialog(
            vm, file.name, freeName(file.name.substringAfterLast('/'), taken), taken, c.queue.size,
            onReplace = { vm.replaceConflict(it) },
            onRename = { vm.renameConflict(it) },
            onSkip = { vm.skipConflict(it) },
        )
    }
}
