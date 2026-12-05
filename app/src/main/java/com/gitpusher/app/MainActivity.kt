package com.gitpusher.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import androidx.compose.ui.res.painterResource
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.os.Build
import com.gitpusher.app.core.Mode
import com.gitpusher.app.core.PlannedFile

private val darkColors = darkColorScheme(
    primary = Color(0xFF5AAEFF), onPrimary = Color(0xFF06142E), background = Color(0xFF1B2028), onBackground = Color(0xFFF2F6FF),
    surface = Color(0xFF232A36), onSurface = Color(0xFFF2F6FF), surfaceVariant = Color(0xFF2D3544), onSurfaceVariant = Color(0xFFA3AFC4),
    secondary = Color(0xFFA78BFA), onSecondary = Color(0xFF1E0F4D), secondaryContainer = Color(0xFF2E2A72), onSecondaryContainer = Color(0xFFE2E0FF),
    error = Color(0xFFFF8A80), outline = Color(0xFF66738C),
)
private val lightColors = lightColorScheme(
    primary = Color(0xFF2557C7), onPrimary = Color.White, background = Color(0xFFF3F6FC), onBackground = Color(0xFF161B26),
    surface = Color.White, onSurface = Color(0xFF161B26), surfaceVariant = Color(0xFFE6EBF5), onSurfaceVariant = Color(0xFF505B70),
    secondary = Color(0xFF6D3FD1), onSecondary = Color.White, secondaryContainer = Color(0xFFE5E0FF), onSecondaryContainer = Color(0xFF221266),
    error = Color(0xFFB3261E), outline = Color(0xFF7C879C),
)
private val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val accent: Color @Composable get() = MaterialTheme.colorScheme.primary

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        vm.checkStorage()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = when (vm.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val base = if (dark) darkColors else lightColors
            val scheme = base.copy(
                surfaceContainerLowest = base.surface, surfaceContainerLow = base.surface, surfaceContainer = base.surface,
                surfaceContainerHigh = base.surface, surfaceContainerHighest = base.surfaceVariant,
            )
            SideEffect {
                // Keep the system bars readable in both themes.
                window.statusBarColor = scheme.background.toArgb()
                window.navigationBarColor = scheme.background.toArgb()
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalLayoutDirection provides if (vm.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Screen(vm) }
                }
            }
        }
    }
}

