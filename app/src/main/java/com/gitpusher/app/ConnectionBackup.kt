package com.gitpusher.app

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gitpusher.app.core.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val MIN_PASSWORD = 8
private const val MAX_FILE = 65_536

@Composable
private fun PasswordBox(value: String, onChange: (String) -> Unit, label: String) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
)

/** Export and import of the connection (access token and chosen repository) as an encrypted file. */
@Composable
fun ConnectionBackup(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var incoming by remember { mutableStateOf<ByteArray?>(null) }
    var working by remember { mutableStateOf(false) }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val data = vm.exportData
        vm.exportData = null
        if (uri != null && data != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(data) } }
                Toast.makeText(context, vm.t("تم التصدير", "Exported"), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                vm.error = e.message
            }
        }
    }
    fun read(uri: Uri) {
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        // Read a bounded amount: any file can be picked here.
                        val buffer = ByteArray(MAX_FILE + 1)
                        var size = 0
                        while (size < buffer.size) {
                            val read = input.read(buffer, size, buffer.size - size)
                            if (read < 0) break
                            size += read
                        }
                        if (size > MAX_FILE) throw IOException()
                        buffer.copyOf(size)
                    }
                }
                if (Vault.isSealed(data)) incoming = data
                else vm.error = vm.t("هذا ليس ملف اتصال من GitGoUp", "This is not a GitGoUp connection file")
            } catch (e: Exception) {
                vm.error = vm.t("تعذرت قراءة الملف", "Could not read the file")
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) read(uri) }
    val storage = rememberStorageAccess()
    var choosing by remember { mutableStateOf(false) }
    if (choosing) FileChooser(
        vm, setOf("ggu"), multiple = false, onDismiss = { choosing = false },
        onSystem = { choosing = false; pick.launch(arrayOf("*/*")) },
    ) { files -> choosing = false; read(Uri.fromFile(files.first())) }

    Section(vm.t("نقل الاتصال", "Move connection"), R.drawable.gh_key) {
        Text(
            vm.t("ملف مشفر بكلمة مرور يحوي التوكن والمستودع المختار والمفضلة.", "A password encrypted file with your token, repository and favorites."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
        )
        if (vm.login != null) Button(onClick = { exporting = true }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(R.drawable.gh_upload, vm.t("تصدير", "Export"))
        }
        OutlinedButton(onClick = { if (storage.granted) choosing = true else pick.launch(arrayOf("*/*")) }, enabled = !vm.busy && !vm.signingIn, modifier = Modifier.fillMaxWidth()) {
            IconLabel(R.drawable.gh_download, vm.t("استيراد", "Import"))
        }
    }

    if (exporting) {
        var password by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        Sheet(vm.t("تصدير الاتصال", "Export connection"), { exporting = false }, vm.t("إلغاء", "Cancel")) {
            Text(
                vm.t(
                    "تحذير: من يملك الملف وكلمة المرور يتحكم في مستودعاتك. لا ترسله لأحد ولا ترفعه إلى مستودع.",
                    "Warning: whoever has the file and its password controls your repositories. Do not share or commit it.",
                ),
                color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
            )
            PasswordBox(password, { password = it }, vm.t("كلمة مرور (8 أحرف على الأقل)", "Password (at least 8 characters)"))
            PasswordBox(again, { again = it }, vm.t("أعد كتابتها", "Repeat it"))
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(
                onClick = {
                    working = true
                    scope.launch {
                        val text = vm.connectionText()
                        if (text != null) {
                            vm.exportData = withContext(Dispatchers.Default) { Vault.seal(text, password) }
                            create.launch("gitgoup-connection.ggu")
                        }
                        working = false
                        exporting = false
                    }
                },
                enabled = !working && password.length >= MIN_PASSWORD && password == again, modifier = Modifier.fillMaxWidth(),
            ) { Text(vm.t("اختيار مكان الحفظ", "Choose where to save")) }
        }
    }

    incoming?.let { data ->
        var password by remember(data) { mutableStateOf("") }
        var wrong by remember(data) { mutableStateOf(false) }
        Sheet(vm.t("استيراد الاتصال", "Import connection"), { incoming = null }, vm.t("إلغاء", "Cancel")) {
            if (vm.login != null) Text(vm.t("سيحل محل الحساب المتصل الآن.", "It replaces the connected account."), fontSize = 13.sp)
            PasswordBox(password, { password = it; wrong = false }, vm.t("كلمة مرور الملف", "File password"))
            if (wrong) Text(vm.t("كلمة المرور خاطئة أو الملف تالف", "Wrong password or damaged file"), color = MaterialTheme.colorScheme.error)
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(
                onClick = {
                    working = true
                    scope.launch {
                        val text = withContext(Dispatchers.Default) { Vault.open(data, password) }
                        working = false
                        if (text != null && vm.importConnection(text)) incoming = null else wrong = true
                    }
                },
                enabled = !working && password.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
            ) { Text(vm.t("استيراد", "Import")) }
        }
    }
}
