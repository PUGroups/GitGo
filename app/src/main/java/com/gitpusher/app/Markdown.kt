package com.gitpusher.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val inline = Regex(
    "`([^`]+)`" + // 1 code
        "|\\*\\*(.+?)\\*\\*" + // 2 bold
        "|~~(.+?)~~" + // 3 strike
        "|!?\\[([^\\]]*)\\]\\(([^)\\s]+)[^)]*\\)" + // 4 5 link or image
        "|(?<![*\\w])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![*\\w])" + // 6 italic
        "|(?<!\\w)_(?![\\s_])(.+?)(?<![\\s_])_(?!\\w)" // 7 italic
)

private fun styled(text: String, link: Color, code: Color): AnnotatedString = buildAnnotatedString {
    var from = 0
    inline.findAll(text).forEach { m ->
        append(text.substring(from, m.range.first))
        val g = m.groups
        fun nested(style: SpanStyle, inner: String) = withStyle(style) { append(styled(inner, link, code)) }
        when {
            g[1] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code)) { append(g[1]!!.value) }
            g[2] != null -> nested(SpanStyle(fontWeight = FontWeight.Bold), g[2]!!.value)
            g[3] != null -> nested(SpanStyle(textDecoration = TextDecoration.LineThrough), g[3]!!.value)
            g[5] != null -> nested(SpanStyle(color = link, textDecoration = TextDecoration.Underline), g[4]?.value?.ifEmpty { null } ?: g[5]!!.value)
            else -> nested(SpanStyle(fontStyle = FontStyle.Italic), (g[6] ?: g[7])!!.value)
        }
        from = m.range.last + 1
    }
    append(text.substring(from))
}

private val picture = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
private val htmlImage = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
private val altText = Regex("alt=\"([^\"]*)\"")
private val htmlTag = Regex(
    "</?(?:div|p|br|a|b|i|em|strong|h[1-6]|span|center|sub|sup|picture|source|details|summary|table|thead|tbody|tr|td|th|ul|ol|li|kbd|code|pre|hr)\\b[^>]*>",
    RegexOption.IGNORE_CASE,
)

/** READMEs mix HTML and pictures into Markdown: keep their words, drop the markup. Code blocks stay as they are. */
private fun simplify(source: String): String = source.split("```").mapIndexed { index, part ->
    if (index % 2 == 1) part else part
        .replace(picture) { it.groupValues[1] }
        .replace(htmlImage) { altText.find(it.value)?.groupValues?.get(1).orEmpty() }
        .replace(htmlTag, "")
        .replace(Regex("\n{3,}"), "\n\n")
}.joinToString("```")

/** A light offline preview of GitHub Markdown: enough for release notes, not a full renderer. */
@Composable
fun Markdown(source: String, modifier: Modifier = Modifier, withoutHtml: Boolean = false) {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.surfaceVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    // Each line takes its direction from its own text, so Arabic and English both read correctly.
    @Composable
    fun Line(text: String, size: Int = 14, bold: Boolean = false, color: Color = Color.Unspecified, indent: Int = 0) = Text(
        styled(text, link, code), Modifier.fillMaxWidth().padding(start = indent.dp), color = color, fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else null, style = TextStyle(textDirection = TextDirection.Content),
    )

    @Composable
    fun Block(lines: List<String>) = Text(
        lines.joinToString("\n"),
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(code).horizontalScroll(rememberScrollState()).padding(10.dp),
        fontFamily = FontFamily.Monospace, fontSize = 12.sp, softWrap = false, style = TextStyle(textDirection = TextDirection.Ltr),
    )

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val lines = source.replace(Regex("(?s)<!--.*?-->"), "").replace("\r", "")
            .let { if (withoutHtml) simplify(it) else it }.split('\n')
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val line = raw.trim()
            val depth = (raw.length - raw.trimStart().length) / 2 * 12
            val heading = Regex("^(#{1,6})\\s+(.*)").find(line)
            val task = Regex("^[-*+] \\[([ xX])\\] (.*)").find(line)
            val bullet = Regex("^[-*+] (.*)").find(line)
            val number = Regex("^(\\d+)[.)] (.*)").find(line)
            when {
                line.startsWith("```") -> {
                    val body = ArrayList<String>()
                    while (++i < lines.size && !lines[i].trim().startsWith("```")) body.add(lines[i])
                    Block(body)
                }
                // Tables keep their text layout.
                line.startsWith("|") -> {
                    val rows = arrayListOf(line)
                    while (i + 1 < lines.size && lines[i + 1].trim().startsWith("|")) rows.add(lines[++i].trim())
                    Block(rows)
                }
                line.isEmpty() -> Spacer(Modifier.height(4.dp))
                heading != null -> {
                    val level = heading.groupValues[1].length
                    Line(heading.groupValues[2], size = if (level == 1) 22 else if (level == 2) 19 else 16, bold = true)
                    if (level <= 2) HorizontalDivider()
                }
                line.matches(Regex("(-{3,}|\\*{3,}|_{3,})")) -> HorizontalDivider()
                line.startsWith(">") -> Column(Modifier.border(1.dp, muted.copy(alpha = 0.4f), RoundedCornerShape(8.dp)).padding(8.dp)) {
                    Line(line.trimStart('>', ' '), color = muted)
                }
                task != null -> Line((if (task.groupValues[1] == " ") "☐ " else "☑ ") + task.groupValues[2], indent = depth)
                bullet != null -> Line("• " + bullet.groupValues[1], indent = depth)
                number != null -> Line("${number.groupValues[1]}. ${number.groupValues[2]}", indent = depth)
                else -> Line(line)
            }
            i++
        }
    }
}

/** A description box with two views: the text being written, and how it will look. */
@Composable
fun NotesField(vm: MainViewModel, value: String, onChange: (String) -> Unit, label: String, lines: Int) {
    var preview by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !preview, onClick = { preview = false }, label = { Text(vm.t("كتابة", "Write")) })
            FilterChip(selected = preview, onClick = { preview = true }, label = { Text(vm.t("معاينة", "Preview")) })
        }
        if (!preview) OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = lines)
        else Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).padding(12.dp)) {
            if (value.isBlank()) Text(vm.t("لا يوجد وصف لمعاينته", "Nothing to preview"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Markdown(value)
        }
    }
}