private enum class AppTab(@DrawableRes val icon: Int, val ar: String, val en: String) {
    ACCOUNT(R.drawable.gh_person, "الحساب", "Account"),
    REPO(R.drawable.gh_repo, "المستودع", "Repo"),
    FILES(R.drawable.gh_file_added, "الملفات", "Files"),
    PUSH(R.drawable.gh_upload, "الرفع", "Push"),
    EDIT(R.drawable.gh_file, "المحرر", "Editor"),
    ACTIONS(R.drawable.gh_commit, "البناء", "Actions"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Screen(vm: MainViewModel) {
    var confirmPush by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(AppTab.REPO) }
    val signedIn = vm.login != null
    // The bar is hidden while typing, so it does not take space above the keyboard.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val focus = LocalFocusManager.current
    BackHandler(enabled = signedIn && tab != AppTab.REPO) { tab = AppTab.REPO }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // The editor needs the height while the keyboard is open.
        if (!(typing && tab == AppTab.EDIT && signedIn)) Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { Header(vm) }
        Box(Modifier.weight(1f)) {
            if (!signedIn) Page {
                SavedSession(vm)
                ThemePicker(vm)
                Account(vm)
                CoffeeButton(vm)
            } else key(tab) { // each tab keeps its own scroll position
                when (tab) {
                    AppTab.ACCOUNT -> Page {
                        CoffeeButton(vm)
                        Account(vm)
                        ThemePicker(vm)
                    }
                    AppTab.REPO -> Page { Repository(vm) }
                    AppTab.FILES -> Page {
                        StorageCard(vm)
                        ZipFile(vm)
                        ExtraFiles(vm)
                        if (vm.hasFiles) Method(vm)
                    }
                    AppTab.PUSH -> PushPage(vm, onOpen = { tab = it }, onConfirm = { confirmPush = true })
                    AppTab.ACTIONS -> Page { ActionsScreen(vm) }
                    AppTab.EDIT -> EditorScreen(vm)
                }
            }
        }
        if (signedIn && !typing) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
            AppTab.values().forEach { item ->
                val badge = when (item) {
                    AppTab.FILES -> ((vm.fileList?.files?.size ?: 0) + vm.added.size).takeIf { it > 0 }?.let { if (it > 999) "999+" else "$it" }
                    AppTab.PUSH -> if (vm.busy) "…" else if (vm.sendTag) "1" else null
                    else -> null
                }
                NavigationBarItem(
                    selected = tab == item,
                    onClick = { focus.clearFocus(); tab = item },
                    icon = { BadgedBox(badge = { if (badge != null) Badge { Text(badge) } }) { Glyph(item.icon, size = 22.dp) } },
                    label = { Text(vm.t(item.ar, item.en), maxLines = 1, fontSize = 11.sp) },
                )
            }
        }
    }
    ConflictHost(vm)
    val storage = rememberStorageAccess()
    if (vm.askStorage && !storage.granted) AppDialog(
        icon = R.drawable.gh_key, tone = Color(0xFFF5A524),
        title = vm.t("إذن التخزين مطلوب", "Storage access needed"),
        message = vm.t(
            "يحتاجه التطبيق لاختيار الملفات والمجلدات ولحفظ التنزيلات. اضغط منح الإذن، وفعّل السماح، ثم ارجع وأعد العملية.",
            "The app needs it to pick files and folders and to save downloads. Press Grant, allow access, come back and try again.",
        ),
        confirm = vm.t("منح الإذن", "Grant"), onConfirm = { vm.askStorage = false; storage.request() },
        cancel = vm.t("لاحقًا", "Later"), onDismiss = { vm.askStorage = false },
    )
    if (confirmPush) {
        val force = vm.hasZip && vm.mode == Mode.FORCE
        val typed = vm.repo.trim().removePrefix("https://github.com/").trimEnd('/').removeSuffix(".git")
        val target = if ('/' in typed) typed else "${vm.login.orEmpty()}/$typed"
        val count = (vm.fileList?.files?.size ?: 0) + vm.added.size
        // Each value is isolated so that it keeps its direction inside Arabic text.
        fun ltr(text: String) = "\u2066$text\u2069"
        val lines = buildList {
            add(vm.t("المستودع: ", "Repository: ") + ltr(target))
            add(vm.t("الفرع: ", "Branch: ") + ltr(vm.branch.trim().ifEmpty { "main" }))
            if (count > 0) add(vm.t("عدد الملفات: ", "Files: ") + count)
            if (vm.sendTag) add(vm.t("التاغ: ", "Tag: ") + ltr(vm.tag.trim()))
            add("")
            if (vm.newRepo) add(vm.t("سيُنشأ مستودع جديد.", "A new repository will be created."))
            if (force) add(vm.t("رفع إجباري: يُمسح تاريخ الفرع ولا يمكن التراجع!", "Force push: the branch history is erased and cannot be undone!"))
            else if (vm.deleteMissing && vm.hasZip) add(vm.t("تُحذف من المستودع الملفات غير الموجودة في zip!", "Files missing from the zip are deleted from the repository!"))
            else if (count > 0) add(vm.t("الملفات التي تحمل الاسم نفسه ستُستبدل.", "Files with the same name will be replaced."))
            add(vm.t("تأكد من اسم المستودع قبل المتابعة.", "Check the repository name before you continue."))
        }
        val risky = force || (vm.deleteMissing && vm.hasZip)
        AppDialog(
            icon = R.drawable.gh_alert, tone = if (risky) MaterialTheme.colorScheme.error else Color(0xFFF5A524),
            title = if (force) vm.t("رفع إجباري", "Force push") else vm.t("تأكيد الرفع", "Confirm upload"),
            message = lines.joinToString("\n"),
            confirm = vm.t("ارفع", "Upload"), onConfirm = { confirmPush = false; vm.push() },
            cancel = vm.t("إلغاء", "Cancel"), onDismiss = { confirmPush = false },
        )
    }
    vm.error?.let { message ->
        AppDialog(
            icon = R.drawable.gh_alert, tone = MaterialTheme.colorScheme.error,
            title = vm.t("تنبيه", "Heads up"), message = message,
            confirm = vm.t("حسنًا", "OK"), onConfirm = { vm.error = null }, onDismiss = { vm.error = null },
        )
    }
}

@Composable
private fun Page(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
    )
}

