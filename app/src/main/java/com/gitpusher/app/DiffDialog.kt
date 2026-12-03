package com.gitpusher.app

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gitpusher.app.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

private const val MAX_DIFF_BYTES = 300 * 1024

private class DiffResult(val lines: List<DiffLine> = emptyList(), val note: String? = null)

private suspend fun compare(vm: MainViewModel, file: PlannedFile): DiffResult {
    val binary = vm.t("ملف ثنائي أو كبير: لا يمكن عرض الفرق", "Binary or large file: no diff to show")
    val path = file.path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    val ref = URLEncoder.encode(vm.branch.trim().ifEmpty { "main" }, "UTF-8")
    val old: ByteArray? = vm.withRepo { api, base ->
        var found = api.raw("GET", "$base/contents/$path?ref=$ref")
        // A new branch is compared with the default branch, as the preview does.
        if (found.status == 404) found = api.raw("GET", "$base/contents/$path")
        if (!found.ok) throw ApiException(found.status, found.message)
        if (found.obj["size"].asLong > MAX_DIFF_BYTES) null
        else Base64.decode(api.get("$base/git/blobs/${found.obj["sha"].asString}")["content"].asString, Base64.DEFAULT)
    }
    return withContext(Dispatchers.Default) {
        val new = file.file.bytes()
        if (old == null || new.size > MAX_DIFF_BYTES || 0.toByte() in old || 0.toByte() in new) DiffResult(note = binary)
        else {
            val lines = diffLines(String(old), String(new))
            if (lines.isEmpty()) DiffResult(note = vm.t("المحتوى متطابق: تغيرت صلاحيات الملف أو نهايات الأسطر", "Same lines: only permissions or line endings changed"))
            else DiffResult(lines.take(2000))
        }
    }
}

@Composable
fun DiffDialog(vm: MainViewModel, file: PlannedFile, onClose: () -> Unit) {
    var result by remember(file) { mutableStateOf<DiffResult?>(null) }
    LaunchedEffect(file) {
        result = try {
            compare(vm, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiffResult(note = e.message ?: e.javaClass.simpleName)
        }
    }
    val text = Color(0xFFC9D1D9)
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF0D1117)).padding(12.dp)) {
            Text("⁦${file.path}⁩", color = text, fontWeight = FontWeight.Bold)
            val current = result
            if (current == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            current?.note?.let { Text(it, color = Color(0xFFFFD66B), fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp)) }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(vertical = 8.dp)) {
                    items(current?.lines.orEmpty()) { line ->
                        val (mark, color, back) = when (line.kind) {
                            DiffKind.ADD -> Triple("+ ", Color(0xFF7EE2A0), Color(0xFF12301F))
                            DiffKind.REMOVE -> Triple("- ", Color(0xFFFF8A80), Color(0xFF3A1517))
                            DiffKind.SAME -> Triple("  ", text, Color.Transparent)
                            DiffKind.GAP -> Triple("  ", Color(0xFF6E7681), Color.Transparent)
                        }
                        Text(mark + line.text, Modifier.fillMaxWidth().background(back), color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            TextButton(onClick = onClose) { Text(vm.t("إغلاق", "Close")) }
        }
    }
}
