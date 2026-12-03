package com.gitpusher.app.core

import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class Mode { UPDATE, ADD, FORCE }

/** A tag to send. With [page] false only the git tag is created, without a GitHub Release. */
class Release(val tag: String, val name: String, val body: String, val draft: Boolean, val prerelease: Boolean, val page: Boolean = true)
class Author(val name: String, val email: String)
data class PushRequest(
    val owner: String, val repo: String, val branch: String, val message: String, val mode: Mode,
    val deleteMissing: Boolean = false, val newRepo: Boolean = false, val privateRepo: Boolean = true,
    val author: Author? = null, val release: Release? = null,
)

class PlannedFile(val file: ProjectFile, val mode: String, var sha: String = "") { val path get() = file.path }
class Plan(val add: List<PlannedFile>, val modified: List<PlannedFile>, val same: List<PlannedFile>, val delete: List<String>)

class PushResult(
    val fullName: String, val sha: String, val changed: Boolean,
    val releaseUrl: String? = null, val releaseError: String? = null, val tagUrl: String? = null,
) { val commitUrl get() = "https://github.com/$fullName/commit/$sha" }

enum class Step { INIT, COMPARE, UPLOAD, TREE, COMMIT, BRANCH, RELEASE, TAG, NEW_BRANCH, REPO_CREATED }
fun interface Progress { fun report(step: Step, percent: Int, detail: String) }

class TagExistsException(val tag: String) : Exception("Tag already exists: $tag")

private class Remote(val head: String, val tree: String, val files: Map<String, Pair<String, String>>)
private class Base(val remote: Remote?, val onBranch: Boolean, val empty: Boolean)

fun blobSha(data: ByteArray): String {
    val md = MessageDigest.getInstance("SHA-1")
    md.update("blob ${data.size}\u0000".toByteArray())
    return md.digest(data).joinToString("") { "%02x".format(it) }
}

fun validTag(t: String): Boolean {
    if (t.isEmpty() || t == "@") return false
    if (Regex("[\\x00-\\x20\\x7f~^:?*\\[\\\\]|\\.\\.|@\\{|//|^[-/]|[/.]$").containsMatchIn(t)) return false
    return t.split('/').none { it.startsWith(".") || it.endsWith(".lock") }
}

/** Accepts "owner/name", a GitHub URL, or just "name" for the signed-in user. */
fun parseRepo(input: String, login: String): Pair<String, String>? {
    val v = input.trim().removePrefix("https://github.com/").removePrefix("http://github.com/").removeSuffix("/").removeSuffix(".git")
    val ok = Regex("[A-Za-z0-9_.-]+")
    val p = v.split('/')
    if (p.any { !ok.matches(it) || it == "." || it == ".." }) return null
    return when (p.size) { 1 -> login to p[0]; 2 -> p[0] to p[1]; else -> null }
}

private fun refPath(ref: String) = ref.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

class Pusher(private val api: GitHubApi) {
    private fun remote(base: String, branch: String): Remote? {
        val ref = api.raw("GET", "$base/git/ref/heads/${refPath(branch)}")
        if (ref.status == 404 || ref.status == 409) return null
        if (!ref.ok) throw ApiException(ref.status, ref.message)
        val head = ref.obj["object"].asJsonObject["sha"].asString
        val tree = api.get("$base/git/commits/$head")["tree"].asJsonObject["sha"].asString
        val listing = api.get("$base/git/trees/$tree?recursive=1")
        if (listing["truncated"]?.asBoolean == true) throw ApiException(0, "Repository tree is too large")
        val files = listing["tree"].asJsonArray.map { it.asJsonObject }.filter { it["type"].asString == "blob" }
            .associate { it["path"].asString to (it["sha"].asString to it["mode"].asString) }
        return Remote(head, tree, files)
    }

