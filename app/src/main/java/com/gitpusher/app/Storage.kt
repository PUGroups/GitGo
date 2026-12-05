package com.gitpusher.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import java.io.File

class StorageAccess(val granted: Boolean, val request: () -> Unit)

/** Raised every time the app comes back to the screen, so permissions are read again. */
internal var storageChecks by mutableStateOf(0)

internal fun hasStorageAccess(context: Context) =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
    else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

/** Android 11+ grants this on a settings screen; older versions show a normal permission dialog. */
@Composable
fun rememberStorageAccess(): StorageAccess {
    val context = LocalContext.current
    var granted by remember(storageChecks) { mutableStateOf(hasStorageAccess(context)) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { granted = hasStorageAccess(context) }
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = hasStorageAccess(context)
        val activity = context as? android.app.Activity
        if (!allowed && activity?.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE) == false) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }
    }
    return StorageAccess(granted) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
            } catch (e: ActivityNotFoundException) {
                // Some devices only offer the list of all apps.
                try { settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (e2: ActivityNotFoundException) { }
            }
        } else dialog.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

/** Shown at the top of the files tab until the permission is granted. */
@Composable
fun StorageCard(vm: MainViewModel) {
    val storage = rememberStorageAccess()
    if (storage.granted) return
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(vm.t("إذن التخزين غير ممنوح", "Storage access is not granted"), fontWeight = FontWeight.Bold)
            Text(vm.t("أزرار الملفات والتنزيل لا تعمل دونه.", "File and download buttons need it."), fontSize = 13.sp)
            Button(onClick = storage.request, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_key, vm.t("منح إذن التخزين", "Allow storage access")) }
        }
    }
}

@Composable
fun FolderBrowser(vm: MainViewModel, onDismiss: () -> Unit, confirm: String? = null, onPick: (File) -> Unit) {
    val root = remember { Environment.getExternalStorageDirectory() }
    var folder by remember { mutableStateOf(root) }
    val children = remember(folder) {
        folder.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase() }.orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (folder == root) vm.t("ذاكرة الهاتف", "Phone storage") else folder.name) },
        text = {
            Column {
                if (folder != root) TextButton(onClick = { folder = folder.parentFile ?: root }) { IconLabel(R.drawable.gh_up, vm.t("المجلد الأعلى", "Parent folder")) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(children) { child ->
                        Row(Modifier.fillMaxWidth().clickable { folder = child }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(R.drawable.gh_folder, MaterialTheme.colorScheme.primary, 20.dp)
                            Text(child.name, Modifier.padding(horizontal = 10.dp))
                        }
                    }
                }
                if (children.isEmpty()) Text(vm.t("لا توجد مجلدات فرعية", "No subfolders"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        // The whole storage root cannot be picked, only a folder inside it.
        confirmButton = { TextButton(onClick = { onPick(folder) }, enabled = folder != root) { Text(confirm ?: vm.t("أضف هذا المجلد", "Add this folder")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(vm.t("إلغاء", "Cancel")) } },
    )
}
