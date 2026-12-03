package com.gitpusher.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gitpusher.app.core.Mode

private val accent = Color(0xFFD97757)
private val muted = Color(0xFFA6A398)
private val colors = darkColorScheme(
    primary = accent, onPrimary = Color(0xFF1A0F0A), background = Color(0xFF0B0B0B), onBackground = Color(0xFFECE9DF),
    surface = Color(0xFF151515), onSurface = Color(0xFFECE9DF), onSurfaceVariant = muted, error = Color(0xFFEF7B73),
)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = colors) {
                CompositionLocalProvider(LocalLayoutDirection provides if (vm.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Screen(vm) }
                }
            }
        }
    }
}

@Composable
private fun Screen(vm: MainViewModel) {
    var confirmForce by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Git Pusher", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = vm::toggleLanguage) { Text(if (vm.arabic) "EN" else "AR") }
        }
        Account(vm)
        if (vm.login != null) {
            Repository(vm)
            ZipFile(vm)
            Method(vm)
            ReleaseCard(vm)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val ready = !vm.busy && vm.fileList?.files?.isNotEmpty() == true
                OutlinedButton(onClick = vm::preview, enabled = ready && vm.mode != Mode.FORCE, modifier = Modifier.weight(1f)) { Text(vm.t("معاينة", "Preview")) }
                Button(
                    onClick = { if (vm.mode == Mode.FORCE) confirmForce = true else vm.push() },
                    enabled = ready, modifier = Modifier.weight(2f),
                ) { Text(vm.t("ارفع الآن", "Push now")) }
            }
        }
        Status(vm)
    }
    if (confirmForce) AlertDialog(
        onDismissRequest = { confirmForce = false },
        text = { Text(vm.t("الرفع الإجباري سيمسح تاريخ الفرع. متابعة؟", "Force push will erase the branch history. Continue?")) },
        confirmButton = { TextButton(onClick = { confirmForce = false; vm.push() }) { Text(vm.t("متابعة", "Continue")) } },
        dismissButton = { TextButton(onClick = { confirmForce = false }) { Text(vm.t("إلغاء", "Cancel")) } },
    )
    vm.error?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.error = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { vm.error = null }) { Text(vm.t("حسنًا", "OK")) } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151515))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, lines: Int = 1) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines)
}

@Composable
private fun Toggle(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title)
            if (hint != null) Text(hint, color = muted, fontSize = 12.sp)
        }
        Switch(checked, onChange)
    }
}

/** Opens Chrome when it is installed, otherwise the default browser. */
private fun openInChrome(context: Context, url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    return try {
        context.startActivity(Intent(intent).setPackage("com.android.chrome")); true
    } catch (e: ActivityNotFoundException) {
        try { context.startActivity(intent); true } catch (e2: ActivityNotFoundException) { false }
    }
}

private fun copyAndOpen(context: Context, vm: MainViewModel, code: String, url: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("GitHub code", code))
    if (!openInChrome(context, url)) vm.error = url
}

@Composable
private fun Account(vm: MainViewModel) {
    val login = vm.login
    if (login != null) {
        Section(vm.t("الحساب", "Account")) {
            Text("✓ @$login", color = Color(0xFF8FD19A))
            TextButton(onClick = vm::logout, enabled = !vm.busy) { Text(vm.t("تسجيل الخروج", "Log out")) }
        }
    } else {
        LoginOption(vm)
        TokenOption(vm)
        if (vm.signingIn) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (vm.hasSavedSession) TextButton(onClick = vm::retrySignIn) { Text(vm.t("إعادة محاولة الجلسة المحفوظة", "Retry saved session")) }
    }
}