    /** The tree to compare against: the branch itself, or the default branch when the branch is new. */
    private fun resolveBase(base: String, branch: String, mode: Mode): Base {
        remote(base, branch)?.let { return Base(it, onBranch = true, empty = false) }
        val commits = api.raw("GET", "$base/commits?per_page=1")
        if (commits.status == 409) return Base(null, onBranch = false, empty = true)
        if (!commits.ok) throw ApiException(commits.status, commits.message)
        val fallback = if (mode == Mode.FORCE) null else remote(base, api.get(base)["default_branch"].asString)
        return Base(fallback, onBranch = false, empty = false)
    }

    private fun modeOf(unix: Int, old: String?): String = when {
        unix == 0 -> if (old == "100755") "100755" else "100644" // zip without Unix permissions: keep the executable bit
        unix and 0xF000 == 0xA000 -> "120000"
        unix and 0x49 != 0 -> "100755" // 0o111
        else -> "100644"
    }

    private fun plan(remote: Remote?, files: List<ProjectFile>, mode: Mode, deleteMissing: Boolean): Plan {
        val add = ArrayList<PlannedFile>(); val mod = ArrayList<PlannedFile>(); val same = ArrayList<PlannedFile>()
        for (f in files) {
            val old = remote?.files?.get(f.path)
            val p = PlannedFile(f, modeOf(f.unix, old?.second))
            when {
                mode == Mode.FORCE || old == null -> add.add(p)
                mode == Mode.ADD -> same.add(p)
                blobSha(f.bytes()) == old.first && p.mode == old.second -> same.add(p)
                else -> mod.add(p)
            }
        }
        val delete = if (mode == Mode.UPDATE && deleteMissing && remote != null) {
            val have = files.mapTo(HashSet()) { it.path }
            remote.files.keys.filter { it !in have }
        } else emptyList()
        return Plan(add, mod, same, delete)
    }

    fun preview(req: PushRequest, files: List<ProjectFile>): Plan {
        val remote = if (req.newRepo) null else resolveBase("/repos/${req.owner}/${req.repo}", req.branch, req.mode).remote
        return plan(remote, files, req.mode, req.deleteMissing)
    }

    fun push(req: PushRequest, files: List<ProjectFile>, progress: Progress): PushResult {
        if (files.isEmpty()) return tagOnly(req, progress)
        var owner = req.owner
        var name = req.repo
        if (req.newRepo) {
            val created = api.post("/user/repos", mapOf("name" to name, "private" to req.privateRepo, "auto_init" to false))
            owner = created["owner"].asJsonObject["login"].asString
            name = created["name"].asString
            progress.report(Step.REPO_CREATED, 3, "$owner/$name")
        }
        val full = "$owner/$name"
        val base = "/repos/$full"
        if (req.release != null && !req.newRepo) requireFreeTag(base, req.release.tag)
        var state = resolveBase(base, req.branch, req.mode)
        if (state.empty) {
            progress.report(Step.INIT, 4, "")
            api.call("PUT", "$base/contents/.gitgo", mapOf("message" to "Initialize repository", "content" to "aW5pdA=="))
            state = resolveBase(base, req.branch, req.mode)
        }
        if (!state.onBranch) progress.report(Step.NEW_BRANCH, 5, req.branch)
        val remote = state.remote
        progress.report(Step.COMPARE, 8, "")
        val plan = plan(remote, files, req.mode, req.deleteMissing)
        val up = plan.add + plan.modified

        if (req.mode != Mode.FORCE && remote != null && up.isEmpty() && plan.delete.isEmpty()) {
            // Nothing to commit. A release can still be published on the current head.
            if (req.release != null && !state.onBranch) api.post("$base/git/refs", mapOf("ref" to "refs/heads/${req.branch}", "sha" to remote.head))
            return release(full, remote.head, false, req.release, progress)
        }

        upload(base, up, progress)
        progress.report(Step.TREE, 82, "")
        val entries = up.map { mapOf("path" to it.path, "mode" to it.mode, "type" to "blob", "sha" to it.sha) } +
            plan.delete.map { mapOf("path" to it, "mode" to "100644", "type" to "blob", "sha" to null) }
        val treeBody = HashMap<String, Any>().apply {
            put("tree", entries)
            if (req.mode != Mode.FORCE && remote != null) put("base_tree", remote.tree)
        }
        val tree = api.post("$base/git/trees", treeBody)["sha"].asString

        progress.report(Step.COMMIT, 90, "")
        val commit = HashMap<String, Any>().apply {
            put("message", req.message)
            put("tree", tree)
            put("parents", if (req.mode == Mode.FORCE || remote == null) emptyList<String>() else listOf(remote.head))
            req.author?.let { val a = mapOf("name" to it.name, "email" to it.email); put("author", a); put("committer", a) }
        }
        val sha = api.post("$base/git/commits", commit)["sha"].asString

        progress.report(Step.BRANCH, 95, "")
        val ref = "$base/git/ref/heads/${refPath(req.branch)}"
        if (api.raw("GET", ref).ok) api.call("PATCH", "$base/git/refs/heads/${refPath(req.branch)}", mapOf("sha" to sha, "force" to (req.mode == Mode.FORCE)))
        else api.post("$base/git/refs", mapOf("ref" to "refs/heads/${req.branch}", "sha" to sha))
        return release(full, sha, true, req.release, progress)
    }

