package com.gitpusher.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The arrow in the header with the percentage, its panel, and the "download complete" message. */
@Composable
fun DownloadsButton(vm: MainViewModel) {
    val context = LocalContext.current
    val storage = rememberStorageAccess()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    val name = Downloads.name ?: return
    val state = Downloads.state
    val percent = Downloads.percent
    val tone = when (state) {
        DownloadState.FAILED -> MaterialTheme.colorScheme.error
        DownloadState.STOPPED -> Color(0xFFF5A524)
        else -> MaterialTheme.colorScheme.primary
    }
    IconButton(onClick = { open = true }) {
        Box(contentAlignment = Alignment.Center) {
            if (state == DownloadState.RUNNING) {
                if (percent >= 0) CircularProgressIndicator(progress = { percent / 100f }, modifier = Modifier.size(40.dp), strokeWidth = 3.dp)
                else CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 3.dp)
            }
            // The ring alone shows progress here; the number is in the panel and the notification.
            Glyph(R.drawable.gh_download, tone, 20.dp)
        }
    }
    if (open) Sheet(vm.t("التنزيل", "Download"), { open = false }, vm.t("إغلاق", "Close")) {
        Text("⁦$name⁩")
        Text(
            when (state) {
                DownloadState.RUNNING -> vm.t("جارٍ التنزيل", "Downloading") + if (percent >= 0) " $percent%" else "…"
                DownloadState.DONE -> vm.t("اكتمل", "Complete")
                DownloadState.FAILED -> vm.t("فشل: ", "Failed: ") + Downloads.error.orEmpty()
                DownloadState.STOPPED -> vm.t("أُوقف", "Stopped")
            },
            color = tone,
        )
        if (state == DownloadState.RUNNING) {
            if (percent >= 0) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (Downloads.detail.isNotEmpty()) Text("\u2066${Downloads.detail}\u2069", fontSize = 13.sp)
            OutlinedButton(onClick = { Downloads.stop(context) }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_x, vm.t("إيقاف", "Stop")) }
        }
        if (state == DownloadState.FAILED || state == DownloadState.STOPPED) {
            Button(onClick = { if (storage.granted) Downloads.retry() else vm.askStorage = true }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_sync, vm.t("إعادة المحاولة", "Retry")) }
        }
        if (state != DownloadState.DONE) TextButton(
            onClick = {
                val link = Downloads.directLink ?: return@TextButton
                scope.launch {
                    try {
                        // The signed link carries no account token.
                        val url = link()
                        Downloads.stop(context)
                        uri.openUri(url)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        vm.error = e.message
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(vm.t("التنزيل عبر المتصفح", "Download in browser")) }
        if (state == DownloadState.DONE) {
            Downloads.file?.let { Text("⁦${it.absolutePath}⁩", fontSize = 12.sp) }
            Button(onClick = { Downloads.open(context) }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_file, vm.t("فتح", "Open")) }
        }
    }
    if (Downloads.announce) AppDialog(
        icon = R.drawable.gh_check, tone = Color(0xFF2EA66B),
        title = vm.t("اكتمل التنزيل", "Download complete"), message = "⁦${Downloads.file?.name}⁩",
        confirm = vm.t("فتح", "Open"), onConfirm = { Downloads.announce = false; Downloads.open(context) },
        cancel = vm.t("لاحقًا", "Later"), onDismiss = { Downloads.announce = false },
    )
}
