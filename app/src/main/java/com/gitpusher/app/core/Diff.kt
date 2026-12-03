package com.gitpusher.app.core

enum class DiffKind { SAME, ADD, REMOVE, GAP }
class DiffLine(val kind: DiffKind, val text: String)

private fun lines(text: String) = if (text.isEmpty()) emptyList() else text.replace("\r\n", "\n").removeSuffix("\n").split('\n')

/** A line diff that keeps [context] unchanged lines around each change. Empty when the lines are equal. */
fun diffLines(old: String, new: String, context: Int = 3): List<DiffLine> {
    val a = lines(old)
    val b = lines(new)
    var start = 0
    while (start < a.size && start < b.size && a[start] == b[start]) start++
    var end = 0
    while (end < a.size - start && end < b.size - start && a[a.size - 1 - end] == b[b.size - 1 - end]) end++
    val x = a.subList(start, a.size - end)
    val y = b.subList(start, b.size - end)
    val all = ArrayList<DiffLine>()
    a.subList(0, start).forEach { all.add(DiffLine(DiffKind.SAME, it)) }
    if (x.size.toLong() * y.size > 4_000_000L) {
        // Too large to align line by line: show the whole changed block.
        x.forEach { all.add(DiffLine(DiffKind.REMOVE, it)) }
        y.forEach { all.add(DiffLine(DiffKind.ADD, it)) }
    } else {
        // Longest common subsequence, filled from the end.
        val t = Array(x.size + 1) { IntArray(y.size + 1) }
        for (i in x.indices.reversed()) for (j in y.indices.reversed()) {
            t[i][j] = if (x[i] == y[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
        }
        var i = 0
        var j = 0
        while (i < x.size || j < y.size) {
            if (i < x.size && j < y.size && x[i] == y[j]) { all.add(DiffLine(DiffKind.SAME, x[i])); i++; j++ }
            else if (i < x.size && (j == y.size || t[i + 1][j] >= t[i][j + 1])) all.add(DiffLine(DiffKind.REMOVE, x[i++]))
            else all.add(DiffLine(DiffKind.ADD, y[j++]))
        }
    }
    a.subList(a.size - end, a.size).forEach { all.add(DiffLine(DiffKind.SAME, it)) }

    val keep = BooleanArray(all.size)
    all.forEachIndexed { i, line ->
        if (line.kind != DiffKind.SAME) for (k in maxOf(0, i - context)..minOf(all.size - 1, i + context)) keep[k] = true
    }
    val out = ArrayList<DiffLine>()
    all.forEachIndexed { i, line ->
        if (keep[i]) out.add(line)
        else if (out.isNotEmpty() && out.last().kind != DiffKind.GAP) out.add(DiffLine(DiffKind.GAP, "..."))
    }
    return out
}