    private fun requireFreeTag(base: String, name: String) {
        val tag = api.raw("GET", "$base/git/ref/tags/${refPath(name)}")
        if (tag.ok) throw TagExistsException(name)
        if (tag.status != 404 && tag.status != 409) throw ApiException(tag.status, tag.message)
    }

    /** No files: tag the current head of the branch. Nothing is committed and no branch is created. */
    private fun tagOnly(req: PushRequest, progress: Progress): PushResult {
        val rel = requireNotNull(req.release) { "Nothing to send: add files or a tag" }
        require(!req.newRepo) { "A new repository has no commit to tag: add files" }
        val full = "${req.owner}/${req.repo}"
        val base = "/repos/$full"
        requireFreeTag(base, rel.tag)
        val ref = api.raw("GET", "$base/git/ref/heads/${refPath(req.branch)}")
        if (ref.status == 404 || ref.status == 409) throw ApiException(ref.status, "Branch not found or empty: ${req.branch}")
        if (!ref.ok) throw ApiException(ref.status, ref.message)
        return release(full, ref.obj["object"].asJsonObject["sha"].asString, false, rel, progress)
    }

    private fun upload(base: String, files: List<PlannedFile>, progress: Progress) {
        if (files.isEmpty()) return
        val pool = Executors.newFixedThreadPool(4)
        val done = AtomicInteger()
        try {
            val jobs = files.map { f ->
                pool.submit {
                    val content = Base64.getEncoder().encodeToString(f.file.bytes())
                    f.sha = api.post("$base/git/blobs", mapOf("content" to content, "encoding" to "base64"))["sha"].asString
                    val n = done.incrementAndGet()
                    progress.report(Step.UPLOAD, 20 + n * 60 / files.size, "$n/${files.size} · ${f.path}")
                }
            }
            jobs.forEach { try { it.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e } }
        } finally { pool.shutdownNow() }
    }

    /** A release failure is returned, not thrown: it must never hide a successful push. */
    private fun release(full: String, sha: String, changed: Boolean, rel: Release?, progress: Progress): PushResult {
        if (rel == null) return PushResult(full, sha, changed)
        progress.report(if (rel.page) Step.RELEASE else Step.TAG, 98, rel.tag)
        return try {
            if (!rel.page) {
                api.post("/repos/$full/git/refs", mapOf("ref" to "refs/tags/${rel.tag}", "sha" to sha))
                return PushResult(full, sha, changed, tagUrl = "https://github.com/$full/releases/tag/${refPath(rel.tag)}")
            }
            val made = api.post(
                "/repos/$full/releases",
                mapOf("tag_name" to rel.tag, "target_commitish" to sha, "name" to rel.name, "body" to rel.body, "draft" to rel.draft, "prerelease" to rel.prerelease),
            )
            PushResult(full, sha, changed, releaseUrl = made["html_url"].asString)
        } catch (e: Exception) {
            PushResult(full, sha, changed, releaseError = e.message ?: "error")
        }
    }
}
