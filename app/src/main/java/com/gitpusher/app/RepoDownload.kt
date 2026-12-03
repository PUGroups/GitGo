package com.gitpusher.app

import android.Manifest
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp

/** Saves the chosen branch of the connected repository as a zip, in a folder picked by the user. */
@Composable
fun RepoZipButton(vm: MainViewModel) {
    val context = LocalContext.current
    val storage = rememberStorageAccess()
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var browsing by remember { mutableStateOf(false) }
    val branch = vm.branch.trim().ifEmpty { "main" }

    FilledTonalButton(
        onClick = {
            if (!storage.granted) storage.request()
            else {
                if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                browsing = true
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { IconLabel(R.drawable.gh_zip, vm.t("تنزيل المستودع ZIP", "Download repository ZIP")) }
    Text(vm.t("الفرع: ", "Branch: ") + "⁦$branch⁩", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)

    if (browsing) FolderBrowser(vm, onDismiss = { browsing = false }, confirm = vm.t("حفظ هنا", "Save here")) { folder ->
        browsing = false
        vm.changeDownloadDir(folder)
        val ref = branch.split('/').joinToString("/") { Uri.encode(it) }
        val address = vm.link("zipball/$ref", "application/vnd.github+json") ?: return@FolderBrowser
        val repo = vm.repo.trim().trimEnd('/').removeSuffix(".git").substringAfterLast('/')
        val started = Downloads.start(context, "$repo-${branch.replace('/', '-')}.zip", folder.absolutePath, address)
        if (!started) Toast.makeText(context, vm.t("انتظر انتهاء التنزيل الحالي", "Wait for the current download"), Toast.LENGTH_SHORT).show()
        else if (Downloads.pending == null) Toast.makeText(context, vm.t("بدأ التنزيل", "Download started"), Toast.LENGTH_SHORT).show()
    }
}
