package com.gitpusher.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The arrow in the header with the percentage, its panel, and the "download complete" message. */
@Composable
fun DownloadsButton(vm: MainViewModel) {
    val context = LocalContext.current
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
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(R.drawable.gh_download, tone, if (state == DownloadState.RUNNING && percent >= 0) 14.dp else 22.dp)
                if (state == DownloadState.RUNNING && percent >= 0) Text("$percent%", fontSize = 9.sp, color = tone)
            }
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
            OutlinedButton(onClick = { Downloads.stop(context) }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_x, vm.t("إيقاف", "Stop")) }
        }
        if (state == DownloadState.FAILED || state == DownloadState.STOPPED) {
            Button(onClick = { Downloads.retry() }, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_sync, vm.t("إعادة المحاولة", "Retry")) }
        }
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
