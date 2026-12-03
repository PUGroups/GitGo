package com.gitpusher.app.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/** Reads the zip central directory directly, because java.util.zip does not expose Unix file modes. */
class ZipEntryData(
    private val buf: ByteArray, val raw: String, val method: Int, private val csize: Int,
    val usize: Long, private val off: Int, private val flags: Int, val unix: Int,
) {
    fun bytes(): ByteArray {
        require(flags and 1 == 0) { "Encrypted zip is not supported" }
        val bb = le(buf)
        require(bb.getInt(off) == 0x04034b50) { "Bad local header: $raw" }
        val start = off + 30 + bb.u16(off + 26) + bb.u16(off + 28)
        if (method == 0) return buf.copyOfRange(start, start + csize)
        require(method == 8) { "Unsupported compression ($method) in $raw" }
        val inf = Inflater(true)
        try {
            inf.setInput(buf, start, csize)
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(32768)
            while (!inf.finished()) {
                val n = inf.inflate(chunk)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) error("Truncated data: $raw")
                out.write(chunk, 0, n)
            }
            return out.toByteArray()
        } finally { inf.end() }
    }
}

/** A file to upload, from the zip or added by hand. [unix] is 0 when unknown. */
class ProjectFile(val path: String, val unix: Int, val bytes: () -> ByteArray)
class FileList(val files: List<ProjectFile>, val skipped: Int, val root: String)

private fun le(b: ByteArray): ByteBuffer = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
private fun ByteBuffer.u16(i: Int) = getShort(i).toInt() and 0xFFFF
private fun ByteBuffer.u32(i: Int) = getInt(i).toLong() and 0xFFFFFFFFL

/** Repository path for a hand-added file, or null when the folder or name is unsafe. */
fun addedPath(folder: String, name: String): String? {
    val parts = "$folder/$name".replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." }
    if (parts.isEmpty() || parts.any { it == ".." || it.equals(".git", ignoreCase = true) }) return null
    return parts.joinToString("/")
}

object Zip {
    private val junk = Regex("(^|/)(\\.git|node_modules|__MACOSX)(/|$)|(^|/)(\\.DS_Store|Thumbs\\.db)$")

    fun isJunk(path: String) = junk.containsMatchIn(path)

    fun read(buf: ByteArray): List<ZipEntryData> {
        val bb = le(buf)
        var eocd = -1
        var i = buf.size - 22
        while (i >= maxOf(0, buf.size - 22 - 65535)) { if (bb.getInt(i) == 0x06054b50) { eocd = i; break }; i-- }
        require(eocd >= 0) { "Not a valid zip file" }
        var count = bb.u16(eocd + 10).toLong()
        var cd = bb.u32(eocd + 16)
        if ((count == 0xFFFFL || cd == 0xFFFFFFFFL) && eocd >= 20 && bb.getInt(eocd - 20) == 0x07064b50) {
            val z = bb.getLong(eocd - 12).toInt()
            if (bb.getInt(z) == 0x06064b50) { count = bb.getLong(z + 32); cd = bb.getLong(z + 48) }
        }
        var p = cd.toInt()
        val out = ArrayList<ZipEntryData>()
        repeat(count.toInt()) {
            require(bb.getInt(p) == 0x02014b50) { "Corrupt zip directory" }
            val made = bb.u16(p + 4); val flags = bb.u16(p + 8); val method = bb.u16(p + 10)
            var csize = bb.u32(p + 20); var usize = bb.u32(p + 24)
            val nl = bb.u16(p + 28); val el = bb.u16(p + 30); val cl = bb.u16(p + 32)
            val ext = bb.u32(p + 38); var off = bb.u32(p + 42)
            val name = String(buf, p + 46, nl, Charsets.UTF_8)
            var q = p + 46 + nl
            val end = q + el
            while (q + 4 <= end) {
                val id = bb.u16(q); val size = bb.u16(q + 2); var r = q + 4
                if (id == 1) {
                    if (usize == 0xFFFFFFFFL) { usize = bb.getLong(r); r += 8 }
                    if (csize == 0xFFFFFFFFL) { csize = bb.getLong(r); r += 8 }
                    if (off == 0xFFFFFFFFL) { off = bb.getLong(r) }
                }
                q += 4 + size
            }
            val unix = if (made shr 8 == 3) (ext shr 16).toInt() else 0
            if (!name.endsWith("/")) out.add(ZipEntryData(buf, name, method, csize.toInt(), usize, off.toInt(), flags, unix))
            p += 46 + nl + el + cl
        }
        return out
    }

    fun fileList(entries: List<ZipEntryData>, skipJunk: Boolean, stripRoot: Boolean): FileList {
        var skipped = 0
        var list = ArrayList<ProjectFile>()
        for (e in entries) {
            val path = e.raw.replace('\\', '/').replace(Regex("^(\\./)+"), "").trimStart('/')
            if (path.isEmpty() || ".." in path.split('/') || (skipJunk && junk.containsMatchIn(path))) { skipped++; continue }
            list.add(ProjectFile(path, e.unix, e::bytes))
        }
        var root = ""
        if (stripRoot && list.isNotEmpty()) {
            val first = list[0].path.substringBefore('/')
            if (list.all { it.path.startsWith("$first/") }) {
                root = first
                list = ArrayList(list.map { ProjectFile(it.path.substring(first.length + 1), it.unix, it.bytes) })
            }
        }
        return FileList(list, skipped, root)
    }
}
