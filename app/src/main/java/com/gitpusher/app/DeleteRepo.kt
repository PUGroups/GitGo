package com.gitpusher.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gitpusher.app.core.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Deleting needs two steps: opening the warning, then typing the full repository name. */
@Composable
fun DeleteRepoButton(vm: MainViewModel, fullName: String) {
    var open by remember(fullName) { mutableStateOf(false) }
    val danger = MaterialTheme.colorScheme.error
    OutlinedButton(
        onClick = { open = true }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = danger),
    ) { IconLabel(R.drawable.gh_alert, vm.t("حذف المستودع", "Delete repository")) }
    if (open) DeleteRepoDialog(vm, fullName) { open = false }
}

@Composable
private fun DeleteRepoDialog(vm: MainViewModel, fullName: String, onClose: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var forbidden by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val danger = MaterialTheme.colorScheme.error
    Sheet(vm.t("حذف المستودع نهائيًا", "Delete repository for good"), { if (!busy) onClose() }, vm.t("إلغاء", "Cancel")) {
        Text(
            vm.t(
                "تحذير: سيُحذف الكود وتاريخه والإصدارات وملفاتها والتاغات وطلبات السحب والمشاكل. لا يمكنك التراجع من التطبيق.",
                "Warning: code, history, releases and their files, tags, pull requests and issues are deleted. The app cannot undo this.",
            ),
            color = danger, fontWeight = FontWeight.Bold,
        )
        Text(vm.t("للتأكيد اكتب اسم المستودع كاملًا:", "To confirm, type the full repository name:"), fontSize = 13.sp)
        Text("⁦$fullName⁩", fontWeight = FontWeight.Bold)
        OutlinedTextField(
            typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy, isError = typed.isNotEmpty() && typed != fullName,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = danger, fontSize = 13.sp) }
        if (forbidden) TextButton(onClick = { uri.openUri("https://github.com/settings/tokens/new?scopes=repo,workflow,delete_repo&description=GitGoUp") }) {
            IconLabel(R.drawable.gh_key, vm.t("إنشاء توكن بصلاحية الحذف", "Create a token that can delete"))
        }
        Button(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        // The name captured when the dialog opened, not whatever the field holds now.
                        vm.deleteRepository(fullName)
                        onClose()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        forbidden = (e as? ApiException)?.status == 403
                        error = if (forbidden) vm.t(
                            "رُفض الحذف: التوكن يحتاج صلاحية delete_repo، أو Administration للتوكن Fine-grained، وأن تملك المستودع.",
                            "Refused: the token needs delete_repo (or Administration for fine-grained), and you must own the repository.",
                        ) else e.message
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = typed == fullName && !busy, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = danger),
        ) { Text(vm.t("أفهم العواقب، احذف", "I understand, delete")) }
    }
}
