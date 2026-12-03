package com.gitpusher.app

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val success = Color(0xFF7EE2A0)
private val failure = Color(0xFFFF8A80)

/** Progress bar with a percentage, the result links, and a terminal-style log window below. */
@Composable
fun ProgressCard(vm: MainViewModel) {
    val uri = LocalUriHandler.current
    val scheme = MaterialTheme.colorScheme
    val done = vm.result
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = scheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    vm.busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    vm.failed -> Glyph(R.drawable.gh_x, scheme.error, 20.dp)
                    else -> Glyph(R.drawable.gh_check, scheme.primary, 20.dp)
                }
                Text(vm.status.ifEmpty { vm.t("يرجى الانتظار…", "Please wait…") }, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2)
                // A preview has no measurable steps, so no number is shown for it.
                if (vm.percent > 0) Text("${vm.percent}%", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (vm.failed) scheme.error else scheme.primary)
            }
            if (vm.busy && vm.percent == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else ProgressBar(vm.percent / 100f, vm.busy, vm.failed)
            done?.let {
                TextButton(onClick = { uri.openUri(it.commitUrl) }) { IconLabel(R.drawable.gh_commit, "Commit ${it.sha.take(7)}") }
                it.tagUrl?.let { url -> TextButton(onClick = { uri.openUri(url) }) { IconLabel(R.drawable.gh_tag, vm.t("فتح التاغ", "Open tag")) } }
                it.releaseUrl?.let { url -> TextButton(onClick = { uri.openUri(url) }) { IconLabel(R.drawable.gh_tag, vm.t("فتح الإصدار", "Open release")) } }
                if (it.releaseError != null) Text(
                    vm.t("الـ commit موجود على GitHub لكن التاغ أو الإصدار فشل، التفاصيل في السجل.", "The commit is on GitHub but the tag or release failed, see the log."),
                    color = scheme.error, fontSize = 13.sp,
                )
            }
            if (vm.logs.isNotEmpty()) LogWindow(vm)
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, running: Boolean, failed: Boolean) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(450), label = "progress")
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.65f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alpha",
    )
    val colors = if (failed) listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error) else listOf(Color(0xFF5BC8FF), Color(0xFF3B6FE0), Color(0xFF9B4DFF))
    Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val alpha = if (running) pulse else 1f
        Box(Modifier.fillMaxWidth(shown).fillMaxHeight().clip(CircleShape).background(Brush.horizontalGradient(colors.map { it.copy(alpha = alpha) })))
    }
}

@Composable
private fun LogWindow(vm: MainViewModel) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    // Follow the newest line.
    LaunchedEffect(vm.logs.size, vm.logs.lastOrNull()) { if (vm.logs.isNotEmpty()) list.scrollToItem(vm.logs.lastIndex) }
    // A log is always dark and left-to-right, like a terminal.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF0D1117))) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF161B22)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(Color(0xFFFF5F57), Color(0xFFFEBC2E), Color(0xFF28C840)).forEach { Box(Modifier.size(10.dp).background(it, CircleShape)) }
                Text("Logs · ${vm.logs.size}", Modifier.padding(start = 6.dp), color = Color(0xFF8B949E), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            LazyColumn(Modifier.fillMaxWidth().height(180.dp).padding(horizontal = 12.dp, vertical = 8.dp), state = list) {
                items(vm.logs) { line ->
                    val color = when (line.kind) { LogKind.INFO -> Color(0xFFC9D1D9); LogKind.SUCCESS -> success; LogKind.ERROR -> failure }
                    Row {
                        Text(line.time, color = Color(0xFF6E7681), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Text(line.text, Modifier.padding(start = 8.dp), color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = {
            val text = vm.logs.joinToString("\n") { "${it.time} ${it.text}" }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("GitGoUp log", text))
        }) { Text(vm.t("نسخ السجل", "Copy log")) }
        TextButton(onClick = vm::clearLogs, enabled = !vm.busy) { Text(vm.t("مسح", "Clear")) }
    }
}