@Composable
private fun PushPage(vm: MainViewModel, onOpen: (AppTab) -> Unit, onConfirm: () -> Unit) {
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    // Show the progress bar and console when an operation starts, and the result links when it ends.
    // Not on every log line, so the user can still scroll up while it runs.
    LaunchedEffect(vm.busy, vm.result) {
        if (vm.busy || vm.result != null) {
            focus.clearFocus()
            delay(250) // lets the new card be measured
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    Page(scroll) {
        Section(vm.t("جاهز للإرسال", "Ready to send"), R.drawable.gh_upload) {
            SummaryRow(R.drawable.gh_repo, vm.repo.ifBlank { vm.t("اختر مستودعًا", "Choose a repository") }) { onOpen(AppTab.REPO) }
            SummaryRow(R.drawable.gh_branch, vm.branch.ifBlank { "main" }) { onOpen(AppTab.REPO) }
            val zip = vm.fileList?.files?.size ?: 0
            SummaryRow(
                R.drawable.gh_file,
                if (!vm.hasFiles) vm.t("بلا ملفات", "No files") else vm.t("ZIP: $zip · مضافة: ${vm.added.size}", "ZIP: $zip · added: ${vm.added.size}"),
            ) { onOpen(AppTab.FILES) }
            if (vm.hasFiles) SummaryRow(
                R.drawable.gh_commit,
                when (vm.mode) {
                    Mode.UPDATE -> vm.t("تحديث ذكي", "Smart update") + if (vm.deleteMissing && vm.hasZip) vm.t(" · مع حذف المفقود", " · deletes missing") else ""
                    Mode.ADD -> vm.t("إضافة ملفات جديدة", "Add new files only")
                    Mode.FORCE -> vm.t("رفع إجباري", "Force push")
                },
            ) { onOpen(AppTab.FILES) }
        }
        TagCard(vm)
        // Ask once for notifications, so the end of the build can be reported.
        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(vm.busy) {
            if (vm.busy && Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // One full-width button per row, so labels never break on narrow screens or large fonts.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val ready = !vm.busy && !vm.reading && (vm.hasFiles || vm.sendTag)
            OutlinedButton(
                onClick = vm::preview, enabled = ready && vm.hasFiles && vm.mode != Mode.FORCE,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { IconLabel(R.drawable.gh_eye, vm.t("معاينة", "Preview")) }
            Button(
                onClick = onConfirm,
                enabled = ready, modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                when {
                    !vm.hasFiles && vm.sendTag -> IconLabel(R.drawable.gh_tag, vm.t("أرسل التاغ فقط", "Send tag only"))
                    vm.sendTag -> IconLabel(R.drawable.gh_upload, vm.t("ارفع الملفات + التاغ", "Push files + tag"))
                    else -> IconLabel(R.drawable.gh_upload, vm.t("ارفع الملفات", "Push files"))
                }
            }
        }
        Status(vm)
        if (vm.result != null) OutlinedButton(onClick = { onOpen(AppTab.ACTIONS) }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(R.drawable.gh_commit, vm.t("متابعة البناء والإصدارات", "Follow build and releases"))
        }
    }
}

/** One line of the summary; tapping it opens the tab where it is edited. */
@Composable
private fun SummaryRow(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, tint = accent)
        Text(text, Modifier.padding(horizontal = 10.dp))
    }
}

@Composable
internal fun Section(title: String, @DrawableRes icon: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Glyph(icon, tint = MaterialTheme.colorScheme.onSecondaryContainer, size = 18.dp)
                }
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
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
        Section(vm.t("حساب GitHub", "GitHub account"), R.drawable.gh_mark) {
            val green = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF8FD19A) else Color(0xFF1F7A3D)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(vm.avatarUrl, R.drawable.gh_person, Modifier.size(44.dp).clip(CircleShape))
                Column(Modifier.weight(1f)) {
                    Text("@$login", fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Glyph(R.drawable.gh_check, tint = green, size = 12.dp)
                        Text(vm.t("متصل", "Connected"), color = green, fontSize = 12.sp)
                    }
                }
                TextButton(onClick = vm::logout, enabled = !vm.busy) { IconLabel(R.drawable.gh_sign_out, vm.t("خروج", "Log out")) }
            }
        }
    } else {
        LoginOption(vm)
        TokenOption(vm)
    }
    ConnectionBackup(vm)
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
    Section(vm.t("١. تسجيل الدخول", "1. Login"), R.drawable.gh_mark) {
        if (code == null) {
            Text(vm.t("تُفتح صفحة GitHub في Chrome لتوافق على التحكم في مستودعاتك.", "GitHub opens in Chrome so you can approve access to your repositories."), color = muted, fontSize = 13.sp)
            if (vm.builtInClientId.isEmpty()) Field("OAuth Client ID", vm.clientId, { vm.clientId = it })
            Button(onClick = vm::startLogin, enabled = !vm.signingIn, modifier = Modifier.fillMaxWidth()) { IconLabel(R.drawable.gh_mark, "Login with GitHub") }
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
    Section(vm.t("٢. التوكن", "2. Token"), R.drawable.gh_key) {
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
        OutlinedButton(onClick = { create("https://github.com/settings/tokens/new?scopes=repo,workflow,delete_repo&description=GitGoUp") }, modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("بناء توكن كلاسيك", "Create classic token"))
        }
        OutlinedButton(onClick = { create("https://github.com/settings/personal-access-tokens/new") }, modifier = Modifier.fillMaxWidth()) {
            Text(vm.t("بناء توكن Fine-grained", "Create fine-grained token"))
        }
        Text(vm.t("للتوكن Fine-grained: فعّل Contents و Workflows بصلاحية Read and write.", "Fine-grained: grant Contents and Workflows read and write."), color = muted, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePicker(vm: MainViewModel) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            ThemeMode.SYSTEM to vm.t("النظام", "System"),
            ThemeMode.LIGHT to vm.t("فاتح", "Light"),
            ThemeMode.DARK to vm.t("داكن", "Dark"),
        ).forEach { (mode, label) ->
            FilterChip(
                selected = vm.theme == mode, onClick = { vm.changeTheme(mode) },
                label = { Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A large, obvious button that opens and closes a section. */
@Composable
private fun Expander(@DrawableRes icon: Int, title: String, hint: String, open: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(14.dp)) {
        Glyph(icon, size = 20.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(hint, fontSize = 12.sp)
        }
        Glyph(if (open) R.drawable.gh_up else R.drawable.gh_down)
    }
}

@Composable
private fun Repository(vm: MainViewModel) {
    var advanced by remember { mutableStateOf(false) }
    var showRepos by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    Section(vm.t("المستودع", "Repository"), R.drawable.gh_repo) {
        Favorites(vm)
        Field("owner/name", vm.repo, vm::editRepo)
        if (!vm.newRepo) vm.repoInfo?.let { RepoStats(vm, it) }
        if (!vm.newRepo && vm.repo.isNotBlank()) RepoZipButton(vm)
        if (!vm.newRepo && vm.repo.isNotBlank()) ManageButtons(vm)
        if (!vm.newRepo) vm.repoInfo?.let { DeleteRepoButton(vm, it.fullName) }
        Expander(
            R.drawable.gh_repo,
            vm.t("مستودعاتي", "My repositories"),
            if (vm.loadingRepos) vm.t("جارٍ التحميل…", "Loading…") else vm.t("اختر من قائمتك (${vm.repos.size})", "Pick from your list (${vm.repos.size})"),
            showRepos,
        ) { showRepos = !showRepos; if (showRepos && vm.repos.isEmpty()) vm.loadRepos() }
        if (showRepos) {
            OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(vm.t("بحث", "Search")) }, leadingIcon = { Glyph(R.drawable.gh_search) },
            )
            val found = vm.repos.filter { it.contains(search.trim(), ignoreCase = true) }
            if (vm.loadingRepos) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (found.isEmpty()) Text(vm.t("لا توجد نتائج", "No results"), color = muted)
            found.take(30).forEach { name ->
                OutlinedButton(
                    onClick = { vm.pickRepo(name); showRepos = false; search = "" },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                ) {
                    Glyph(if (name == vm.repo) R.drawable.gh_check else R.drawable.gh_repo)
                    Text(name, Modifier.weight(1f).padding(horizontal = 10.dp))
                }
            }
            if (found.size > 30) Text(vm.t("استخدم البحث لرؤية الباقي", "Search to see the rest"), color = muted, fontSize = 12.sp)
            TextButton(onClick = vm::loadRepos, enabled = !vm.loadingRepos) { IconLabel(R.drawable.gh_sync, vm.t("تحديث القائمة", "Refresh list")) }
        }
        Toggle(vm.t("إنشاء مستودع جديد", "Create a new repository"), null, vm.newRepo) { vm.newRepo = it; vm.plan = null }
        if (vm.newRepo) Toggle(vm.t("مستودع خاص", "Private repository"), null, vm.privateRepo) { vm.privateRepo = it }
        Field(vm.t("الفرع", "Branch"), vm.branch, vm::editBranch)
        Field(vm.t("رسالة الـ commit", "Commit message"), vm.message, { vm.message = it })
        Expander(R.drawable.gh_commit, vm.t("خيارات متقدمة", "Advanced options"), vm.t("اسم وبريد صاحب الـ commit", "Commit author name and email"), advanced) { advanced = !advanced }
        if (advanced) {
            Text(vm.t("اتركهما فارغين لاستخدام حسابك على GitHub.", "Leave empty to use your GitHub account."), color = muted, fontSize = 12.sp)
            Field(vm.t("اسم صاحب الـ commit (اختياري)", "Author name (optional)"), vm.authorName, { vm.authorName = it })
            Field(vm.t("البريد (اختياري)", "Author email (optional)"), vm.authorEmail, { vm.authorEmail = it })
        }
    }
}

@Composable
private fun ZipFile(vm: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::loadZip) }
    val storage = rememberStorageAccess()
    var choosing by remember { mutableStateOf(false) }
    if (choosing) FileChooser(
        vm, setOf("zip"), multiple = false, onDismiss = { choosing = false },
        onSystem = { choosing = false; picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
    ) { files -> choosing = false; vm.loadZip(android.net.Uri.fromFile(files.first())) }
    Section(vm.t("ملف المشروع (ZIP)", "Project file (ZIP)"), R.drawable.gh_zip) {
        OutlinedButton(
            onClick = {
                if (!storage.granted) vm.askStorage = true
                else choosing = true
            },
            enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
        ) { IconLabel(R.drawable.gh_zip, vm.zipName ?: vm.t("اختر ملف .zip", "Choose a .zip file")) }
        if (vm.zipName != null) TextButton(onClick = vm::clearZip, enabled = !vm.busy) { IconLabel(R.drawable.gh_x, vm.t("إزالة ملف zip", "Remove zip")) }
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
        Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()).padding(10.dp)) {
            Text(lines.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = muted)
        }
    }
}

