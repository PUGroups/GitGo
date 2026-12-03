package com.gitpusher.app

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
import kotlinx.coroutines.CancellationException

private class Listing(val entries: List<RepoEntry>? = null, val error: String? = null)

/** Walks the repository's directories. Choosing a folder makes it the destination of added files. */
@Composable
fun RepoBrowser(vm: MainViewModel, onClose: () -> Unit) {
    var path by remember { mutableStateOf(vm.addedFolder.trim().trim('/')) }
    var attempt by remember { mutableStateOf(0) }
    var listing by remember { mutableStateOf(Listing()) }
    LaunchedEffect(path, attempt) {
        listing = Listing()
        listing = try {
            Listing(entries = vm.listRepo(path))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Listing(error = e.message ?: e.javaClass.simpleName)
        }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Column {
                Text(vm.repo, fontSize = 17.sp)
                Text("⁦/$path⁩", color = muted, fontSize = 13.sp)
            }
        },
        text = {
            Column {
                if (path.isNotEmpty()) TextButton(onClick = { path = path.substringBeforeLast('/', "") }) {
                    IconLabel(R.drawable.gh_up, vm.t("المجلد الأعلى", "Parent folder"))
                }
                val entries = listing.entries
                val error = listing.error
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { attempt++ }) { IconLabel(R.drawable.gh_sync, vm.t("إعادة المحاولة", "Retry")) }
                } else if (entries == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                        items(entries) { entry ->
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = entry.isFolder) { path = entry.path }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Glyph(if (entry.isFolder) R.drawable.gh_folder else R.drawable.gh_file, if (entry.isFolder) MaterialTheme.colorScheme.primary else muted, 18.dp)
                                Text(entry.name, Modifier.weight(1f).padding(horizontal = 10.dp), color = if (entry.isFolder) MaterialTheme.colorScheme.onSurface else muted)
                                if (!entry.isFolder) Text(if (entry.size < 1024) "${entry.size} B" else "${entry.size / 1024} KB", color = muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        // A typed folder that does not exist yet stays as it is unless one is chosen here.
        confirmButton = {
            TextButton(onClick = { vm.editFolder(path); onClose() }, enabled = listing.entries != null) {
                Text(vm.t("اختيار هذا المجلد", "Use this folder"))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(vm.t("إغلاق", "Close")) } },
    )
}
