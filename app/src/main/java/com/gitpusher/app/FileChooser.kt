package com.gitpusher.app

import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/**
 * The app's own file chooser. It reads through the storage permission, so it does not depend on the
 * system picker, which on some phones hands out files that it then refuses to open.
 * [extensions] limits the files shown (empty means all); [onSystem] opens the system picker instead.
 */
@Composable
fun FileChooser(
    vm: MainViewModel, extensions: Set<String>, multiple: Boolean,
    onDismiss: () -> Unit, onSystem: () -> Unit, onPick: (List<File>) -> Unit,
) {
    val root = remember { Environment.getExternalStorageDirectory() }
    var folder by remember { mutableStateOf(root) }
    val chosen = remember { mutableStateListOf<File>() }
    val children = remember(folder) {
        folder.listFiles()
            ?.filter { !it.isHidden && (it.isDirectory || extensions.isEmpty() || it.extension.lowercase() in extensions) }
            // Folders first, then the newest files.
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { if (it.isDirectory) 0L else -it.lastModified() }, { it.name.lowercase() }))
            .orEmpty()
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Sheet(if (folder == root) vm.t("ذاكرة الهاتف", "Phone storage") else folder.name, onDismiss, vm.t("إلغاء", "Cancel")) {
        if (folder != root) TextButton(onClick = { folder = folder.parentFile ?: root }) { IconLabel(R.drawable.gh_up, vm.t("المجلد الأعلى", "Parent folder")) }
        else TextButton(onClick = { folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }) {
            IconLabel(R.drawable.gh_download, "Download")
        }
        LazyColumn(Modifier.fillMaxWidth().height(340.dp)) {
            items(children, key = { it.absolutePath }) { child ->
                val toggle = { if (child in chosen) { chosen.remove(child); Unit } else { chosen.add(child); Unit } }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        when {
                            child.isDirectory -> folder = child
                            multiple -> toggle()
                            else -> onPick(listOf(child))
                        }
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(if (child.isDirectory) R.drawable.gh_folder else R.drawable.gh_file, if (child.isDirectory) MaterialTheme.colorScheme.primary else muted, 20.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("\u2068${child.name}\u2069")
                        if (child.isFile) Text("\u2066${(child.length() + 1023) / 1024} KB\u2069", color = muted, fontSize = 11.sp)
                    }
                    if (multiple && child.isFile) Checkbox(child in chosen, { toggle() })
                }
            }
        }
        if (children.isEmpty()) Text(vm.t("لا توجد ملفات مناسبة هنا", "No matching files here"), color = muted)
        if (multiple) Button(onClick = { onPick(chosen.toList()) }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("إضافة", "Add") + " (${chosen.size})")
        }
        TextButton(onClick = onSystem, modifier = Modifier.fillMaxWidth()) { Text(vm.t("مكان آخر (منتقي النظام)", "Somewhere else (system picker)")) }
    }
}