@Composable
private fun Method(vm: MainViewModel) {
    Section(vm.t("طريقة الرفع", "Upload method"), R.drawable.gh_upload) {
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
private fun TagCard(vm: MainViewModel) {
    Section(vm.t("التاغ والإصدار (اختياري)", "Tag and release (optional)"), R.drawable.gh_tag) {
        Toggle(vm.t("إرسال تاغ", "Send a tag"), vm.t("وحده أو مع الملفات", "On its own or with files"), vm.sendTag) { vm.sendTag = it }
        if (vm.sendTag) {
            Text(
                if (vm.hasFiles) vm.t("يوضع التاغ على الـ commit بعد رفع الملفات.", "The tag goes on the commit after the files are pushed.")
                else vm.t("بلا ملفات: يوضع التاغ على آخر commit في الفرع.", "No files: the tag goes on the latest commit of the branch."),
                color = accent, fontSize = 12.sp,
            )
            Field(vm.t("اسم التاغ مثل v1.0.0", "Tag, e.g. v1.0.0"), vm.tag, { vm.tag = it })
            Toggle(vm.t("إنشاء Release أيضًا", "Also create a Release"), vm.t("صفحة إصدار بعنوان ووصف", "A release page with title and notes"), vm.makeRelease) { vm.makeRelease = it }
            if (vm.makeRelease) {
                Field(vm.t("عنوان الإصدار (اختياري)", "Title (optional)"), vm.releaseName, { vm.releaseName = it })
                NotesField(vm, vm.releaseBody, { vm.releaseBody = it }, vm.t("وصف الإصدار", "Description"), lines = 5)
                Toggle(vm.t("إصدار تجريبي", "Pre-release"), null, vm.prerelease) { vm.prerelease = it }
                Toggle(vm.t("مسودة", "Draft"), null, vm.draft) { vm.draft = it }
            }
        }
    }
}

@Composable
private fun ExtraFiles(vm: MainViewModel) {
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addFiles(it) }
    val enabled = !vm.busy && !vm.reading
    val storage = rememberStorageAccess()
    var browsing by remember { mutableStateOf(false) }
    if (browsing) FolderBrowser(vm, onDismiss = { browsing = false }) { browsing = false; vm.addDirectory(it) }
    var choosingFiles by remember { mutableStateOf(false) }
    if (choosingFiles) FileChooser(
        vm, emptySet(), multiple = true, onDismiss = { choosingFiles = false },
        onSystem = { choosingFiles = false; filePicker.launch(arrayOf("*/*")) },
    ) { files -> choosingFiles = false; vm.addFiles(files.map { android.net.Uri.fromFile(it) }) }
    Section(vm.t("إضافة ملفات ومجلدات", "Add files and folders"), R.drawable.gh_file_added) {
        Text(vm.t("وحدها أو مع ملف zip.", "On their own or with the zip."), color = muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { if (storage.granted) choosingFiles = true else vm.askStorage = true }, enabled = enabled, modifier = Modifier.weight(1f)) {
                IconLabel(R.drawable.gh_file_added, vm.t("ملفات", "Files"))
            }
            OutlinedButton(onClick = { if (storage.granted) browsing = true else vm.askStorage = true }, enabled = enabled, modifier = Modifier.weight(1f)) {
                IconLabel(R.drawable.gh_folder, vm.t("مجلد", "Folder"))
            }
        }
        if (vm.reading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Field(vm.t("المجلد الوجهة في المستودع (اختياري)", "Destination folder in repository (optional)"), vm.addedFolder, vm::editFolder)
        var browsingRepo by remember { mutableStateOf(false) }
        TextButton(onClick = { browsingRepo = true }, enabled = vm.repo.isNotBlank() && !vm.newRepo) {
            IconLabel(R.drawable.gh_repo, vm.t("تصفح المستودع واختيار المجلد", "Browse repository and pick folder"))
        }
        if (browsingRepo) RepoBrowser(vm) { browsingRepo = false }
        if (vm.added.isNotEmpty()) {
            // One row per added folder, then one per single file.
            val (inFolders, single) = vm.added.partition { '/' in it.name }
            inFolders.groupBy { it.name.substringBefore('/') }.forEach { (folder, files) ->
                AddedRow(vm, R.drawable.gh_folder, folder, "${files.size} ${vm.t("ملف", "files")} · ${sizeText(files.sumOf { it.data.size })}", enabled) {
                    vm.removeAddedFolder(folder)
                }
            }
            single.forEach { file -> AddedRow(vm, R.drawable.gh_file, file.name, sizeText(file.data.size), enabled) { vm.removeAdded(file) } }
        }
    }
}

@Composable
private fun AddedRow(vm: MainViewModel, @DrawableRes icon: Int, name: String, detail: String, enabled: Boolean, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, tint = accent)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(name)
            Text(detail, color = muted, fontSize = 12.sp)
        }
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(painterResource(R.drawable.gh_x), vm.t("إزالة", "Remove"), Modifier.size(16.dp))
        }
    }
}