@Composable
private fun LoginOption(vm: MainViewModel) {
    val context = LocalContext.current
    val code = vm.device
    LaunchedEffect(code?.deviceCode) {
        if (code != null && vm.openedCode != code.deviceCode) {
            vm.openedCode = code.deviceCode
            copyAndOpen(context, vm, code.userCode, code.url)
        }
    }
    Section(vm.t("١. تسجيل الدخول", "1. Login")) {
        if (code == null) {
            Text(vm.t("تُفتح صفحة GitHub في Chrome لتوافق على التحكم في مستودعاتك.", "GitHub opens in Chrome so you can approve access to your repositories."), color = muted, fontSize = 13.sp)
            if (vm.builtInClientId.isEmpty()) Field("OAuth Client ID", vm.clientId, { vm.clientId = it })
            Button(onClick = vm::startLogin, enabled = !vm.signingIn, modifier = Modifier.fillMaxWidth()) { Text("Login with GitHub") }
        } else {
            Text(vm.t("نُسخ الرمز. الصقه في صفحة GitHub ثم اضغط Authorize وارجع إلى هنا.", "The code is copied. Paste it on the GitHub page, press Authorize, then come back."))
            Text(code.userCode, fontSize = 32.sp, fontFamily = FontFamily.Monospace, color = accent, modifier = Modifier.align(Alignment.CenterHorizontally))
            Button(onClick = { copyAndOpen(context, vm, code.userCode, code.url) }, modifier = Modifier.fillMaxWidth()) {
                Text(vm.t("فتح Chrome مجددًا", "Open Chrome again"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(vm.t("بانتظار الموافقة…", "Waiting for approval…"), Modifier.weight(1f).padding(horizontal = 10.dp))
                TextButton(onClick = vm::cancelLogin) { Text(vm.t("إلغاء", "Cancel")) }
            }
        }
    }
}

@Composable
private fun TokenOption(vm: MainViewModel) {
    val context = LocalContext.current
    // Deliberately not rememberSaveable: the token must not end up in saved instance state.
    var token by remember { mutableStateOf("") }
    fun create(url: String) { if (!openInChrome(context, url)) vm.error = url }
    Section(vm.t("٢. التوكن", "2. Token")) {
        OutlinedTextField(
            token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(vm.t("الصق التوكن هنا", "Paste your token")) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        Button(onClick = { vm.signInWithToken(token) }, enabled = !vm.signingIn, modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("دخول بالتوكن", "Connect with token"))
        }
        Text(vm.t("ليس لديك توكن؟ أنشئه ثم انسخه والصقه أعلاه.", "No token yet? Create one, copy it, and paste it above."), color = muted, fontSize = 13.sp)
        OutlinedButton(onClick = { create("https://github.com/settings/tokens/new?scopes=repo,workflow&description=Git%20Pusher") }, modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("بناء توكن كلاسيك", "Create classic token"))
        }
        OutlinedButton(onClick = { create("https://github.com/settings/personal-access-tokens/new") }, modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("بناء توكن Fine-grained", "Create fine-grained token"))
        }
        Text(vm.t("للتوكن Fine-grained: فعّل Contents و Workflows بصلاحية Read and write.", "Fine-grained: grant Contents and Workflows read and write."), color = muted, fontSize = 12.sp)
    }
}

@Composable
private fun Repository(vm: MainViewModel) {
    var advanced by remember { mutableStateOf(false) }
    var focusList by remember { mutableStateOf(false) }
    Section(vm.t("المستودع", "Repository")) {
        Field("owner/name", vm.repo, { vm.editRepo(it); focusList = true })
        TextButton(onClick = { focusList = !focusList; if (vm.repos.isEmpty()) vm.loadRepos() }) { Text(vm.t("مستودعاتي", "My repositories")) }
        if (focusList) vm.repos.filter { vm.repo.isBlank() || it.contains(vm.repo.trim(), ignoreCase = true) || it == vm.repo }.take(12).forEach { name ->
            Text(name, Modifier.fillMaxWidth().clickable { vm.pickRepo(name); focusList = false }.padding(8.dp))
        }
        Toggle(vm.t("إنشاء مستودع جديد", "Create a new repository"), null, vm.newRepo) { vm.newRepo = it; vm.plan = null }
        if (vm.newRepo) Toggle(vm.t("مستودع خاص", "Private repository"), null, vm.privateRepo) { vm.privateRepo = it }
        Field(vm.t("الفرع", "Branch"), vm.branch, vm::editBranch)
        Field(vm.t("رسالة الـ commit", "Commit message"), vm.message, { vm.message = it })
        TextButton(onClick = { advanced = !advanced }) { Text(vm.t("خيارات متقدمة", "Advanced")) }
        if (advanced) {
            Field(vm.t("اسم صاحب الـ commit (اختياري)", "Author name (optional)"), vm.authorName, { vm.authorName = it })
            Field(vm.t("البريد (اختياري)", "Author email (optional)"), vm.authorEmail, { vm.authorEmail = it })
        }
    }
}

@Composable
private fun ZipFile(vm: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::loadZip) }
    Section(vm.t("ملف المشروع", "Project file")) {
        OutlinedButton(
            onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
        ) { Text(vm.zipName ?: vm.t("اختر ملف .zip", "Choose a .zip file")) }
        vm.fileList?.let { list ->
            Text("${list.files.size} ${vm.t("ملف", "files")} · ${list.skipped} ${vm.t("مُتجاهَل", "skipped")}", color = accent)
            if (list.root.isNotEmpty()) Text(vm.t("أُزيل المجلد الجذر: ", "Root folder removed: ") + list.root, color = muted)
            Code(list.files.take(100).map { it.path } + if (list.files.size > 100) listOf("… +${list.files.size - 100}") else emptyList())
        }
    }
}

