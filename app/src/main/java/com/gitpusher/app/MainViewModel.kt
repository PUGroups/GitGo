package com.gitpusher.app

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gitpusher.app.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class RepoInfo(
    val fullName: String, val avatarUrl: String, val description: String?, val isPrivate: Boolean,
    val defaultBranch: String, val language: String?, val stars: Int,
)

class AddedFile(val name: String, val data: ByteArray)

/** An unfinished add: [merged] is the list to commit, [queue] the files whose names are already used. */
class AddConflict(val merged: LinkedHashMap<String, AddedFile>, val queue: List<AddedFile>) {
    // Names of waiting files count as used too, so a rename cannot collide with a later one.
    fun isTaken(name: String) = name in merged || queue.any { it.name == name }
}

class RepoEntry(val name: String, val path: String, val isFolder: Boolean, val size: Long)

enum class LogKind { INFO, SUCCESS, ERROR }
class LogLine(val time: String, val text: String, val kind: LogKind)

private const val MAX_ADDED_BYTES = 40 * 1024 * 1024
private const val MAX_ADDED_TOTAL = 150 * 1024 * 1024
private const val MAX_ADDED_FILES = 2000

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val transport = OkTransport()
    private val store = TokenStore(app)
    private val prefs = app.getSharedPreferences("settings", 0)
    private var token: String? = null

    var arabic by mutableStateOf(prefs.getBoolean("arabic", Locale.getDefault().language == "ar"))
        private set
    fun t(ar: String, en: String) = if (arabic) ar else en
    fun toggleLanguage() { arabic = !arabic; prefs.edit().putBoolean("arabic", arabic).apply() }

    var theme by mutableStateOf(ThemeMode.values().firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeMode.DARK)
        private set
    fun changeTheme(value: ThemeMode) { theme = value; prefs.edit().putString("theme", value.name).apply() }
    var loadingRepos by mutableStateOf(false)
        private set

    // account
    val builtInClientId: String = BuildConfig.OAUTH_CLIENT_ID
    var clientId by mutableStateOf(prefs.getString("client_id", "").orEmpty())
    var login by mutableStateOf<String?>(null)
        private set
    var avatarUrl by mutableStateOf<String?>(null)
        private set
    var repoInfo by mutableStateOf<RepoInfo?>(null)
        private set
    private var infoJob: Job? = null
    var device by mutableStateOf<DeviceCode?>(null)
        private set
    val repos = mutableStateListOf<String>()
    var hasSavedSession by mutableStateOf(store.load() != null)
        private set
    var signingIn by mutableStateOf(false)
        private set
    var openedCode: String? = null // so the browser opens automatically only once per code
    private var authJob: Job? = null

    // repository
    var repo by mutableStateOf(prefs.getString("repo", "").orEmpty())
    var branch by mutableStateOf(prefs.getString("branch", "main").orEmpty())
    private var branchTouched = prefs.contains("branch")
    var newRepo by mutableStateOf(false)
    var privateRepo by mutableStateOf(true)
    var message by mutableStateOf("Update via GitGoUp " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
    var authorName by mutableStateOf(prefs.getString("an", "").orEmpty())
    var authorEmail by mutableStateOf(prefs.getString("am", "").orEmpty())

    // zip and method
    private var entries: List<ZipEntryData> = emptyList()
    var zipName by mutableStateOf<String?>(null)
        private set
    var fileList by mutableStateOf<FileList?>(null)
        private set
    var stripRoot by mutableStateOf(true)
        private set
    var skipJunk by mutableStateOf(true)
        private set
    var mode by mutableStateOf(Mode.UPDATE)
    var deleteMissing by mutableStateOf(false)

    // files added by hand
    val added = mutableStateListOf<AddedFile>()
    var addedFolder by mutableStateOf("")
        private set
    fun editFolder(value: String) { addedFolder = value; plan = null }

    // tag and release
    var sendTag by mutableStateOf(false)
    var makeRelease by mutableStateOf(true)
    var tag by mutableStateOf("")
    var releaseName by mutableStateOf("")
    var releaseBody by mutableStateOf("")
    var prerelease by mutableStateOf(false)
    var draft by mutableStateOf(false)

    // status
    var busy by mutableStateOf(false)
        private set
    var percent by mutableStateOf(0)
        private set
    var status by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<PushResult?>(null)
        private set
    var plan by mutableStateOf<Plan?>(null)
    val logs = mutableStateListOf<LogLine>()
    var failed by mutableStateOf(false)
        private set

    private fun log(text: String, kind: LogKind = LogKind.INFO) {
        logs.add(LogLine(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()), text, kind))
        if (logs.size > 500) logs.removeAt(0)
    }
    fun clearLogs() { logs.clear(); result = null; failed = false; percent = 0; status = "" }

    init {
        store.load()?.let { saved -> viewModelScope.launch { signIn(saved) } }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private suspend fun signIn(value: String) {
        signingIn = true
        try {
            val api = GitHubApi(transport, value)
            val response = io { api.raw("GET", "/user") }
            if (!response.ok) throw ApiException(response.status, response.message)
            val user = response.obj
            token = value
            login = user["login"].asString
            avatarUrl = user.get("avatar_url")?.asString
            store.save(value)
            hasSavedSession = true
            // Only classic and OAuth tokens report scopes; fine-grained tokens send no header.
            val scopes = response.headers["x-oauth-scopes"]?.split(',')?.map { it.trim() }
            if (scopes != null && "repo" !in scopes) error = t("التوكن ينقصه صلاحية repo", "The token is missing the repo scope")
            loadRepos()
            refreshRepoInfo()
        } catch (e: Exception) {
            if ((e as? ApiException)?.status == 401) {
                if (store.load() == value) { store.clear(); hasSavedSession = false }
                error = t("التوكن غير صالح", "Invalid token")
            } else error = e.message
        } finally { signingIn = false }
    }

    fun signInWithToken(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) { error = t("الصق التوكن أولًا", "Paste the token first"); return }
        if (signingIn) return
        cancelLogin()
        viewModelScope.launch { signIn(clean) }
    }

    /** An encrypted export waiting for the user to choose where to save it. */
    var exportData: ByteArray? = null

    /** What an export contains, or null when not signed in. */
    fun connectionText(): String? = token?.let {
        com.google.gson.Gson().toJson(mapOf("token" to it, "repo" to repo, "branch" to branch, "favorites" to favorites.toList()))
    }

    /** Applies an imported connection and signs in with it. False if the content is not usable. */
    fun importConnection(text: String): Boolean {
        val json = try { com.google.gson.JsonParser.parseString(text).asJsonObject } catch (e: Exception) { return false }
        val value = json.get("token")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        if (value.isEmpty() || value.any { it.code !in 33..126 } || signingIn) return false
        runCatching {
            json.get("favorites")?.asJsonArray?.forEach { val name = it.asString; if (name !in favorites) toggleFavorite(name) }
            json.get("repo")?.asString?.takeIf { it.isNotBlank() }?.let { repo = it; plan = null }
            json.get("branch")?.asString?.takeIf { it.isNotBlank() }?.let { branch = it }
            prefs.edit().putString("repo", repo).putString("branch", branch).apply()
        }
        signInWithToken(value)
        return true
    }

    fun retrySignIn() { store.load()?.let { viewModelScope.launch { signIn(it) } } }

    fun loadRepos() {
        val value = token ?: return
        loadingRepos = true
        viewModelScope.launch {
            try {
                val names = io {
                    val api = GitHubApi(transport, value)
                    val all = ArrayList<String>()
                    for (page in 1..5) {
                        val items = api.call("GET", "/user/repos?per_page=100&sort=pushed&page=$page").asJsonArray
                        items.forEach { all.add(it.asJsonObject["full_name"].asString) }
                        if (items.size() < 100) break
                    }
                    all
                }
                if (token == value) { repos.clear(); repos.addAll(names) }
            } catch (e: Exception) { error = e.message }
            finally { loadingRepos = false }
        }
    }

    fun startLogin() {
        val id = builtInClientId.ifEmpty { clientId.trim() }
        if (id.isEmpty()) { error = t("أدخل Client ID أولًا", "Enter the Client ID first"); return }
        prefs.edit().putString("client_id", clientId.trim()).apply()
        authJob?.cancel()
        error = null
        authJob = viewModelScope.launch {
            try {
                val auth = DeviceAuth(transport, id)
                val code = io { auth.start() }
                device = code
                var interval = code.interval
                val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(interval * 1000L)
                    // The network may drop while the app is in the background; keep waiting.
                    val answer = try { io { auth.poll(code, interval) } } catch (e: IOException) { continue }
                    when (answer) {
                        is Poll.Wait -> interval = answer.interval
                        is Poll.Success -> { device = null; signIn(answer.token); return@launch }
                        is Poll.Failed -> { device = null; error = t("فشل تسجيل الدخول: ", "Sign-in failed: ") + answer.code; return@launch }
                    }
                }
                device = null
                error = t("انتهت صلاحية الرمز، حاول مجددًا", "The code expired, try again")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { device = null; error = e.message }
        }
    }

    fun cancelLogin() { authJob?.cancel(); device = null }

    fun logout() {
        cancelLogin(); store.clear(); hasSavedSession = false; token = null; login = null; repos.clear(); plan = null; result = null
        avatarUrl = null; infoJob?.cancel(); repoInfo = null; clearLogs()
    }

    fun editRepo(value: String) { repo = value; plan = null; refreshRepoInfo(wait = 700) }
    fun editBranch(value: String) { branch = value; branchTouched = true; plan = null }

    fun pickRepo(name: String) {
        repo = name; plan = null
        branchTouched = false // a newly picked repository starts on its default branch
        refreshRepoInfo()
    }

    /** Loads the card of the connected repository. Failures only hide the card: the name may be half typed. */
    private fun refreshRepoInfo(wait: Long = 0) {
        infoJob?.cancel()
        repoInfo = null
        val value = token ?: return
        val target = parseRepo(repo, login.orEmpty()) ?: return
        val picked = wait == 0L && !branchTouched
        infoJob = viewModelScope.launch {
            delay(wait)
            try {
                val j = io { GitHubApi(transport, value).get("/repos/${target.first}/${target.second}") }
                fun text(key: String) = j.get(key)?.takeUnless { it.isJsonNull }?.asString
                val info = RepoInfo(
                    j["full_name"].asString, j["owner"].asJsonObject["avatar_url"].asString, text("description"),
                    j["private"].asBoolean, j["default_branch"].asString, text("language"), j["stargazers_count"].asInt,
                )
                repoInfo = info
                if (picked && !branchTouched) branch = info.defaultBranch
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { repoInfo = null; if (picked) error = e.message }
        }
    }

    var reading by mutableStateOf(false)
        private set

    private fun displayName(uri: Uri): String? = getApplication<Application>().contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Reads at most one byte past the limit, so a huge file is never loaded whole. */
    private fun readLimited(uri: Uri, name: String): AddedFile {
        val out = ByteArrayOutputStream()
        getApplication<Application>().contentResolver.openInputStream(uri)!!.use { input ->
            val chunk = ByteArray(65536)
            while (out.size() <= MAX_ADDED_BYTES) {
                val n = input.read(chunk)
                if (n < 0) break
                out.write(chunk, 0, n)
            }
        }
        if (out.size() > MAX_ADDED_BYTES) throw IOException(t("الملف أكبر من 40 ميغابايت: ", "File is larger than 40 MB: ") + name)
        return AddedFile(name, out.toByteArray())
    }

    private fun checkLimits(count: Int, bytes: Long) {
        if (count > MAX_ADDED_FILES || bytes > MAX_ADDED_TOTAL) throw IOException(
            t("الإضافة كبيرة جدًا (الحد 2000 ملف أو 150 ميغابايت)، استخدم ملف zip", "Too much to add (limit 2000 files or 150 MB), use a zip file")
        )
    }

    var conflict by mutableStateOf<AddConflict?>(null)
        private set

    /** All or nothing: a folder is never added half read. */
    private fun addAll(load: () -> List<AddedFile>) {
        if (reading || busy || conflict != null) return
        reading = true
        viewModelScope.launch {
            try {
                val files = io(load)
                val merged = LinkedHashMap<String, AddedFile>()
                added.forEach { merged[it.name] = it }
                val queue = ArrayList<AddedFile>()
                for (file in files) if (file.name in merged) queue.add(file) else merged[file.name] = file
                if (files.isEmpty()) error = t("لا توجد ملفات لإضافتها", "No files to add")
                else if (queue.isEmpty()) commit(merged)
                else conflict = AddConflict(merged, queue)
            } catch (e: Exception) { error = readError(e)
            } catch (e: OutOfMemoryError) { error = t("نفدت ذاكرة الجهاز", "Out of memory")
            } finally { reading = false }
        }
    }

    private fun commit(merged: LinkedHashMap<String, AddedFile>) {
        try {
            checkLimits(merged.size, merged.values.sumOf { it.data.size.toLong() })
            added.clear(); added.addAll(merged.values)
            plan = null
        } catch (e: IOException) { error = e.message }
    }

    /** Handles the first waiting file, or all of them, then asks again or commits. */
    private fun answer(all: Boolean, handle: (AddConflict, AddedFile) -> Unit) {
        val current = conflict ?: return
        var rest = current.queue
        do {
            handle(AddConflict(current.merged, rest), rest.first())
            rest = rest.drop(1)
        } while (all && rest.isNotEmpty())
        if (rest.isEmpty()) { conflict = null; commit(current.merged) }
        else conflict = AddConflict(current.merged, rest)
    }

    fun replaceConflict(all: Boolean) = answer(all) { c, file -> c.merged[file.name] = file }
    fun skipConflict(all: Boolean) = answer(all) { _, _ -> }

    /** [newName] replaces the last part of the path; null numbers every remaining file. */
    fun renameConflict(newName: String?) = answer(newName == null) { c, file ->
        val folder = file.name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val name = folder + (newName ?: freeName(file.name.substringAfterLast('/')) { c.isTaken(folder + it) })
        c.merged[name] = AddedFile(name, file.data)
    }

    /** One directory of the connected repository on the chosen branch: folders first. */
    suspend fun listRepo(path: String): List<RepoEntry> {
        val value = token ?: throw IOException(t("سجل الدخول أولًا", "Sign in first"))
        val target = parseRepo(repo, login.orEmpty()) ?: throw IOException(t("أدخل المستودع بصيغة owner/name", "Enter the repository as owner/name"))
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val folder = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { encode(it) }
        val url = "/repos/${target.first}/${target.second}/contents/$folder?ref=${encode(branch.trim().ifEmpty { "main" })}"
        val response = io { GitHubApi(transport, value).raw("GET", url) }
        if (response.status == 404) throw IOException(t("غير موجود: تأكد من المستودع والفرع، وقد يكون المستودع فارغًا", "Not found: check the repository and branch, or it may be empty"))
        if (!response.ok) throw ApiException(response.status, response.message)
        if (!response.json.isJsonArray) throw IOException(t("هذا ليس مجلدًا", "This is not a folder"))
        return response.json.asJsonArray.map { it.asJsonObject }.map {
            RepoEntry(it["name"].asString, it["path"].asString, it["type"].asString == "dir", it["size"].asLong)
        }.sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() }))
    }

    /** Runs [block] on a background thread with the API and the path of the connected repository. */
    suspend fun <T> withRepo(block: (GitHubApi, String) -> T): T {
        val value = token ?: throw IOException(t("سجل الدخول أولًا", "Sign in first"))
        val target = parseRepo(repo, login.orEmpty()) ?: throw IOException(t("أدخل المستودع بصيغة owner/name", "Enter the repository as owner/name"))
        return io { block(GitHubApi(transport, value), "/repos/${target.first}/${target.second}") }
    }

    val editor = EditorState()

    /** True while the app should ask for the storage permission again. */
    var askStorage by mutableStateOf(false)

    /** Android and the user can take the permission away between two uses of the app. */
    fun checkStorage() {
        storageChecks++
        val granted = hasStorageAccess(getApplication())
        val had = prefs.getBoolean("had_storage", false)
        // Asked on the first start, and again whenever a granted permission disappears.
        if (granted) askStorage = false
        else if (had || !prefs.getBoolean("asked_storage", false)) askStorage = true
        prefs.edit().putBoolean("asked_storage", true).apply()
        // Remembered as false after asking once, so "Later" is not asked again on every return.
        if (granted != had) prefs.edit().putBoolean("had_storage", granted).apply()
    }

    /** A readable message for a file that could not be opened; asks for the permission if it is missing. */
    private fun readError(e: Exception): String? {
        if (e !is SecurityException) return e.message
        if (!hasStorageAccess(getApplication())) { askStorage = true; return null }
        return t(
            "رفض النظام قراءة هذا الملف. اختره من جديد من التخزين الداخلي أو مجلده، لا من قائمة الملفات الأخيرة.",
            "Android refused to read this file. Pick it again from internal storage or its folder, not from Recent.",
        )
    }

    /** "owner/name" of the connected repository, or null with the reason shown. */
    fun repoName(): String? = parseRepo(repo, login.orEmpty())?.let { "${it.first}/${it.second}" }
        ?: run { error = t("أدخل المستودع بصيغة owner/name", "Enter the repository as owner/name"); null }

    suspend fun <T> withApi(block: (GitHubApi) -> T): T {
        val value = token ?: throw IOException(t("سجل الدخول أولًا", "Sign in first"))
        return io { block(GitHubApi(transport, value)) }
    }

    val favorites = mutableStateListOf<String>().apply {
        addAll(prefs.getString("favorites", "").orEmpty().split('\n').filter { it.isNotBlank() })
    }
    fun toggleFavorite(name: String) {
        if (!favorites.remove(name)) favorites.add(name)
        prefs.edit().putString("favorites", favorites.joinToString("\n")).apply()
    }

    /** Where artifacts and release files are saved; the user's choice is remembered. */
    var downloadDir by mutableStateOf(
        prefs.getString("download_dir", null) ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    )
        private set
    fun changeDownloadDir(folder: File) {
        downloadDir = folder.absolutePath
        prefs.edit().putString("download_dir", downloadDir).apply()
    }

    suspend fun deleteRepository(fullName: String) {
        val value = token ?: throw IOException(t("سجل الدخول أولًا", "Sign in first"))
        val response = io { GitHubApi(transport, value).raw("DELETE", "/repos/$fullName") }
        if (!response.ok) throw ApiException(response.status, response.message)
        repos.remove(fullName)
        if (fullName in favorites) toggleFavorite(fullName)
        infoJob?.cancel()
        repoInfo = null; plan = null; result = null; repo = ""
        prefs.edit().remove("repo").apply()
    }

    fun reloadRepoInfo() = refreshRepoInfo()

    /**
     * A resolver for the signed address of a build artifact or release file. Token and repository are
     * captured now, so a retry still works after another repository is selected.
     */
    fun link(path: String, accept: String): (suspend () -> String)? {
        val value = token ?: return null
        val target = parseRepo(repo, login.orEmpty()) ?: return null
        val url = "https://api.github.com/repos/${target.first}/${target.second}/$path"
        val expired = t("انتهت صلاحية هذا الملف", "This file has expired")
        return {
            withContext(Dispatchers.IO) {
                // The token goes to api.github.com only; the redirect is read, not followed.
                val request = Request.Builder().url(url)
                    .header("Authorization", "Bearer $value").header("Accept", accept).header("User-Agent", "GitGoUp").build()
                OkHttpClient.Builder().followRedirects(false)
                    .connectTimeout(30, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build().newCall(request).execute().use { res ->
                    res.header("Location") ?: throw IOException(if (res.code == 410) expired else "HTTP ${res.code}")
                }
            }
        }
    }

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        addAll {
            var total = 0L
            uris.mapIndexed { index, uri ->
                readLimited(uri, displayName(uri) ?: "file").also { total += it.data.size; checkLimits(index + 1, total) }
            }
        }
    }

    /** Adds a whole folder, keeping its name and subfolders. */
    fun addFolder(tree: Uri) {
        val skip = skipJunk
        addAll {
            val resolver = getApplication<Application>().contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val rootName = displayName(DocumentsContract.buildDocumentUriUsingTree(tree, rootId)) ?: "folder"
            val out = ArrayList<AddedFile>()
            var total = 0L
            fun walk(id: String, path: String, depth: Int) {
                if (depth > 32) throw IOException(t("المجلدات متداخلة جدًا", "Folders are nested too deeply"))
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
                val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException(t("تعذرت قراءة المجلد: ", "Cannot read folder: ") + path)
                cursor.use {
                    while (it.moveToNext()) {
                        val childId = it.getString(0)
                        val name = it.getString(1) ?: continue
                        val childPath = "$path/$name"
                        // .git is never uploaded; other junk follows the user's setting.
                        if (name.equals(".git", ignoreCase = true) || (skip && Zip.isJunk(childPath))) continue
                        if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(childId, childPath, depth + 1)
                        else {
                            val file = readLimited(DocumentsContract.buildDocumentUriUsingTree(tree, childId), childPath)
                            out.add(file); total += file.data.size
                            checkLimits(out.size, total)
                        }
                    }
                }
            }
            walk(rootId, rootName, 0)
            out
        }
    }

    /** Same as [addFolder], reading through the storage permission. */
    fun addDirectory(root: File) {
        val skip = skipJunk
        addAll {
            val out = ArrayList<AddedFile>()
            var total = 0L
            fun walk(dir: File, path: String, depth: Int) {
                if (depth > 32) throw IOException(t("المجلدات متداخلة جدًا", "Folders are nested too deeply"))
                val children = dir.listFiles() ?: throw IOException(t("تعذرت قراءة المجلد: ", "Cannot read folder: ") + path)
                for (child in children.sortedBy { it.name }) {
                    val childPath = "$path/${child.name}"
                    // Links are not followed: they can lead outside the chosen folder.
                    if (Files.isSymbolicLink(child.toPath())) continue
                    if (child.name.equals(".git", ignoreCase = true) || (skip && Zip.isJunk(childPath))) continue
                    if (child.isDirectory) walk(child, childPath, depth + 1)
                    else {
                        val file = readLimited(Uri.fromFile(child), childPath)
                        out.add(file); total += file.data.size
                        checkLimits(out.size, total)
                    }
                }
            }
            walk(root, root.name, 0)
            out
        }
    }

    fun removeAddedFolder(name: String) { added.removeAll { it.name.startsWith("$name/") }; plan = null }
    fun removeAdded(file: AddedFile) { added.remove(file); plan = null }
    fun clearZip() { entries = emptyList(); zipName = null; refreshFiles() }

    /** Zip files plus hand-added files; a hand-added file replaces a zip file with the same path. */
    private fun outgoing(): List<ProjectFile>? {
        val all = LinkedHashMap<String, ProjectFile>()
        fileList?.files?.forEach { all[it.path] = it }
        for (file in added) {
            val path = addedPath(addedFolder, file.name) ?: run { error = t("مسار المجلد غير صالح", "Invalid folder path"); return null }
            all[path] = ProjectFile(path, 0) { file.data }
        }
        return all.values.toList()
    }

    val hasZip get() = fileList?.files?.isNotEmpty() == true
    val hasFiles get() = hasZip || added.isNotEmpty()

    fun loadZip(uri: Uri) {
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val (name, parsed) = io {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "project.zip"
                    val bytes = resolver.openInputStream(uri)!!.use { it.readBytes() }
                    name to Zip.read(bytes)
                }
                entries = parsed; zipName = name; refreshFiles()
            } catch (e: Exception) {
                entries = emptyList(); zipName = null; fileList = null; error = readError(e)
            } catch (e: OutOfMemoryError) {
                entries = emptyList(); zipName = null; fileList = null; error = t("الملف كبير جدًا على ذاكرة الجهاز", "The zip is too large for this device")
            }
        }
    }

    private fun refreshFiles() { plan = null; fileList = if (zipName == null) null else Zip.fileList(entries, skipJunk, stripRoot) }
    fun changeStrip(value: Boolean) { stripRoot = value; refreshFiles() }
    fun changeJunk(value: Boolean) { skipJunk = value; refreshFiles() }

    private fun request(): PushRequest? {
        val target = parseRepo(repo, login.orEmpty()) ?: return fail(t("أدخل المستودع بصيغة owner/name", "Enter the repository as owner/name"))
        val an = authorName.trim()
        val am = authorEmail.trim()
        if (an.isEmpty() != am.isEmpty()) return fail(t("املأ اسم صاحب الـ commit وبريده معًا، أو اتركهما فارغين", "Fill in both the author name and email, or neither"))
        var release: Release? = null
        if (sendTag) {
            val v = tag.trim()
            if (!validTag(v)) return fail(t("أدخل وسمًا صالحًا مثل v1.0.0", "Enter a valid tag, e.g. v1.0.0"))
            release = Release(v, releaseName.trim().ifEmpty { v }, releaseBody, draft, prerelease, page = makeRelease)
        }
        return PushRequest(
            target.first, target.second, branch.trim().ifEmpty { "main" }, message.trim().ifEmpty { "Update via GitGoUp" }, mode,
            deleteMissing && hasZip, newRepo, privateRepo, if (an.isEmpty()) null else Author(an, am), release,
        )
    }

    private fun fail(text: String): PushRequest? { error = text; return null }

    fun preview() = execute(upload = false) { req, files, pusher, _ ->
        status = t("جارٍ تجهيز المعاينة…", "Preparing preview…")
        log(status)
        val ready = io { pusher.preview(req, files) }
        plan = ready; status = t("المعاينة جاهزة", "Preview ready")
        log("+${ready.add.size} ~${ready.modified.size} -${ready.delete.size} =${ready.same.size}", LogKind.SUCCESS)
    }

    fun push() = execute(upload = true) { req, files, pusher, created ->
        plan = null; result = null; percent = 2; status = t("جارٍ البدء…", "Starting…")
        log("${req.owner}/${req.repo} @ ${req.branch}")
        log(if (files.isEmpty()) t("إرسال التاغ بدون ملفات", "Sending the tag without files") else t("عدد الملفات: ", "Files: ") + files.size)
        val done = io {
            pusher.push(req, files) { step, p, detail ->
                // Not the screen's scope: the notification keeps moving after the screen is gone.
                Uploads.scope.launch {
                    if (step == Step.REPO_CREATED) { repo = detail; newRepo = false; created() }
                    percent = maxOf(percent, p); status = stepText(step, detail)
                    log(status)
                    Uploads.progress(percent, status)
                }
            }
        }
        result = done; percent = 100
        if (done.changed || done.tagUrl != null || done.releaseUrl != null) BuildWatch.watch(getApplication(), done.fullName, sha = done.sha)
        status = if (done.releaseError != null) t("فشل إرسال التاغ أو الإصدار", "Tag or release failed") else t("تم", "Done")
        if (!done.changed && files.isNotEmpty()) log(t("لم تتغير أي ملفات", "No file changes"))
        else if (done.changed) log("commit ${done.sha.take(7)}", LogKind.SUCCESS)
        done.releaseError?.let { failed = true; log(it, LogKind.ERROR) } ?: log(status, LogKind.SUCCESS)
        repo = done.fullName; newRepo = false
        prefs.edit().putString("repo", done.fullName).putString("branch", req.branch)
            .putString("an", authorName.trim()).putString("am", authorEmail.trim()).apply()
        if (done.releaseUrl != null || done.tagUrl != null) { sendTag = false; tag = ""; releaseName = ""; releaseBody = "" }
        refreshRepoInfo()
    }

    private fun execute(upload: Boolean, block: suspend (PushRequest, List<ProjectFile>, Pusher, () -> Unit) -> Unit) {
        val value = token ?: return
        if (busy || reading) return
        if (!hasFiles && !sendTag) { error = t("أضف ملفات أو فعّل إرسال التاغ", "Add files or turn on the tag"); return }
        // Without a zip, a force push would wipe the repository and keep only the added files.
        if (hasFiles && !hasZip && mode == Mode.FORCE) { error = t("الرفع الإجباري يتطلب ملف zip", "Force push needs a zip file"); return }
        if (!hasFiles && newRepo) { error = t("المستودع الجديد يحتاج ملفات", "A new repository needs files"); return }
        val files = outgoing() ?: return
        val req = request() ?: return
        // A push started by an earlier screen may still be running.
        if (Uploads.running) { error = t("هناك رفع جارٍ، انتظر إشعار انتهائه", "An upload is running, wait for its notification"); return }
        launchPush(upload, req, files, Pusher(GitHubApi(transport, value)), block)
    }

    private fun launchPush(
        upload: Boolean, req: PushRequest, files: List<ProjectFile>, pusher: Pusher,
        block: suspend (PushRequest, List<ProjectFile>, Pusher, () -> Unit) -> Unit,
    ) {
        if (busy || Uploads.running) return
        busy = true; error = null; failed = false
        logs.clear(); result = null; percent = 0; status = ""
        val name = "${req.owner}/${req.repo}"
        if (upload) Uploads.begin(getApplication(), name, t("جارٍ البدء…", "Starting…"))
        // A repository created by a failed attempt must not be created again.
        var next = req
        fun failedUpload() {
            if (!upload) return
            // A force push is confirmed in the app, never repeated from a notification.
            val again: (() -> Unit)? = if (next.mode == Mode.FORCE) null else {
                { launchPush(true, next, files, pusher, block) }
            }
            Uploads.finish(false, error.orEmpty(), again)
        }
        (if (upload) Uploads.scope else viewModelScope).launch {
            try {
                block(next, files, pusher) { next = next.copy(newRepo = false) }
                // A failed tag or release does not offer a retry: the commit is already there.
                if (upload) Uploads.finish(!failed, result?.releaseError ?: status)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TagExistsException) {
                error = t("الوسم موجود مسبقًا: ", "Tag already exists: ") + e.tag
                onFailure(); failedUpload()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                onFailure(); failedUpload()
            } catch (e: OutOfMemoryError) {
                error = t("نفدت ذاكرة الجهاز", "Out of memory")
                onFailure(); failedUpload()
            } finally { busy = false }
        }
    }

    /** Keeps the progress where it stopped and records the reason in the log. */
    private fun onFailure() {
        failed = true; status = t("فشلت العملية", "Failed")
        error?.let { log(it, LogKind.ERROR) }
    }

    private fun stepText(step: Step, detail: String) = when (step) {
        Step.INIT -> t("تهيئة مستودع فارغ…", "Initialising empty repository…")
        Step.COMPARE -> t("مقارنة الملفات…", "Comparing files…")
        Step.UPLOAD -> t("رفع الملفات ", "Uploading files ") + detail
        Step.TREE -> t("بناء الشجرة…", "Building tree…")
        Step.COMMIT -> t("إنشاء الـ commit…", "Creating commit…")
        Step.BRANCH -> t("تحديث الفرع…", "Updating branch…")
        Step.RELEASE -> t("إنشاء الإصدار…", "Creating release…")
        Step.TAG -> t("إرسال التاغ ", "Sending tag ") + detail
        Step.NEW_BRANCH -> t("سيُنشأ الفرع ", "Creating branch ") + detail
        Step.REPO_CREATED -> t("تم إنشاء المستودع ", "Repository created ") + detail
    }
}