private fun sizeText(bytes: Int) = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
}

@Composable
private fun Status(vm: MainViewModel) {
    vm.plan?.let { plan ->
        Section(vm.t("المعاينة", "Preview"), R.drawable.gh_eye) {
            Text(vm.t("جديد ${plan.add.size} · معدَّل ${plan.modified.size} · محذوف ${plan.delete.size} · مطابق ${plan.same.size}", "added ${plan.add.size} · modified ${plan.modified.size} · removed ${plan.delete.size} · unchanged ${plan.same.size}"))
            var diffOf by remember(plan) { mutableStateOf<PlannedFile?>(null) }
            if (plan.modified.isNotEmpty()) Text(vm.t("اضغط ملفًا معدلًا لرؤية الفرق:", "Tap a modified file to see its diff:"), color = muted, fontSize = 12.sp)
            plan.modified.take(80).forEach { file ->
                Row(Modifier.fillMaxWidth().clickable { diffOf = file }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.gh_file, tint = accent)
                    Text("\u2066${file.path}\u2069", Modifier.padding(horizontal = 10.dp), fontSize = 13.sp)
                }
            }
            diffOf?.let { DiffDialog(vm, it) { diffOf = null } }
            Code(plan.add.take(80).map { "+ ${it.path}" } + plan.delete.take(80).map { "- $it" })
        }
    }
    if (vm.busy || vm.logs.isNotEmpty()) ProgressCard(vm)
}
