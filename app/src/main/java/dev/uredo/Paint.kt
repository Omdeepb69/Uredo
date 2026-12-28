package dev.uredo

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em

enum class Tok { Word, Key, Type, Fn, Macro, Str, Num, Note, Life, Amp, Mut, Punct, Space }
data class Token(val k: Tok, val from: Int, val to: Int)

object Paint {
    val keys = setOf("as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum", "extern", "false", "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod", "move", "pub", "ref", "return", "self", "static", "struct", "super", "trait", "true", "type", "unsafe", "use", "where", "while", "macro_rules", "union")
    private val prim = setOf("i8", "i16", "i32", "i64", "i128", "isize", "u8", "u16", "u32", "u64", "u128", "usize", "f32", "f64", "bool", "char", "str")

    fun lex(s: String): List<Token> {
        val o = ArrayList<Token>(s.length / 4 + 8); var i = 0; val n = s.length
        fun add(k: Tok, e: Int) { o += Token(k, i, e); i = e }
        while (i < n) {
            val c = s[i]
            when {
                c.isWhitespace() -> { var e = i; while (e < n && s[e].isWhitespace()) e++; add(Tok.Space, e) }
                s.startsWith("//", i) -> { val e = s.indexOf('\n', i); add(Tok.Note, if (e < 0) n else e) }
                s.startsWith("/*", i) -> { var d = 1; var e = i + 2; while (e < n && d > 0) { if (s.startsWith("/*", e)) { d++; e += 2 } else if (s.startsWith("*/", e)) { d--; e += 2 } else e++ }; add(Tok.Note, minOf(e, n)) }
                c == '"' || (c == 'b' && s.getOrNull(i + 1) == '"') -> { var e = i + if (c == 'b') 2 else 1; while (e < n && s[e] != '"') e += if (s[e] == '\\') 2 else 1; add(Tok.Str, minOf(e + 1, n)) }
                c == 'r' && (s.getOrNull(i + 1) == '"' || (s.getOrNull(i + 1) == '#' && s.getOrNull(i + 2).let { it == '"' || it == '#' })) -> { var h = i + 1; while (h < n && s[h] == '#') h++; val end = "\"" + "#".repeat(h - i - 1); val e = s.indexOf(end, h + 1); add(Tok.Str, if (e < 0) n else e + end.length) }
                c == '\'' -> {
                    if (s.getOrNull(i + 1) == '\\') { val e = s.indexOf('\'', i + 3); add(Tok.Str, if (e < 0) n else e + 1) }
                    else { val cp = if (i + 1 < n) Character.charCount(s.codePointAt(i + 1)) else 1
                        if (s.getOrNull(i + 1 + cp) == '\'') add(Tok.Str, i + 2 + cp)
                        else { var e = i + 1; while (e < n && (s[e].isLetterOrDigit() || s[e] == '_')) e++; add(Tok.Life, maxOf(e, i + 1)) } }
                }
                c.isDigit() -> { var e = i; while (e < n && (s[e].isLetterOrDigit() || s[e] == '_' || (s[e] == '.' && s.getOrNull(e + 1)?.isDigit() == true))) e++; add(Tok.Num, e) }
                c.isLetter() || c == '_' -> {
                    var e = i; while (e < n && (s[e].isLetterOrDigit() || s[e] == '_')) e++
                    val w = s.substring(i, e); var q = e; while (q < n && s[q] == ' ') q++
                    add(when { w == "mut" -> Tok.Mut; w in keys -> Tok.Key; w in prim || w[0].isUpperCase() -> Tok.Type; s.getOrNull(e) == '!' && s.getOrNull(e + 1) != '=' -> Tok.Macro; s.getOrNull(q) == '(' || s.startsWith("::<", e) -> Tok.Fn; else -> Tok.Word }, e)
                }
                c == '&' && s.getOrNull(i + 1) == '&' && s.getOrNull(i + 2) == ' ' -> add(Tok.Punct, i + 2)
                c == '&' && s.getOrNull(i + 1).let { it != null && it != ' ' && it != '=' } -> add(if (s.startsWith("&mut ", i) || Regex("&'\\w+ mut ").matchesAt(s, i)) Tok.Mut else Tok.Amp, i + 1)
                else -> add(Tok.Punct, i + 1)
            }
        }
        return o
    }

    private fun style(k: Tok, c: Side) = when (k) {
        Tok.Key -> SpanStyle(color = if (c.dark) Color(0xFFD3E58A) else Color(0xFF2C5A1B), fontWeight = FontWeight.Bold)
        Tok.Type -> SpanStyle(color = if (c.dark) Color(0xFFBFD9F2) else Color(0xFF17456B))
        Tok.Fn -> SpanStyle(color = if (c.dark) Color(0xFFF6E7B0) else Color(0xFF5B4300))
        Tok.Macro -> SpanStyle(color = if (c.dark) Color(0xFFF6E7B0) else Color(0xFF5B4300), fontStyle = FontStyle.Italic)
        Tok.Str, Tok.Num -> SpanStyle(color = if (c.dark) Color(0xFFE8C062) else Color(0xFF6E4700))
        Tok.Note -> SpanStyle(color = c.quiet, fontStyle = FontStyle.Italic)
        Tok.Life, Tok.Amp -> SpanStyle(color = c.shared, fontWeight = FontWeight.Bold)
        Tok.Mut -> SpanStyle(color = c.excl, fontWeight = FontWeight.Bold)
        Tok.Punct -> SpanStyle(color = if (c.dark) Color(0xFFB7CBA2) else c.quiet)
        else -> null
    }
    fun whole(s: String, c: Side): AnnotatedString = AnnotatedString(s, lex(s).mapNotNull { t -> style(t.k, c)?.let { AnnotatedString.Range(it, t.from, t.to) } })

    private val cache = object : LinkedHashMap<String, List<AnnotatedString>>(32, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<AnnotatedString>>) = size > 40 }
    fun rust(s: String, c: Side): List<AnnotatedString> = synchronized(cache) { cache.getOrPut("${c.dark}$s") {
        val w = whole(s.trimEnd(), c); var at = 0
        s.trimEnd().lines().map { l -> w.subSequence(at, at + l.length).also { at += l.length + 1 } }
    } }

    /** `code`, **strong** and *stress* inside prose. */
    fun prose(s: String, c: Side): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < s.length) {
            fun until(m: String, st: SpanStyle): Boolean { if (!s.startsWith(m, i)) return false; var e = i + m.length; var tick = false; while (e < s.length && (tick || !s.startsWith(m, e))) { if (m != "`" && s[e] == '`') tick = !tick; e++ }
                if (e >= s.length || e == i + m.length) return false; pushStyle(st); s.substring(i + m.length, e).let { if (m == "`") append(it) else append(prose(it, c)) }; pop(); i = e + m.length; return true }
            if (until("`", SpanStyle(fontFamily = dev.uredo.Type.code, fontSize = .92.em, color = if (c.dark) Color(0xFFF6E7B0) else c.sporeText))) continue
            if (until("**", SpanStyle(fontWeight = FontWeight.Bold))) continue
            if (until("*", SpanStyle(fontStyle = FontStyle.Italic))) continue
            append(s[i++])
        }
    }
}

@Composable fun Prose(text: String, style: TextStyle = body(), modifier: Modifier = Modifier) {
    val c = side
    val t = remember(text, c) { Paint.prose(text, c) }
    BasicText(t, modifier, style)
}