@Composable
private fun Code(lines: List<String>) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).background(Color(0xFF0B0B0B), RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()).padding(10.dp)) {
            Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = muted)
        }
    }
}

@Composable
private fun Method(vm: MainViewModel) {
    Section(vm.t("طريقة الرفع", "Upload method")) {
        listOf(
            Triple(Mode.UPDATE, vm.t("تحديث ذكي", "Smart update"), vm.t("يرفع المتغير والجديد ويحافظ على التاريخ", "Changed and new files, keeps history")),
            Triple(Mode.ADD, vm.t("إضافة ملفات جديدة", "Add new files only"), vm.t("لا يعدّل ولا يحذف شيئًا", "Never edits or deletes")),
            Triple(Mode.FORCE, vm.t("رفع إجباري", "Force push"), vm.t("يمسح تاريخ الفرع", "Erases the branch history")),
        ).forEach { (mode, title, hint) ->
            val select = { vm.mode = mode; vm.plan = null }
            Row(Modifier.fillMaxWidth().clickable(onClick = select), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(vm.mode == mode, select)
                Column {
                    Text(title)
                    Text(hint, color = if (mode == Mode.FORCE) MaterialTheme.colorScheme.error else muted, fontSize = 12.sp)
                }
            }
        }
        if (vm.mode == Mode.UPDATE) Toggle(vm.t("حذف الملفات غير الموجودة في الـ zip", "Delete files missing from the zip"), null, vm.deleteMissing) { vm.deleteMissing = it; vm.plan = null }
        Toggle(vm.t("إزالة المجلد الجذر", "Remove root folder"), null, vm.stripRoot, vm::changeStrip)
        Toggle(vm.t("تجاهل الملفات غير اللازمة", "Ignore junk files"), ".git, node_modules, __MACOSX, .DS_Store", vm.skipJunk, vm::changeJunk)
    }
}

@Composable
private fun ReleaseCard(vm: MainViewModel) {
    Section(vm.t("الإصدار (اختياري)", "Release (optional)")) {
        Toggle(vm.t("إنشاء Release", "Create a release"), vm.t("على نفس الـ commit بعد الرفع", "On the same commit, after the push"), vm.makeRelease) { vm.makeRelease = it }
        if (vm.makeRelease) {
            Field(vm.t("وسم الإصدار (Tag) مثل v1.0.0", "Tag, e.g. v1.0.0"), vm.tag, { vm.tag = it })
            Field(vm.t("عنوان الإصدار (اختياري)", "Title (optional)"), vm.releaseName, { vm.releaseName = it })
            Field(vm.t("وصف الإصدار", "Description"), vm.releaseBody, { vm.releaseBody = it }, lines = 5)
            Toggle(vm.t("إصدار تجريبي", "Pre-release"), null, vm.prerelease) { vm.prerelease = it }
            Toggle(vm.t("مسودة", "Draft"), null, vm.draft) { vm.draft = it }
        }
    }
}

@Composable
private fun Status(vm: MainViewModel) {
    val uri = LocalUriHandler.current
    vm.plan?.let { plan ->
        Section(vm.t("المعاينة", "Preview")) {
            Text(vm.t("جديد ${plan.add.size} · معدَّل ${plan.modified.size} · محذوف ${plan.delete.size} · مطابق ${plan.same.size}", "added ${plan.add.size} · modified ${plan.modified.size} · removed ${plan.delete.size} · unchanged ${plan.same.size}"))
            Code(plan.add.take(80).map { "+ ${it.path}" } + plan.modified.take(80).map { "~ ${it.path}" } + plan.delete.take(80).map { "- $it" })
        }
    }
    if (vm.busy || vm.result != null) Section(vm.status.ifEmpty { vm.t("يرجى الانتظار…", "Please wait…") }) {
        LinearProgressIndicator(progress = { vm.percent / 100f }, modifier = Modifier.fillMaxWidth())
        vm.result?.let { done ->
            if (!done.changed) Text(vm.t("لا توجد تغييرات في الملفات", "No file changes"))
            TextButton(onClick = { uri.openUri(done.commitUrl) }) { Text("Commit ${done.sha.take(7)}") }
            done.releaseUrl?.let { url -> TextButton(onClick = { uri.openUri(url) }) { Text(vm.t("فتح الإصدار", "Open release")) } }
            done.releaseError?.let { Text(vm.t("الملفات على GitHub لكن الإصدار فشل، أعد المحاولة بالتحديث الذكي: ", "Files are on GitHub but the release failed, retry with Smart update: ") + it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
