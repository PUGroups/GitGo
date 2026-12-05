package com.gitpusher.app.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

enum class TokenKind { KEYWORD, STRING, COMMENT, NUMBER, MARK }

class Token(val start: Int, val end: Int, val kind: TokenKind)

private fun words(list: String) = list.split(' ').toHashSet()

private val cLike = words(
    "abstract actual as async await bool boolean break byte case catch char class companion const constructor continue " +
        "data default defer delete do double else enum export expect extends extern false final finally float fn for from " +
        "fun func function go goto if impl implements import in infix init inline instanceof int interface internal is " +
        "lateinit let long loop match mod module mut namespace new nil null object of open operator out override package " +
        "private protected pub public readonly reified return sealed select self short signed static struct super suspend " +
        "switch synchronized tailrec template this throw throws trait transient true try type typealias typedef typeof " +
        "undefined union unsafe unsigned use using val var vararg virtual void volatile when where while with yield"
)
private val hashLike = words(
    "and as assert async await begin break case class continue def del do done elif else elsif end esac except export " +
        "False false fi finally for from function global if import in is lambda local module None nil nonlocal not null on " +
        "or pass raise require rescue return then True true try unless until while with yes no off yield echo set"
)
private val sqlWords = words(
    "add all alter and as asc between by case create delete desc distinct drop else end exists foreign from group having " +
        "in index inner insert into is join key left like limit not null on or order outer primary references right select " +
        "set table then union unique update values view when where"
)

// Written as "run, then (escape, run)*" so that long strings do not recurse once per character.
private fun quoted(q: String, stop: String) = "$q[^$q\\\\$stop]*+(?:\\\\.[^$q\\\\$stop]*+)*+$q"
private val STRINGS = "\"\"\"[\\s\\S]*?\"\"\"|" + quoted("\"", "\\n") + "|" + quoted("'", "\\n") + "|" + quoted("`", "")
private const val NUMBERS = "\\b(?:0[xX][0-9a-fA-F_]+|\\d[\\d_]*(?:\\.\\d+)?(?:[eE][+-]?\\d+)?[fFLuU]?)\\b"

// Groups: 1 comment, 2 string, 3 number, 4 word, 5 mark.
private fun grammar(comment: String, strings: String = STRINGS, mark: String = "@[A-Za-z_]\\w*") =
    Regex("($comment)|($strings)|($NUMBERS)|([A-Za-z_]\\w*)|($mark)")

private val slash = grammar("//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)")
private val hash = grammar("(?<![^\\s])#[^\\n]*")
private val dashes = grammar("--[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)")
private val css = grammar("/\\*[\\s\\S]*?(?:\\*/|$)", mark = "[@#.][A-Za-z_][\\w-]*")
private val markup = grammar("<!--[\\s\\S]*?(?:-->|$)", "\"[^\"\\n]*\"|(?<==)'[^'\\n]*'", "</?[A-Za-z][\\w:.-]*|/?>")
private val markdown = Regex("(<!--[\\s\\S]*?-->)|(```[\\s\\S]*?(?:```|$)|`[^`\\n]+`)|(?!)()|(?!)()|((?m)^#{1,6} .*$|\\*\\*[^*\\n]+\\*\\*)")
private val plainData = grammar("(?!)")

/** Colour ranges for [text], chosen by the file's extension. Unknown types stay plain. */
fun highlight(text: String, fileName: String): List<Token> {
    val name = fileName.substringAfterLast('/').lowercase()
    val ext = name.substringAfterLast('.', "")
    var words: Set<String> = emptySet()
    val rule = when {
        ext in setOf("kt", "kts", "java", "js", "jsx", "ts", "tsx", "mjs", "c", "h", "cpp", "cc", "hpp", "cs", "go", "rs", "swift", "dart", "php", "gradle", "scala", "groovy", "proto") -> slash.also { words = cLike }
        ext in setOf("py", "sh", "bash", "yml", "yaml", "toml", "rb", "properties", "conf", "ini", "env", "pro", "r", "pl", "ps1") ||
            name in setOf("dockerfile", "makefile", ".gitignore", ".env", "gemfile") -> hash.also { words = hashLike }
        ext in setOf("sql", "lua") -> dashes.also { words = if (ext == "sql") sqlWords else hashLike }
        ext in setOf("css", "scss", "less") -> css
        ext in setOf("xml", "html", "htm", "svg", "vue", "svelte", "plist") -> markup
        ext in setOf("md", "markdown") -> markdown
        ext == "json" -> plainData.also { words = setOf("true", "false", "null") }
        else -> return emptyList()
    }
    val out = ArrayList<Token>()
    // A pathological file must lose its colours, not crash the editor.
    try { for (m in rule.findAll(text)) {
        val g = m.groups
        val kind = when {
            g[1] != null -> TokenKind.COMMENT
            g[2] != null -> TokenKind.STRING
            g[3] != null -> TokenKind.NUMBER
            g[4] != null -> if (m.value in words || (ext == "sql" && m.value.lowercase() in words)) TokenKind.KEYWORD else continue
            g[5] != null -> TokenKind.MARK
            else -> continue
        }
        out.add(Token(m.range.first, m.range.last + 1, kind))
    } } catch (e: StackOverflowError) { return out }
    return out
}

/** Start positions of [query], without overlaps. */
fun findAll(text: String, query: String, ignoreCase: Boolean): List<Int> {
    if (query.isEmpty()) return emptyList()
    val out = ArrayList<Int>()
    var from = text.indexOf(query, 0, ignoreCase)
    while (from >= 0) {
        out.add(from)
        from = text.indexOf(query, from + query.length, ignoreCase)
    }
    return out
}

/** A text file as edited: line endings and the byte order mark are put back when saving. */
class TextFile(val text: String, private val crlf: Boolean, private val bom: Boolean) {
    fun bytes(edited: String): ByteArray {
        val body = if (crlf) edited.replace("\r\n", "\n").replace("\n", "\r\n") else edited
        return ((if (bom) "\uFEFF" else "") + body).toByteArray(Charsets.UTF_8)
    }

    companion object {
        /** Null when the bytes are not UTF-8 text, so binary files are never damaged. */
        fun read(data: ByteArray): TextFile? {
            if (data.any { it == 0.toByte() }) return null
            var text = try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString()
            } catch (e: CharacterCodingException) {
                return null
            }
            val bom = text.startsWith("\uFEFF")
            if (bom) text = text.substring(1)
            // Only a file that uses CRLF everywhere is normalised; mixed endings are left untouched.
            val breaks = text.count { it == '\n' }
            val crlf = breaks > 0 && Regex("\r\n").findAll(text).count() == breaks
            return TextFile(if (crlf) text.replace("\r\n", "\n") else text, crlf, bom)
        }
    }
}
